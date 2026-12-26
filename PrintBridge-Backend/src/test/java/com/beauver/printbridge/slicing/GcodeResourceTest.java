package com.beauver.printbridge.slicing;

import com.beauver.printbridge.storage.FileStorage;
import com.beauver.printbridge.support.FakeSlicerClient;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.TestData;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

/** Saving the G-code of slices for the admin (#112), with {@link FakeSlicerClient}. */
@QuarkusTest
class GcodeResourceTest {

    @Inject
    TestData data;

    @Inject
    FakeSlicerClient slicer;

    @Inject
    SliceWorker worker;

    @Inject
    FileStorage storage;

    String bobToken;
    String adminToken;
    long printerId;

    @BeforeEach
    void setUp() {
        data.reset();
        slicer.reset();
        bobToken = data.accessToken(data.user("bob"));
        adminToken = data.accessToken(data.admin());
        List<Map<String, Object>> printers = given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(TestData.printer("Bambu Lab P1S")).post("/api/settings/printers").then().statusCode(201)
                .extract().path("printers");
        printerId = ((Number) printers.getLast().get("id")).longValue();
    }

    private void slicing(boolean saveGcode) {
        Map<String, Object> settings = TestData.slicingSettings(true);
        settings.put("webSlicer", "EVERYONE");
        settings.put("saveGcode", saveGcode);
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(settings)
                .put("/api/settings/slicing").then().statusCode(200);
    }

    private int upload() {
        int id = given().auth().oauth2(bobToken)
                .multiPart("name", "Model")
                .multiPart("file", "cube.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/requests").then().statusCode(201).extract().path("id");
        worker.drain();
        return id;
    }

    private ValidatableResponse get(String token, int id) {
        return given().auth().oauth2(token).get("/api/requests/" + id).then().statusCode(200);
    }

    private int firstFileId(int id) {
        return get(adminToken, id).extract().path("files[0].id");
    }

    private ValidatableResponse download(String token, String path) {
        return given().auth().oauth2(token).get(path).then();
    }

    private Path gcodeOnDisk(int requestId, int fileId, int plate) {
        return storage.resolve(requestId + "/gcode/" + fileId + "/plate_" + plate + ".gcode");
    }

    @Test
    void offKeepsNoGcode() {
        slicing(false);
        int id = upload();
        int fileId = firstFileId(id);

        assertEquals(0, slicer.gcodeSlices);
        get(adminToken, id).body("files[0].modelInfo.slicing.status", is("DONE"))
                .body("files[0].modelInfo.plates[0].gcodeSaved", is(false));
        String file = "/api/requests/" + id + "/files/" + fileId;
        download(adminToken, file + "/gcode/1").statusCode(404).body("message", is("This plate has no saved G-code"));
        download(adminToken, file + "/gcode.zip").statusCode(404)
                .body("message", is("This file has no saved G-code"));
    }

    @Test
    void theAdminDownloadsTheGcodeOfAServerSlice() throws IOException {
        slicing(true);
        int id = upload();
        int fileId = firstFileId(id);
        String file = "/api/requests/" + id + "/files/" + fileId;

        assertEquals(1, slicer.gcodeSlices);
        get(adminToken, id).body("files[0].modelInfo.plates[0].gcodeSaved", is(true));
        get(bobToken, id).body("files[0].modelInfo.plates[0].gcodeSaved", is(false));

        download(adminToken, file + "/gcode/1").statusCode(200)
                .header("Content-Disposition", containsString("cube-plate-1.gcode"))
                .body(is("; plate 1 of Bambu Lab P1S\n"));
        byte[] zip = download(adminToken, file + "/gcode.zip").statusCode(200)
                .header("Content-Disposition", containsString("cube-gcode.zip"))
                .extract().asByteArray();
        assertEquals(Map.of("cube-plate-1.gcode", "; plate 1 of Bambu Lab P1S\n"), entries(zip));

        download(adminToken, file + "/gcode/2").statusCode(404);
        download(bobToken, file + "/gcode/1").statusCode(403);
        download(bobToken, file + "/gcode.zip").statusCode(403);
        download(adminToken, "/api/requests/" + id + "/files/999999/gcode/1").statusCode(404);
    }

    @Test
    void reslicingReplacesTheGcodeAndRemovingTheFileDeletesIt() {
        slicing(true);
        int id = upload();
        int fileId = firstFileId(id);
        Path gcode = gcodeOnDisk(id, fileId, 1);
        assertTrue(Files.isRegularFile(gcode));

        Map<String, Object> choice = Map.of("printerId", printerId, "nozzle", 0.4, "process", "0.20mm Standard",
                "filament", "PLA Basic");
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(choice)
                .post("/api/requests/" + id + "/files/" + fileId + "/reslice").then().statusCode(200)
                .body("files[0].modelInfo.plates[0].gcodeSaved", is(false));
        assertFalse(Files.exists(gcode));
        worker.drain();
        assertTrue(Files.isRegularFile(gcode));
        get(adminToken, id).body("files[0].modelInfo.plates[0].gcodeSaved", is(true));

        given().auth().oauth2(bobToken)
                .multiPart("file", "second.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/requests/" + id + "/files").then().statusCode(201);
        worker.drain();
        given().auth().oauth2(bobToken).delete("/api/requests/" + id + "/files/" + fileId).then().statusCode(200);
        assertFalse(Files.exists(gcode.getParent()));

        int secondFileId = firstFileId(id);
        Path second = gcodeOnDisk(id, secondFileId, 1);
        assertTrue(Files.isRegularFile(second));
        given().auth().oauth2(bobToken).delete("/api/requests/" + id).then().statusCode(204);
        assertFalse(Files.exists(second));
    }

    @Test
    void aSentEditorSliceKeepsItsGcode() {
        slicing(true);
        int draft = given().auth().oauth2(bobToken)
                .multiPart("file", "cube.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/web-slicer/drafts").then().statusCode(201).extract().path("id");
        String path = "/api/web-slicer/drafts/" + draft;
        Map<String, Object> layout = Map.of("plates", List.of(Map.of("index", 1, "name", "Main")),
                "objects", List.of(Map.of("buildItem", 0, "plate", 1,
                        "placement", List.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 128.0, 128.0, 0.0),
                        "parts", List.of(Map.of("part", 1, "slot", 1)))),
                "slots", List.of(Map.of("type", "PLA", "color", "#FF0000")));
        Map<String, Object> slice = new HashMap<>(layout);
        slice.put("printerId", printerId);
        slice.put("nozzle", 0.4);
        slice.put("projectSettings", false);
        slice.put("process", "0.20mm Standard");
        slice.put("projectFilaments", false);
        slice.put("filament", "PLA Basic");
        slice.put("overrides", Map.of("infill", 15, "wallLoops", 2, "supports", false));
        String sliceId = given().auth().oauth2(bobToken).contentType(ContentType.JSON).body(slice)
                .post(path + "/slices").then().statusCode(202).extract().path("id");
        worker.drain();

        Map<String, Object> body = new HashMap<>();
        body.put("name", "Sent");
        body.put("quantity", 1);
        body.put("layout", layout);
        body.put("sliceId", sliceId);
        int id = given().auth().oauth2(bobToken).contentType(ContentType.JSON).body(body)
                .post(path + "/send").then().statusCode(201).extract().path("id");
        worker.drain();

        assertEquals(1, slicer.gcodeSlices);
        assertEquals(1, slicer.plans.size());
        int fileId = firstFileId(id);
        get(adminToken, id).body("files[0].modelInfo.plates[0].gcodeSaved", is(true));
        download(adminToken, "/api/requests/" + id + "/files/" + fileId + "/gcode/1").statusCode(200)
                .header("Content-Disposition", containsString("cube-plate-1.gcode"));
    }

    /** The editor previews its own slice's G-code whatever Save G-code says (#113). */
    @Test
    void theEditorPreviewsTheGcodeOfItsOwnSlice() {
        slicing(false);
        int draft = given().auth().oauth2(bobToken)
                .multiPart("file", "cube.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/web-slicer/drafts").then().statusCode(201).extract().path("id");
        String path = "/api/web-slicer/drafts/" + draft;
        Map<String, Object> emptyPlate = new HashMap<>();
        emptyPlate.put("index", 1);
        emptyPlate.put("name", null);
        // Plate 1 is empty and left out, so the editor's plate 2 is the project's plate 1.
        Map<String, Object> layout = Map.of("plates", List.of(emptyPlate, Map.of("index", 2, "name", "Main")),
                "objects", List.of(Map.of("buildItem", 0, "plate", 2,
                        "placement", List.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 128.0, 128.0, 0.0),
                        "parts", List.of(Map.of("part", 1, "slot", 1)))),
                "slots", List.of(Map.of("type", "PLA", "color", "#FF0000")));
        String sliceId = sliceInEditor(path, layout);
        String gcode = "/api/web-slicer/slices/" + sliceId + "/plates/";

        given().auth().oauth2(bobToken).get(gcode + "2/gcode").then().statusCode(200)
                .header("Content-Encoding", "gzip")
                .body(is("; plate 1 of Bambu Lab P1S\n"));
        given().auth().oauth2(bobToken).get(gcode + "1/gcode").then().statusCode(404)
                .body("message", is("This plate has no G-code"));
        String alice = data.accessToken(data.user("alice"));
        given().auth().oauth2(alice).get(gcode + "2/gcode").then().statusCode(404)
                .body("message", is("Slice not found"));

        // Sending doesn't store it: Save G-code is off.
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Sent");
        body.put("quantity", 1);
        body.put("layout", layout);
        body.put("sliceId", sliceId);
        int id = given().auth().oauth2(bobToken).contentType(ContentType.JSON).body(body)
                .post(path + "/send").then().statusCode(201).extract().path("id");
        get(adminToken, id).body("files[0].modelInfo.plates[0].gcodeSaved", is(false));

        Map<String, Object> off = TestData.slicingSettings(true);
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(off)
                .put("/api/settings/slicing").then().statusCode(200);
        given().auth().oauth2(bobToken).get(gcode + "2/gcode").then().statusCode(403);
    }

    private String sliceInEditor(String path, Map<String, Object> layout) {
        Map<String, Object> slice = new HashMap<>(layout);
        slice.put("printerId", printerId);
        slice.put("nozzle", 0.4);
        slice.put("projectSettings", false);
        slice.put("process", "0.20mm Standard");
        slice.put("projectFilaments", false);
        slice.put("filament", "PLA Basic");
        slice.put("overrides", Map.of("infill", 15, "wallLoops", 2, "supports", false));
        String sliceId = given().auth().oauth2(bobToken).contentType(ContentType.JSON).body(slice)
                .post(path + "/slices").then().statusCode(202).extract().path("id");
        worker.drain();
        return sliceId;
    }

    private static Map<String, String> entries(byte[] zip) throws IOException {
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
}
