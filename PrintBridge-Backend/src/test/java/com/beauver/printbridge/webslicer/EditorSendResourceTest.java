package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.slicing.SliceWorker;
import com.beauver.printbridge.spoolman.SpoolmanCatalog;
import com.beauver.printbridge.support.FakeSlicerClient;
import com.beauver.printbridge.support.FakeSpoolmanClient;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.TestData;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

/** Sending the web slicer editor's project to PrintBridge (#111). */
@QuarkusTest
class EditorSendResourceTest {

    @Inject
    TestData data;

    @Inject
    FakeSlicerClient slicer;

    @Inject
    SliceWorker worker;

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
        List<Map<String, Object>> printers = given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(TestData.printer("Bambu Lab P1S")).post("/api/settings/printers").then().statusCode(201)
                .extract().path("printers");
        p1sId = ((Number) printers.getLast().get("id")).longValue();
        webSlicer("EVERYONE");
        worker.drain();
    }

    private void webSlicer(String access) {
        Map<String, Object> settings = TestData.slicingSettings(true);
        settings.put("webSlicer", access);
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(settings)
                .put("/api/settings/slicing").then().statusCode(200);
    }

    private int createDraft(String filename) {
        return given().auth().oauth2(bobToken)
                .multiPart("file", filename, ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/web-slicer/drafts").then().statusCode(201).extract().path("id");
    }

    /** A request of bob with one STL, 3 copies; answers the request. */
    private ExtractableResponse<Response> createRequest() {
        ExtractableResponse<Response> created = given().auth().oauth2(bobToken)
                .multiPart("name", "Model")
                .multiPart("quantity", "3")
                .multiPart("file", "part.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/requests").then().statusCode(201).extract();
        worker.drain();
        slicer.reset();
        return created;
    }

    private static Map<String, Object> slot(String color, Long spoolmanFilamentId) {
        Map<String, Object> slot = new HashMap<>();
        slot.put("type", "PLA");
        slot.put("color", color);
        slot.put("spoolmanFilamentId", spoolmanFilamentId);
        return slot;
    }

    private static Map<String, Object> plate(int index) {
        Map<String, Object> plate = new HashMap<>();
        plate.put("index", index);
        plate.put("name", null);
        return plate;
    }

    /** One object at x on plate 2 (plate 1 is empty and dropped), in slot 1. */
    private static Map<String, Object> layout(double x, Map<String, Object> slot) {
        Map<String, Object> object = Map.of("buildItem", 0, "plate", 2,
                "placement", List.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, x, 128.0, 0.0),
                "parts", List.of(Map.of("part", 1, "slot", 1)));
        return Map.of("plates", List.of(plate(1), plate(2)), "objects", List.of(object), "slots", List.of(slot));
    }

    /** Slices the layout with the printer's profiles; answers the finished slice's id. */
    private String slice(String path, Map<String, Object> layout) {
        Map<String, Object> request = new HashMap<>(layout);
        request.put("printerId", p1sId);
        request.put("nozzle", 0.4);
        request.put("projectSettings", false);
        request.put("process", EditorSliceResourceTest.PROCESS);
        request.put("projectFilaments", false);
        request.put("filament", EditorSliceResourceTest.FILAMENT);
        request.put("overrides", Map.of("infill", 20, "wallLoops", 3, "supports", true));
        String id = given().auth().oauth2(bobToken).contentType(ContentType.JSON).body(request)
                .post(path + "/slices").then().statusCode(202).extract().path("id");
        worker.drain();
        return id;
    }

    private static Map<String, Object> draftBody(Map<String, Object> layout, String sliceId) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Edited cube");
        body.put("description", "From the slicer");
        body.put("quantity", 2);
        body.put("layout", layout);
        body.put("sliceId", sliceId);
        return body;
    }

    private static Map<String, Object> fileBody(String mode, Map<String, Object> layout, String sliceId) {
        Map<String, Object> body = new HashMap<>();
        body.put("mode", mode);
        body.put("layout", layout);
        body.put("sliceId", sliceId);
        return body;
    }

    private ValidatableResponse send(String token, String path, Map<String, Object> body) {
        return given().auth().oauth2(token).contentType(ContentType.JSON).body(body)
                .post(path + "/send").then();
    }

    @Test
    void aSlicedDraftBecomesARequestWithThatResultAndItsFilaments() {
        data.setSpoolman(true, true, true);
        spoolman.filaments.add(FakeSpoolmanClient.priced(7, "PLA", 25, 1000, null));
        int draft = createDraft("cube.stl");
        String path = "/api/web-slicer/drafts/" + draft;
        Map<String, Object> layout = layout(100, slot("#00FF00", 7L));
        String sliceId = slice(path, layout);

        send(bobToken, path, draftBody(layout, sliceId)).statusCode(201)
                .body("name", is("Edited cube"))
                .body("description", is("From the slicer"))
                .body("status", is("SUBMITTED"))
                .body("files", hasSize(1))
                .body("files[0].originalFilename", is("cube.3mf"))
                .body("files[0].type", is("THREE_MF"))
                .body("files[0].quantity", is(2))
                .body("files[0].modelInfo.slicing.status", is("DONE"))
                .body("files[0].modelInfo.slicing.custom", is(true))
                .body("files[0].modelInfo.slicing.process", is(EditorSliceResourceTest.PROCESS))
                .body("files[0].modelInfo.plates", hasSize(1))
                .body("files[0].modelInfo.plates[0].grams", is(21.0f))
                .body("files[0].filamentChoices", hasSize(1))
                .body("files[0].filamentChoices[0].spoolmanFilamentId", is(7))
                .body("files[0].filamentChoices[0].originalColor", is("#00FF00"));

        // No second slice: the editor's slice is the file's result.
        worker.drain();
        assertEquals(1, slicer.plans.size());
        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts").then().statusCode(200).body("", hasSize(0));
    }

    @Test
    void aLayoutEditedSinceSlicingIsQueued() {
        int draft = createDraft("cube.stl");
        String path = "/api/web-slicer/drafts/" + draft;
        String sliceId = slice(path, layout(100, slot("#00FF00", null)));

        send(bobToken, path, draftBody(layout(120, slot("#00FF00", null)), sliceId)).statusCode(201)
                .body("files[0].modelInfo.slicing.status", is("QUEUED"))
                .body("files[0].modelInfo.slicing.custom", is(false));

        worker.drain();
        assertEquals(2, slicer.plans.size());
    }

    @Test
    void aSliceOfAnotherFileOrNoSliceIsNotUsed() {
        int first = createDraft("first.stl");
        int second = createDraft("second.stl");
        Map<String, Object> layout = layout(100, slot(null, null));
        String sliceId = slice("/api/web-slicer/drafts/" + first, layout);

        send(bobToken, "/api/web-slicer/drafts/" + second, draftBody(layout, sliceId)).statusCode(201)
                .body("files[0].modelInfo.slicing.status", is("QUEUED"));
        send(bobToken, "/api/web-slicer/drafts/" + first, draftBody(layout, null)).statusCode(201)
                .body("files[0].modelInfo.slicing.status", is("QUEUED"));
        send(bobToken, "/api/web-slicer/drafts/" + first, draftBody(layout, "unknown")).statusCode(404);
    }

    @Test
    void anUnslicedFileTakesTheSpoolmanFilamentOfItsOnlySlot() {
        data.setSpoolman(true, true, true);
        spoolman.filaments.add(FakeSpoolmanClient.priced(7, "PLA", 25, 1000, null));
        int draft = createDraft("cube.stl");

        send(bobToken, "/api/web-slicer/drafts/" + draft, draftBody(layout(100, slot(null, 7L)), null))
                .statusCode(201)
                .body("files[0].filamentChoices", hasSize(1))
                .body("files[0].filamentChoices[0].wholeItem", is(true))
                .body("files[0].filamentChoices[0].spoolmanFilamentId", is(7));
    }

    @Test
    void aRequestFileIsAddedToOrReplacedInItsRequest() {
        ExtractableResponse<Response> created = createRequest();
        int requestId = created.path("id");
        int fileId = created.path("files[0].id");
        String path = "/api/web-slicer/requests/" + requestId + "/files/" + fileId;
        Map<String, Object> layout = layout(100, slot(null, null));

        send(bobToken, path, fileBody("ADD_FILE", layout, null)).statusCode(200)
                .body("files", hasSize(2))
                .body("files[1].originalFilename", is("part.3mf"))
                .body("files[1].quantity", is(1));

        send(bobToken, path, fileBody("REPLACE_FILE", layout, null)).statusCode(200)
                .body("files", hasSize(2))
                .body("files.id", not(hasItem(fileId)))
                .body("files[1].originalFilename", is("part.3mf"))
                .body("files[1].quantity", is(3));
        send(bobToken, path, fileBody("REPLACE_FILE", layout, null)).statusCode(404);
    }

    @Test
    void onlyWhoMayChangeTheFilesMaySendToARequest() {
        ExtractableResponse<Response> created = createRequest();
        int requestId = created.path("id");
        String path = "/api/web-slicer/requests/" + requestId + "/files/" + created.path("files[0].id");
        Map<String, Object> layout = layout(100, slot(null, null));
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(Map.of("status", "IN_REVIEW"))
                .put("/api/requests/" + requestId + "/status").then().statusCode(200);

        send(bobToken, path, fileBody("ADD_FILE", layout, null)).statusCode(409);
        send(bobToken, path, fileBody("REPLACE_FILE", layout, null)).statusCode(409);
        send(aliceToken, path, fileBody("ADD_FILE", layout, null)).statusCode(404);
        send(adminToken, path, fileBody("ADD_FILE", layout, null)).statusCode(200).body("files", hasSize(2));
    }

    @Test
    void invalidSendsAreRefused() {
        int draft = createDraft("cube.stl");
        String path = "/api/web-slicer/drafts/" + draft;
        Map<String, Object> layout = layout(100, slot(null, null));

        Map<String, Object> body = draftBody(layout, null);
        body.put("name", " ");
        send(bobToken, path, body).statusCode(400);
        body = draftBody(layout, null);
        body.put("quantity", 0);
        send(bobToken, path, body).statusCode(400);
        Map<String, Object> badSlot = new HashMap<>(layout);
        badSlot.put("objects", List.of(Map.of("buildItem", 0, "plate", 2,
                "placement", List.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0),
                "parts", List.of(Map.of("part", 1, "slot", 2)))));
        send(bobToken, path, draftBody(badSlot, null)).statusCode(400)
                .body("message", containsString("filament slot 2"));
        send(aliceToken, path, draftBody(layout, null)).statusCode(404);
        send(bobToken, "/api/web-slicer/drafts/" + draft, Map.of("name", "x")).statusCode(400);

        webSlicer("ADMINS");
        send(bobToken, path, draftBody(layout, null)).statusCode(403);
        // Nothing was created, the draft is still there.
        given().auth().oauth2(bobToken).get("/api/requests").then().statusCode(200).body("", hasSize(0));
    }
}
