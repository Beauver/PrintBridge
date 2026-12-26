package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.SliceWorker;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.spoolman.SpoolmanCatalog;
import com.beauver.printbridge.support.FakeSlicerClient;
import com.beauver.printbridge.support.FakeSpoolmanClient;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.TestData;
import com.beauver.printbridge.support.ThreeMfFiles;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

/** Slicing the web slicer editor's arrangement (#109). */
@QuarkusTest
class EditorSliceResourceTest {

    /** What {@link FakeSlicerClient} offers for every printer and nozzle. */
    static final String PROCESS = "0.20mm Standard";
    static final String FILAMENT = "PLA Basic";

    @Inject
    TestData data;

    @Inject
    FakeSlicerClient slicer;

    @Inject
    SliceWorker worker;

    @Inject
    EditorSliceService service;

    @Inject
    FakeSpoolmanClient spoolman;

    @Inject
    SpoolmanCatalog catalog;

    String bobToken;
    String aliceToken;
    String adminToken;
    long p1sId;

    @BeforeEach
    void setUp() {
        data.reset();
        slicer.reset();
        spoolman.reset();
        catalog.clear();
        bobToken = data.accessToken(data.user("bob"));
        aliceToken = data.accessToken(data.user("alice"));
        adminToken = data.accessToken(data.admin());
        p1sId = addPrinter(TestData.printer("Bambu Lab P1S"));
        webSlicer(true, "EVERYONE");
        worker.drain();
    }

    private long addPrinter(Map<String, Object> printer) {
        List<Map<String, Object>> printers = given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(printer).post("/api/settings/printers").then().statusCode(201)
                .extract().path("printers");
        return ((Number) printers.getLast().get("id")).longValue();
    }

    private void webSlicer(boolean slicing, String access) {
        Map<String, Object> settings = TestData.slicingSettings(slicing);
        settings.put("webSlicer", access);
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(settings)
                .put("/api/settings/slicing").then().statusCode(200);
    }

    private int createDraft(String token, String filename, byte[] content) {
        return given().auth().oauth2(token)
                .multiPart("file", filename, content, "application/octet-stream")
                .post("/api/web-slicer/drafts").then().statusCode(201).extract().path("id");
    }

    /** A request of bob with one file; answers its path under {@code /api/web-slicer}. */
    private String requestFile(String filename, byte[] content) {
        ExtractableResponse<Response> created = given().auth().oauth2(bobToken)
                .multiPart("name", "Model")
                .multiPart("file", filename, content, "application/octet-stream")
                .post("/api/requests").then().statusCode(201).extract();
        worker.drain();
        slicer.reset();
        return "/api/web-slicer/requests/" + created.path("id") + "/files/" + created.path("files[0].id");
    }

    private static List<Double> at(double x, double y) {
        return List.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, x, y, 0.0);
    }

    private static Map<String, Object> object(int buildItem, int plate, List<Double> placement) {
        return object(buildItem, plate, placement, List.of());
    }

    private static Map<String, Object> object(int buildItem, int plate, List<Double> placement,
                                              List<Map<String, Object>> parts) {
        return Map.of("buildItem", buildItem, "plate", plate, "placement", placement, "parts", parts);
    }

    private static Map<String, Object> part(int part, int slot) {
        return Map.of("part", part, "slot", slot);
    }

    private static Map<String, Object> slot(String type, String color, Long spoolmanFilamentId) {
        Map<String, Object> slot = new HashMap<>();
        slot.put("type", type);
        slot.put("color", color);
        slot.put("spoolmanFilamentId", spoolmanFilamentId);
        return slot;
    }

    private static List<Map<String, Object>> slots(int count) {
        List<Map<String, Object>> slots = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            slots.add(slot("PLA", null, null));
        }
        return slots;
    }

    private static Map<String, Object> plate(int index, String name) {
        Map<String, Object> plate = new HashMap<>();
        plate.put("index", index);
        plate.put("name", name);
        return plate;
    }

    /** One STL object on plate 1, with a chosen process and filament. */
    private Map<String, Object> request() {
        Map<String, Object> request = new HashMap<>();
        request.put("printerId", p1sId);
        request.put("nozzle", 0.4);
        request.put("projectSettings", false);
        request.put("process", PROCESS);
        request.put("projectFilaments", false);
        request.put("filament", FILAMENT);
        request.put("overrides", Map.of("infill", 20, "wallLoops", 3, "supports", true));
        request.put("plates", List.of(plate(1, null)));
        request.put("objects", List.of(object(0, 1, at(128, 128))));
        request.put("slots", slots(1));
        return request;
    }

    private ValidatableResponse slice(String token, String path, Map<String, Object> request) {
        return given().auth().oauth2(token).contentType(ContentType.JSON).body(request)
                .post(path + "/slices").then();
    }

    private ValidatableResponse getSlice(String token, String id) {
        return given().auth().oauth2(token).get("/api/web-slicer/slices/" + id).then();
    }

    private static Map<String, String> entries(byte[] zip) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry = in.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                entry = in.getNextEntry();
            }
        }
        return entries;
    }

    @Test
    void optionsOfAnStl() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + draft + "/slice-options")
                .then().statusCode(200)
                .body("printers", hasSize(1))
                .body("printers[0].model", is("Bambu Lab P1S"))
                .body("printers[0].bed.x", is(256))
                .body("project", is(false))
                .body("projectOverrides", nullValue())
                .body("start.printerId", is((int) p1sId))
                .body("start.projectSettings", is(false))
                .body("start.process", is("0.20mm Standard @BBL X1C"))
                .body("start.projectFilaments", is(false))
                .body("start.filament", is("Bambu PLA Basic @BBL X1C"));
    }

    @Test
    void optionsOfAProjectOnAnotherPrinter() {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject()
                .entry("Metadata/project_settings.config", """
                        {"printer_model": "Bambu Lab X1 Carbon", "nozzle_diameter": ["0.4"],
                         "filament_type": ["PLA"], "sparse_infill_density": "25%", "wall_loops": "3",
                         "enable_support": "1"}
                        """).build());

        given().auth().oauth2(bobToken).get(path + "/slice-options").then().statusCode(200)
                .body("project", is(true))
                .body("projectPrinter", is("Bambu Lab X1 Carbon"))
                .body("projectOverrides.infill", is(25))
                .body("projectOverrides.wallLoops", is(3))
                .body("projectOverrides.supports", is(true))
                .body("projectSlots", is(1))
                .body("filamentSelection", is(false))
                .body("start.projectSettings", is(false))
                .body("start.process", is("0.20mm Standard @BBL X1C"))
                .body("start.projectFilaments", is(true));
        given().auth().oauth2(aliceToken).get(path + "/slice-options").then().statusCode(404);
    }

    @Test
    void profilesForOwnedPrintersOnly() {
        given().auth().oauth2(bobToken).queryParam("printerId", p1sId).queryParam("nozzle", "0.40")
                .get("/api/web-slicer/profiles").then().statusCode(200)
                .body("processes", contains(PROCESS)).body("filaments", contains(FILAMENT));
        given().auth().oauth2(bobToken).queryParam("printerId", p1sId).queryParam("nozzle", "0.6")
                .get("/api/web-slicer/profiles").then().statusCode(400);
        given().auth().oauth2(bobToken).queryParam("printerId", p1sId)
                .get("/api/web-slicer/profiles").then().statusCode(400).body("message", containsString("? nozzle"));
        given().auth().oauth2(bobToken).queryParam("printerId", 999).queryParam("nozzle", "0.4")
                .get("/api/web-slicer/profiles").then().statusCode(400);
        webSlicer(true, "ADMINS");
        given().auth().oauth2(bobToken).queryParam("printerId", p1sId).queryParam("nozzle", "0.4")
                .get("/api/web-slicer/profiles").then().statusCode(403);
    }

    @Test
    void processOverridesComeFromTheSlicer() {
        given().auth().oauth2(bobToken).queryParam("process", PROCESS).get("/api/web-slicer/process-overrides")
                .then().statusCode(200)
                .body("infill", is(15)).body("wallLoops", is(2)).body("supports", is(false));
        slicer.processSettings = Map.of("wall_loops", "x");
        given().auth().oauth2(bobToken).queryParam("process", PROCESS).get("/api/web-slicer/process-overrides")
                .then().statusCode(200)
                .body("infill", nullValue()).body("wallLoops", nullValue()).body("supports", nullValue());
        given().auth().oauth2(bobToken).get("/api/web-slicer/process-overrides").then().statusCode(400);
        slicer.failure = FakeSlicerClient.unreachable();
        given().auth().oauth2(bobToken).queryParam("process", PROCESS).get("/api/web-slicer/process-overrides")
                .then().statusCode(503);
    }

    @Test
    void slicingADraftQueuesItAndKeepsTheResult() throws Exception {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        Map<String, Object> request = request();
        request.put("plates", List.of(plate(1, null), plate(2, "Empty"), plate(3, "Third")));
        request.put("objects", List.of(object(0, 3, at(100, 100))));

        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request).statusCode(202)
                .body("status", is("QUEUED"))
                .body("printer", is("Bambu Lab P1S"))
                .extract().path("id");
        getSlice(bobToken, id).statusCode(200).body("status", is("QUEUED")).body("plates", empty());
        assertEquals(1, worker.drain());

        // Only plate 3 has something: it is the project's only plate.
        SlicePlan plan = slicer.plans.getFirst();
        assertEquals(List.of(1), plan.plates());
        assertEquals("3mf", plan.format());
        assertFalse(plan.arrange());
        assertEquals(PROCESS, plan.process());
        assertEquals(FILAMENT, plan.filament());
        assertEquals(Map.of("sparse_infill_density", "20%", "wall_loops", "3", "enable_support", "1"),
                plan.overrides());
        Map<String, String> project = entries(slicer.files.getFirst());
        assertTrue(project.get("Metadata/model_settings.config").contains("value=\"Third\""));
        getSlice(bobToken, id).statusCode(200)
                .body("status", is("DONE"))
                .body("plates", hasSize(1))
                .body("plates[0].index", is(3))
                .body("plates[0].name", is("Third"))
                .body("plates[0].grams", is(21.0f))
                .body("plates[0].printSeconds", is(600))
                .body("plates[0].filaments[0].type", is("PLA"))
                .body("grams", is(21.0f))
                .body("printSeconds", is(600))
                .body("currency", is("EUR"));
        getSlice(aliceToken, id).statusCode(404);
    }

    @Test
    void priceAndRefusedPlates() {
        given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(Map.of("currency", "EUR", "markup", 2, "pricePer100Grams", 10))
                .put("/api/settings/pricing").then().statusCode(200);
        slicer.answer = plan -> new SliceResponse(List.of(
                new SliceResponse.Plate(1, 50.0, 100L, List.of(), null),
                new SliceResponse.Plate(2, null, null, null, "Some objects are outside")));
        byte[] twoObjects = ThreeMfFiles.builder().entry("3D/3dmodel.model", ThreeMfFiles.model("millimeter",
                ThreeMfFiles.cube(1, 10), ThreeMfFiles.item(1, null) + ThreeMfFiles.item(1, null))).build();
        int twoObjectDraft = createDraft(bobToken, "two.3mf", twoObjects);
        Map<String, Object> request = request();
        request.put("plates", List.of(plate(1, null), plate(2, null)));
        request.put("objects", List.of(object(0, 1, at(100, 100)), object(1, 2, at(100, 100))));

        String id = slice(bobToken, "/api/web-slicer/drafts/" + twoObjectDraft, request).statusCode(202)
                .extract().path("id");
        worker.drain();

        getSlice(bobToken, id).statusCode(200)
                .body("plates", hasSize(2))
                .body("plates[1].error", is("Some objects are outside"))
                .body("grams", is(50.0f))
                .body("printSeconds", is(100))
                .body("price.amount", is(10.0f))
                .body("price.partial", is(false));
    }

    @Test
    void projectWithItsOwnSettingsGetsTheOverridesInTheFile() throws Exception {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject()
                .entry("Metadata/project_settings.config", """
                        {"printer_model": "Bambu Lab P1S", "nozzle_diameter": ["0.4"], "filament_type": ["PLA", "PETG"],
                         "printable_area": ["0x0", "256x0", "256x256", "0x256"]}
                        """).build());
        Map<String, Object> request = request();
        request.put("projectSettings", true);
        request.put("process", null);
        request.put("projectFilaments", true);
        request.put("filament", null);
        request.put("objects", List.of(object(0, 1, at(50, 50)), object(1, 1, at(100, 50)),
                object(2, 1, at(200, 200))));
        request.put("slots", slots(2));

        slice(bobToken, path, request).statusCode(202);
        worker.drain();

        SlicePlan plan = slicer.plans.getFirst();
        assertTrue(plan.projectPrinter());
        assertNull(plan.process());
        assertNull(plan.filament());
        assertEquals(Map.of(), plan.overrides());
        String settings = entries(slicer.files.getFirst()).get("Metadata/project_settings.config");
        assertTrue(settings.contains("\"sparse_infill_density\" : \"20%\""));
        assertTrue(settings.contains("\"enable_support\" : \"1\""));
    }

    @Test
    void projectFilamentsWithAChosenProcessFillEverySlot() {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject().build());
        Map<String, Object> request = request();
        request.put("projectFilaments", false);
        request.put("objects", List.of(object(2, 1, at(128, 128))));
        request.put("slots", List.of(slot("PLA", "#FF0000", null), slot("PETG", null, null),
                slot("PLA", "#0000FF", null)));

        slice(bobToken, path, request).statusCode(202);
        worker.drain();

        SlicePlan plan = slicer.plans.getFirst();
        assertFalse(plan.projectPrinter());
        assertEquals(3, plan.filamentSlots());
        assertEquals(List.of("#FF0000", "", "#0000FF"), plan.filamentColors());
        assertEquals(List.of(1), plan.plates());
    }

    @Test
    void projectKeepsItsPrinterSettingsOnItsOwnPrinterWithAChosenProcess() {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject()
                .entry("Metadata/project_settings.config", """
                        {"printer_model": "Bambu Lab P1S", "nozzle_diameter": ["0.4"], "filament_type": ["PLA"]}
                        """).build());
        Map<String, Object> request = request();
        request.put("objects", List.of(object(0, 1, at(50, 50)), object(1, 1, at(100, 50)),
                object(2, 1, at(200, 200))));

        slice(bobToken, path, request).statusCode(202);
        worker.drain();

        SlicePlan plan = slicer.plans.getFirst();
        assertTrue(plan.projectPrinter());
        assertEquals(PROCESS, plan.process());
    }

    @Test
    void partsArePrintedWithTheirSlots() throws Exception {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        Map<String, Object> request = request();
        request.put("objects", List.of(object(0, 1, at(128, 128), List.of(part(1, 2)))));
        request.put("slots", List.of(slot("PLA", "#FF0000", null), slot("PETG", "#00FF00", null)));

        slice(bobToken, "/api/web-slicer/drafts/" + draft, request).statusCode(202);
        worker.drain();

        assertEquals(2, slicer.plans.getFirst().filamentSlots());
        assertEquals(List.of("#FF0000", "#00FF00"), slicer.plans.getFirst().filamentColors());
        String settings = entries(slicer.files.getFirst()).get("Metadata/model_settings.config");
        assertTrue(settings.contains("<metadata key=\"extruder\" value=\"2\"/>"));
        assertFalse(settings.contains("<metadata key=\"extruder\" value=\"1\"/>"));
    }

    @Test
    void projectPartsAndColoursAreWrittenIntoTheProject() throws Exception {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject().build());
        Map<String, Object> request = request();
        request.put("projectFilaments", true);
        request.put("filament", null);
        request.put("objects", List.of(object(0, 1, at(50, 50), List.of(part(1, 3))),
                object(1, 1, at(100, 50), List.of(part(1, 3))), object(2, 1, at(200, 200), List.of(part(4, 1)))));
        request.put("slots", List.of(slot("PLA", "#111111", null), slot("PLA", "#222222", null),
                slot("PLA", "#333333", null)));

        slice(bobToken, path, request).statusCode(202);
        worker.drain();

        assertNull(slicer.plans.getFirst().filament());
        assertEquals(List.of(), slicer.plans.getFirst().filamentColors());
        Map<String, String> project = entries(slicer.files.getFirst());
        String modelSettings = project.get("Metadata/model_settings.config");
        String body = modelSettings.substring(modelSettings.indexOf("<part id=\"1\""));
        assertTrue(body.substring(0, body.indexOf("</part>")).contains("key=\"extruder\" value=\"3\""));
        // Object 4's own mesh has no part entry: the object's extruder changes.
        String objectFour = modelSettings.substring(modelSettings.indexOf("<object id=\"4\""));
        assertTrue(objectFour.substring(0, objectFour.indexOf("<part")).contains("value=\"1\""));
        assertTrue(project.get("Metadata/project_settings.config").contains("#333333"));
    }

    @Test
    void invalidSlotsAreRefused() {
        String path = requestFile("project.3mf", ThreeMfFiles.bambuProject().build());
        Map<String, Object> request = request();
        request.put("objects", List.of(object(2, 1, at(128, 128), List.of(part(3, 2)))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("slot 2"));
        request.put("objects", List.of(object(2, 1, at(128, 128), List.of(part(3, 1), part(3, 1)))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("twice"));
        request.put("objects", List.of(object(2, 1, at(128, 128), List.of(part(77, 1)))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("no part 77"));
        request.put("objects", List.of(object(0, 1, at(50, 50), List.of(part(1, 1))),
                object(1, 1, at(100, 50), List.of(part(1, 2)))));
        request.put("slots", slots(2));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("Copies"));
        request.put("projectFilaments", true);
        request.put("filament", null);
        slice(bobToken, path, request).statusCode(400).body("message", containsString("its 3 filament slots"));
        request.put("slots", slots(17));
        slice(bobToken, path, request).statusCode(400);
        assertEquals(0, worker.drain());
    }

    @Test
    void spoolmanFilamentsOfTheSlotsPriceTheirGrams() {
        data.setSpoolman(true, true, true);
        spoolman.filaments.add(FakeSpoolmanClient.priced(7, "PLA", 25, 1000, null));
        given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(Map.of("currency", "EUR", "markup", 1, "pricePer100Grams", 10))
                .put("/api/settings/pricing").then().statusCode(200);
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        Map<String, Object> request = request();
        request.put("slots", List.of(slot("PLA", "#00FF00", 7L)));

        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request).statusCode(202)
                .extract().path("id");
        worker.drain();

        // 21 g at 25 for 1000 g instead of 10 per 100 g.
        getSlice(bobToken, id).statusCode(200)
                .body("plates[0].filaments[0].slot", is(1))
                .body("price.amount", is(0.53f));
        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + draft + "/slice-options").then()
                .statusCode(200)
                .body("filamentSelection", is(true))
                .body("projectSlots", is(0));
    }

    @Test
    void invalidChoicesAreRefused() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String path = "/api/web-slicer/drafts/" + draft;

        Map<String, Object> request = request();
        request.put("printerId", 999);
        slice(bobToken, path, request).statusCode(400).body("message", is("Choose one of your printers"));
        request = request();
        request.put("nozzle", 0.6);
        slice(bobToken, path, request).statusCode(400).body("message", containsString("0.6 mm nozzle"));
        request = request();
        request.put("projectSettings", true);
        slice(bobToken, path, request).statusCode(400).body("message", containsString("project's own settings"));
        request = request();
        request.put("projectFilaments", true);
        slice(bobToken, path, request).statusCode(400).body("message", containsString("Only projects"));
        request = request();
        request.put("process", " ");
        slice(bobToken, path, request).statusCode(400).body("message", is("Choose a process profile"));
        request = request();
        request.put("filament", null);
        slice(bobToken, path, request).statusCode(400).body("message", is("Choose a filament profile"));
        request = request();
        request.put("process", "Unknown");
        slice(bobToken, path, request).statusCode(400).body("message", containsString("doesn't exist"));
        request = request();
        request.put("filament", "Unknown");
        slice(bobToken, path, request).statusCode(400).body("message", containsString("doesn't exist"));
        request = request();
        request.put("overrides", Map.of("infill", 20, "wallLoops", 3));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("infill"));
        request = request();
        request.put("overrides", Map.of("infill", 120, "wallLoops", 3, "supports", false));
        slice(bobToken, path, request).statusCode(400);
        slicer.failure = FakeSlicerClient.unreachable();
        slice(bobToken, path, request()).statusCode(503);
        assertEquals(0, worker.drain());
    }

    @Test
    void invalidArrangementsAreRefused() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String path = "/api/web-slicer/drafts/" + draft;

        Map<String, Object> request = request();
        request.put("objects", List.of(object(0, 2, at(0, 0))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("doesn't exist"));
        request = request();
        request.put("plates", List.of(plate(1, null), plate(1, "Again")));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("twice"));
        request = request();
        request.put("objects", List.of(object(3, 1, at(0, 0))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("isn't in the model"));
        request = request();
        request.put("objects", List.of(object(0, 1, List.of(1.0, 2.0))));
        slice(bobToken, path, request).statusCode(400);
        request = request();
        request.put("objects", List.of(object(0, 1, at(1e9, 0))));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("invalid place"));
        request = request();
        List<Double> mirrored = new ArrayList<>(at(0, 0));
        mirrored.set(0, -1.0);
        request.put("objects", List.of(object(0, 1, mirrored)));
        slice(bobToken, path, request).statusCode(400).body("message", containsString("invalid place"));
        request = request();
        request.put("plates", List.of());
        slice(bobToken, path, request).statusCode(400);
    }

    @Test
    void modelsTheEditorCantOpenAreRefused() {
        byte[] noGeometry = ThreeMfFiles.builder().entry("3D/3dmodel.model",
                ThreeMfFiles.model("millimeter", "", "")).build();
        int draft = createDraft(bobToken, "empty.3mf", noGeometry);

        slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(422)
                .body("message", is(WebSlicerService.CANNOT_OPEN));
    }

    @Test
    void aNewerSliceReplacesTheWaitingOne() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String path = "/api/web-slicer/drafts/" + draft;

        String first = slice(bobToken, path, request()).statusCode(202).extract().path("id");
        String second = slice(bobToken, path, request()).statusCode(202).extract().path("id");
        String alices = slice(aliceToken, "/api/web-slicer/drafts/" + createDraft(aliceToken, "cube.stl",
                ModelFiles.cubeStl(10)), request()).statusCode(202).extract().path("id");

        getSlice(bobToken, first).statusCode(404);
        assertEquals(2, worker.drain());
        getSlice(bobToken, second).statusCode(200).body("status", is("DONE"));
        getSlice(aliceToken, alices).statusCode(200).body("status", is("DONE"));
    }

    @Test
    void editorSlicesGoBeforeQueuedFiles() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        given().auth().oauth2(bobToken)
                .multiPart("name", "Model")
                .multiPart("file", "queued.stl", ModelFiles.cubeStl(20), "application/octet-stream")
                .post("/api/requests").then().statusCode(201);
        slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202);

        assertEquals(2, worker.drain());

        // The editor's plan has the chosen process; the queued STL got the printer's own.
        assertEquals(PROCESS, slicer.plans.getFirst().process());
        assertEquals("0.20mm Standard @BBL X1C", slicer.plans.get(1).process());
    }

    @Test
    void failuresAreReported() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202)
                .extract().path("id");
        slicer.failure = FakeSlicerClient.unreachable();

        worker.drain();

        getSlice(bobToken, id).statusCode(200).body("status", is("FAILED"))
                .body("error", is("The slicer can't be reached"));
        slicer.reset();
        slicer.answer = plan -> {
            throw new IllegalStateException("boom");
        };
        String other = slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202)
                .extract().path("id");
        worker.drain();
        getSlice(bobToken, other).statusCode(200).body("error", is("Unexpected error while slicing"));
    }

    @Test
    void switchingSlicingOffFailsTheWaitingSlices() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202)
                .extract().path("id");

        webSlicer(false, "OFF");
        webSlicer(true, "EVERYONE");

        assertEquals(0, worker.drain());
        getSlice(bobToken, id).statusCode(200).body("status", is("FAILED"))
                .body("error", is("Server slicing was switched off"));
    }

    @Test
    void notAvailableMeansForbidden() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202)
                .extract().path("id");
        webSlicer(true, "ADMINS");

        slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(403);
        getSlice(bobToken, id).statusCode(403);
        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + draft + "/slice-options")
                .then().statusCode(403);
        given().auth().oauth2(bobToken).queryParam("process", PROCESS).get("/api/web-slicer/process-overrides")
                .then().statusCode(403);
    }

    @Test
    void oldResultsAreForgotten() {
        int draft = createDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10));
        String id = slice(bobToken, "/api/web-slicer/drafts/" + draft, request()).statusCode(202)
                .extract().path("id");
        service.deleteOldSlices(Instant.now().plus(EditorSliceService.RESULT_LIFETIME).plusSeconds(1));
        getSlice(bobToken, id).statusCode(200).body("status", is("QUEUED"));
        worker.drain();

        service.deleteOldSlices(Instant.now());
        getSlice(bobToken, id).statusCode(200);
        // The store is shared by all tests, so others' results may go too.
        assertTrue(service.deleteOldSlices(Instant.now().plus(EditorSliceService.RESULT_LIFETIME).plusSeconds(1))
                >= 1);
        getSlice(bobToken, id).statusCode(404);
    }
}
