package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.support.MeshFiles;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.TestData;
import com.beauver.printbridge.user.User;
import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

/** The web slicer's setting, drafts and scenes (#108). */
@QuarkusTest
class WebSlicerResourceTest {

    @Inject
    TestData data;

    @Inject
    WebSlicerService service;

    @Inject
    SlicerDraftRepository drafts;

    @Inject
    EntityManager em;

    User bob;
    String bobToken;
    String aliceToken;
    String adminToken;

    @BeforeEach
    void setUp() {
        data.reset();
        bob = data.user("bob");
        bobToken = data.accessToken(bob);
        aliceToken = data.accessToken(data.user("alice"));
        adminToken = data.accessToken(data.admin());
    }

    /** A printer that is ready for slicing, slicing on, and the web slicer open to {@code access}. */
    private void openWebSlicer(String access) {
        given().auth().oauth2(adminToken).contentType(ContentType.JSON)
                .body(TestData.printer("Bambu Lab P1S"))
                .post("/api/settings/printers").then().statusCode(201);
        putSlicing(true, access);
    }

    private void putSlicing(boolean enabled, String access) {
        Map<String, Object> slicing = TestData.slicingSettings(enabled);
        slicing.put("webSlicer", access);
        given().auth().oauth2(adminToken).contentType(ContentType.JSON).body(slicing)
                .put("/api/settings/slicing").then().statusCode(200);
    }

    private ValidatableResponse status(String token) {
        return given().auth().oauth2(token).get("/api/web-slicer/status").then().statusCode(200);
    }

    private ValidatableResponse uploadDraft(String token, String filename, byte[] content) {
        return given().auth().oauth2(token)
                .multiPart("file", filename, content, "application/octet-stream")
                .post("/api/web-slicer/drafts").then();
    }

    private int createDraft(String token) {
        return uploadDraft(token, "cube.stl", ModelFiles.cubeStl(10)).statusCode(201).extract().path("id");
    }

    private JsonNode sceneHeader(String token, String path) {
        byte[] body = given().auth().oauth2(token).get(path)
                .then().statusCode(200)
                .contentType(SceneEncoder.MEDIA_TYPE)
                .header("Cache-Control", "private, no-store")
                .extract().asByteArray();
        // RestAssured already unpacked the gzip.
        return MeshFiles.decodeScene(body, false).header();
    }

    private long filesIn(Path directory) throws Exception {
        if (!Files.exists(directory)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.count();
        }
    }

    private Path draftDirectory(User owner) {
        return data.storageRoot().resolve("drafts").resolve(String.valueOf(owner.id));
    }

    @Transactional
    void ageDrafts(Instant createdAt) {
        em.createNativeQuery("UPDATE slicer_drafts SET created_at = ?1").setParameter(1, createdAt).executeUpdate();
    }

    @Test
    void offByDefaultForEveryone() {
        status(adminToken).body("available", is(false));
        status(bobToken).body("available", is(false));
        given().auth().oauth2(adminToken).get("/api/web-slicer/drafts").then().statusCode(403)
                .body("message", is("The web slicer is not available"));
        uploadDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10)).statusCode(403);
        given().get("/api/web-slicer/status").then().statusCode(401);
    }

    @Test
    void adminsOnlyKeepsUsersOut() {
        openWebSlicer("ADMINS");

        status(adminToken).body("available", is(true));
        status(bobToken).body("available", is(false));
        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts").then().statusCode(403);
        given().auth().oauth2(adminToken).get("/api/web-slicer/drafts").then().statusCode(200).body("", empty());
    }

    @Test
    void switchingSlicingOffClosesTheWebSlicer() {
        openWebSlicer("EVERYONE");
        status(bobToken).body("available", is(true));

        putSlicing(false, "OFF");

        status(bobToken).body("available", is(false));
    }

    @Test
    void draftsCanBeOpenedListedAndClosed() throws Exception {
        openWebSlicer("EVERYONE");

        uploadDraft(bobToken, "../cube.stl", ModelFiles.cubeStl(10)).statusCode(201)
                .body("filename", is("cube.stl"))
                .body("sizeBytes", is(ModelFiles.cubeStl(10).length))
                .body("createdAt", notNullValue())
                .body("expiresAt", notNullValue());
        int second = createDraft(bobToken);

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts").then().statusCode(200)
                .body("id", contains(second, second - 1));
        given().auth().oauth2(aliceToken).get("/api/web-slicer/drafts").then().statusCode(200).body("", empty());
        assertEquals(2, filesIn(draftDirectory(bob)));

        given().auth().oauth2(aliceToken).delete("/api/web-slicer/drafts/" + second).then().statusCode(404);
        given().auth().oauth2(bobToken).delete("/api/web-slicer/drafts/" + second).then().statusCode(204);
        given().auth().oauth2(bobToken).delete("/api/web-slicer/drafts/" + second).then().statusCode(404);
        assertEquals(1, filesIn(draftDirectory(bob)));
    }

    @Test
    void draftsAreCheckedLikeUploads() throws Exception {
        openWebSlicer("EVERYONE");

        uploadDraft(bobToken, "notes.txt", ModelFiles.cubeStl(10)).statusCode(400)
                .body("message", is("Only .stl, .3mf files are allowed"));
        uploadDraft(bobToken, "broken.3mf", new byte[]{1, 2, 3}).statusCode(400)
                .body("message", is("The file is not a valid 3MF file"));
        given().auth().oauth2(bobToken).contentType("multipart/form-data").multiPart("other", "x")
                .post("/api/web-slicer/drafts").then().statusCode(400);
        assertEquals(0, filesIn(draftDirectory(bob)));
    }

    @Test
    void atMostThreeDrafts() throws Exception {
        openWebSlicer("EVERYONE");
        createDraft(bobToken);
        createDraft(bobToken);
        createDraft(bobToken);

        uploadDraft(bobToken, "cube.stl", ModelFiles.cubeStl(10)).statusCode(409)
                .body("message", is("You can have at most 3 drafts open. Close a draft first"));
        assertEquals(3, filesIn(draftDirectory(bob)));
        createDraft(aliceToken);
    }

    @Test
    void closingWorksWhileTheWebSlicerIsOff() {
        openWebSlicer("EVERYONE");
        int id = createDraft(bobToken);
        putSlicing(true, "OFF");

        given().auth().oauth2(bobToken).delete("/api/web-slicer/drafts/" + id).then().statusCode(204);
    }

    @Test
    void draftSceneIsOnTheDefaultPrintersBed() {
        openWebSlicer("EVERYONE");
        int id = createDraft(bobToken);

        JsonNode header = sceneHeader(bobToken, "/api/web-slicer/drafts/" + id + "/scene");

        assertEquals(256, header.path("bed").path("x").asInt());
        assertEquals(1, header.path("objects").size());
        assertEquals(12, header.path("objects").path(0).path("parts").path(0).path("triangles").asInt());
        given().auth().oauth2(aliceToken).get("/api/web-slicer/drafts/" + id + "/scene").then().statusCode(404);
    }

    @Test
    void sceneOfAModelTheSlicerCantOpen() {
        openWebSlicer("EVERYONE");
        int detailed = uploadDraft(bobToken, "big.stl", ModelFiles.binaryStl(1001)).statusCode(201)
                .extract().path("id");

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + detailed + "/scene").then().statusCode(422)
                .body("message", is("This model is too detailed for the slicer"));
    }

    @Test
    void sceneOfAFileWithoutGeometry() {
        openWebSlicer("EVERYONE");
        int empty = uploadDraft(bobToken, "empty.3mf", ModelFiles.threeMf()).statusCode(201).extract().path("id");

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + empty + "/scene").then().statusCode(422)
                .body("message", is("This file can't be opened in the slicer"));
    }

    @Test
    void missingDraftFileIsNotFound() throws Exception {
        openWebSlicer("EVERYONE");
        int id = createDraft(bobToken);
        try (Stream<Path> files = Files.list(draftDirectory(bob))) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts/" + id + "/scene").then().statusCode(404);
    }

    @Test
    void requestFileSceneForWhoMaySeeTheRequest() {
        openWebSlicer("EVERYONE");
        ExtractableResponse<Response> created = given().auth().oauth2(bobToken)
                .multiPart("name", "Model")
                .multiPart("file", "cube.stl", ModelFiles.cubeStl(10), "application/octet-stream")
                .post("/api/requests").then().statusCode(201).extract();
        String path = "/api/web-slicer/requests/" + created.path("id") + "/files/" + created.path("files[0].id")
                + "/scene";

        assertEquals(1, sceneHeader(bobToken, path).path("objects").size());
        assertEquals(1, sceneHeader(adminToken, path).path("objects").size());
        given().auth().oauth2(aliceToken).get(path).then().statusCode(404);
    }

    @Test
    void expiredDraftsAreDeleted() throws Exception {
        openWebSlicer("EVERYONE");
        createDraft(bobToken);
        ageDrafts(Instant.now().minusSeconds(25 * 3600));
        createDraft(bobToken);

        assertEquals(1, service.deleteExpiredDrafts(Instant.now()));

        given().auth().oauth2(bobToken).get("/api/web-slicer/drafts").then().statusCode(200).body("", hasSize(1));
        assertEquals(1, filesIn(draftDirectory(bob)));
        assertEquals(0, service.deleteExpiredDrafts(Instant.now()));
    }

    @Test
    void deletingAUserDeletesTheirDrafts() throws Exception {
        openWebSlicer("EVERYONE");
        createDraft(bobToken);

        given().auth().oauth2(adminToken).delete("/api/users/" + bob.id).then().statusCode(204);

        assertEquals(0, drafts.countOwn(bob.id));
        assertFalse(Files.exists(draftDirectory(bob)));
    }
}
