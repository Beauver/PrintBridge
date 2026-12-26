package com.beauver.printbridge.slicing.client;

import com.beauver.printbridge.slicing.SlicePlan;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * HTTP client for the slicer service (OrcaSlicer behind a small API, see PrintBridge-Slicer). Its
 * address comes from {@code SLICER_URL}; without it server slicing is unavailable.
 */
@ApplicationScoped
public class SlicerClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration SHORT_TIMEOUT = Duration.ofSeconds(15);
    /** Extra time on top of the slicing timeout for uploading the file and the reply. */
    private static final Duration SLICE_MARGIN = Duration.ofSeconds(30);
    private static final String ANSWER_FILENAME = "answer.zip";
    private static final Pattern GCODE_ENTRY = Pattern.compile("plate_(\\d{1,3})\\.gcode");

    @ConfigProperty(name = "printbridge.slicer.url")
    Optional<String> url;

    @Inject
    ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

    public boolean isConfigured() {
        return url.filter(value -> !value.isBlank()).isPresent();
    }

    /** OrcaSlicer's version, from the service's health check. */
    public String version() {
        return get("/health", new TypeReference<JsonNode>() {
        }).path("orcaVersion").asText("unknown");
    }

    public List<SlicerPrinter> printers() {
        return get("/printers", new TypeReference<>() {
        });
    }

    public SlicerProfiles profiles(String printer, BigDecimal nozzle) {
        return get("/profiles?" + query(Map.of("printer", printer, "nozzle", nozzle.toPlainString())),
                new TypeReference<>() {
                });
    }

    /**
     * The settings of a process profile the web slicer can override (#109), as OrcaSlicer writes
     * them; a setting the profile leaves to OrcaSlicer's default is missing.
     */
    public Map<String, String> processSettings(String process) {
        Map<String, String> settings = get("/process-settings?" + query(Map.of("name", process)),
                new TypeReference<Map<String, String>>() {
                });
        settings.values().removeIf(Objects::isNull);
        return settings;
    }

    /** Slices a file plate by plate; waits at most {@code timeout} (plus a little for the transfer). */
    public SliceResponse slice(Path file, SlicePlan plan, Duration timeout) {
        return send(sliceRequest(file, plan, timeout, false), new TypeReference<>() {
        });
    }

    /**
     * Like {@link #slice} but keeps each sliced plate's G-code (#112). The service answers with a
     * ZIP of its usual JSON and {@code plate_N.gcode} per plate, which is unpacked into a new
     * temporary directory; the caller deletes it ({@link SlicedGcode#delete()}).
     */
    public GcodeSlice sliceWithGcode(Path file, SlicePlan plan, Duration timeout) {
        HttpRequest request = sliceRequest(file, plan, timeout, true);
        Path directory = null;
        Path zip = null;
        try {
            directory = Files.createTempDirectory("gcode-");
            zip = directory.resolve(ANSWER_FILENAME);
            HttpResponse<Path> response = exchange(request, HttpResponse.BodyHandlers.ofFile(zip));
            if (response.statusCode() != 200) {
                throw new SlicerException(errorMessage(response.statusCode(), Files.readString(zip)));
            }
            if (isJson(response)) {
                // A slicer service from before #112 ignores gcode=1: the numbers without G-code.
                Log.warn("The slicer service sends no G-code; update it to save or preview G-code");
                SliceResponse numbers = objectMapper.readValue(Files.readString(zip), SliceResponse.class);
                deleteDirectory(directory);
                return new GcodeSlice(numbers, SlicedGcode.none());
            }
            GcodeSlice sliced = unpack(zip, directory);
            Files.deleteIfExists(zip);
            return sliced;
        } catch (IOException e) {
            deleteDirectory(directory);
            throw new SlicerException("The slicer sent an unreadable answer");
        } catch (RuntimeException e) {
            deleteDirectory(directory);
            throw e;
        }
    }

    private static boolean isJson(HttpResponse<?> response) {
        return response.headers().firstValue("Content-Type")
                .filter(type -> type.startsWith(MediaType.APPLICATION_JSON))
                .isPresent();
    }

    /** The plate number of a G-code entry; its 1–3 digits always fit, but the slicer's answer is checked. */
    private static int plateIndex(String digits) throws IOException {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid G-code entry in the slicer's answer", e);
        }
    }

    private GcodeSlice unpack(Path zip, Path directory) throws IOException {
        SliceResponse response = null;
        Map<Integer, Path> plates = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry = in.getNextEntry();
            while (entry != null) {
                Matcher plate = GCODE_ENTRY.matcher(entry.getName());
                if (entry.getName().equals("result.json")) {
                    response = objectMapper.readValue(in.readAllBytes(), SliceResponse.class);
                } else if (plate.matches()) {
                    // The name is checked above, so nothing from the answer becomes part of a path.
                    int index = plateIndex(plate.group(1));
                    Path target = directory.resolve("plate_" + index + ".gcode");
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                    plates.put(index, target);
                }
                entry = in.getNextEntry();
            }
        }
        if (response == null) {
            throw new IOException("No result.json in the slicer's answer");
        }
        return new GcodeSlice(response, new SlicedGcode(Optional.of(directory), plates));
    }

    private static void deleteDirectory(Path directory) {
        if (directory == null) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                Files.deleteIfExists(file);
            }
            Files.deleteIfExists(directory);
        } catch (IOException e) {
            Log.warnf(e, "Could not delete the temporary G-code %s", directory);
        }
    }

    private HttpRequest sliceRequest(Path file, SlicePlan plan, Duration timeout, boolean gcode) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("format", plan.format());
        params.put("printer", plan.printer());
        params.put("nozzle", plan.nozzle().toPlainString());
        params.put("plates", plan.plates().stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.put("timeout", String.valueOf(timeout.toSeconds()));
        if (plan.projectPrinter()) {
            params.put("projectPrinter", "1");
        }
        if (plan.process() != null) {
            params.put("process", plan.process());
        }
        if (plan.filament() != null) {
            params.put("filament", plan.filament());
            params.put("filamentSlots", String.valueOf(plan.filamentSlots()));
            if (!plan.filamentColors().isEmpty()) {
                params.put("filamentColors", String.join(",", plan.filamentColors()));
            }
        }
        if (!plan.overrides().isEmpty()) {
            params.put("overrides", json(plan.overrides()));
        }
        if (plan.arrange()) {
            params.put("arrange", "1");
        }
        if (gcode) {
            params.put("gcode", "1");
        }
        HttpRequest.BodyPublisher body;
        try {
            body = HttpRequest.BodyPublishers.ofFile(file);
        } catch (FileNotFoundException e) {
            throw new SlicerException("The model file is missing on disk");
        }
        return HttpRequest.newBuilder(uri("/slice?" + query(params)))
                .timeout(timeout.plus(SLICE_MARGIN))
                .header("Content-Type", "application/octet-stream")
                .POST(body)
                .build();
    }

    private <T> T get(String path, TypeReference<T> type) {
        return send(HttpRequest.newBuilder(uri(path)).timeout(SHORT_TIMEOUT).GET().build(), type);
    }

    private <T> T send(HttpRequest request, TypeReference<T> type) {
        HttpResponse<String> response = exchange(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new SlicerException(errorMessage(response.statusCode(), response.body()));
        }
        try {
            return objectMapper.readValue(response.body(), type);
        } catch (JsonProcessingException e) {
            throw new SlicerException("The slicer sent an unreadable answer");
        }
    }

    private <T> HttpResponse<T> exchange(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        try {
            return http.send(request, handler);
        } catch (HttpTimeoutException e) {
            throw new SlicerException("Slicing timed out");
        } catch (IOException e) {
            throw new SlicerException("The slicer can't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SlicerException("Slicing was interrupted");
        }
    }

    private String errorMessage(int statusCode, String body) {
        try {
            String error = objectMapper.readTree(body).path("error").asText("");
            if (!error.isBlank()) {
                return error;
            }
        } catch (JsonProcessingException e) {
            // Not our service's JSON; fall back to the status code.
        }
        return "The slicer answered with HTTP " + statusCode;
    }

    private URI uri(String path) {
        String base = url.filter(value -> !value.isBlank())
                .orElseThrow(() -> new SlicerException("Server slicing isn't set up (SLICER_URL is missing)"));
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + path);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String query(Map<String, String> params) {
        return params.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
