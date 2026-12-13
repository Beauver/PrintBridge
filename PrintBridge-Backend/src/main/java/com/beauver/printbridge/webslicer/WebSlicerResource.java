package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.auth.CurrentUser;
import com.beauver.printbridge.common.ratelimit.RateLimit;
import com.beauver.printbridge.common.ratelimit.RateLimitKey;
import com.beauver.printbridge.printrequest.file.UploadedModel;
import com.beauver.printbridge.user.Role;
import com.beauver.printbridge.webslicer.dto.SlicerDraftDto;
import com.beauver.printbridge.webslicer.dto.WebSlicerStatusDto;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

import java.util.List;

/**
 * The web slicer (#108): whether the caller may use it, the drafts of the Slicer page, and the
 * scenes the editor loads. Who may use it is decided by {@link WebSlicerService}.
 */
@Path("/web-slicer")
@RolesAllowed({Role.USER_ROLE, Role.ADMIN_ROLE})
public class WebSlicerResource {

    @Inject
    WebSlicerService service;

    @Inject
    CurrentUser currentUser;

    @GET
    @Path("/status")
    @Produces(MediaType.APPLICATION_JSON)
    public WebSlicerStatusDto getStatus() {
        return service.getStatus(currentUser.caller());
    }

    @GET
    @Path("/drafts")
    @Produces(MediaType.APPLICATION_JSON)
    public List<SlicerDraftDto> getDrafts() {
        return service.getDrafts(currentUser.caller());
    }

    @POST
    @Path("/drafts")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimit(limit = 20, windowSeconds = 60, per = RateLimitKey.USER)
    public Response createDraft(@RestForm("file") @NotNull(message = "A model file is required") FileUpload file) {
        UploadedModel upload = new UploadedModel(file.fileName(), file.uploadedFile(), file.size());
        return Response.status(Response.Status.CREATED)
                .entity(service.createDraft(upload, currentUser.caller()))
                .build();
    }

    @DELETE
    @Path("/drafts/{id}")
    public Response deleteDraft(@PathParam("id") long id) {
        service.deleteDraft(id, currentUser.caller());
        return Response.noContent().build();
    }

    /** The draft's scene, see {@link SceneEncoder}. 422 when the file can't be opened. */
    @GET
    @Path("/drafts/{id}/scene")
    @Produces({SceneEncoder.MEDIA_TYPE, MediaType.APPLICATION_JSON})
    public Response getDraftScene(@PathParam("id") long id) {
        return scene(service.getDraftScene(id, currentUser.caller()));
    }

    /** The scene of a request file, see {@link SceneEncoder}. 422 when the file can't be opened. */
    @GET
    @Path("/requests/{id}/files/{fileId}/scene")
    @Produces({SceneEncoder.MEDIA_TYPE, MediaType.APPLICATION_JSON})
    public Response getFileScene(@PathParam("id") long id, @PathParam("fileId") long fileId) {
        return scene(service.getFileScene(id, fileId, currentUser.caller()));
    }

    /** Gzipped by {@link SceneEncoder}; browsers unpack it themselves. */
    private static Response scene(byte[] gzipped) {
        return Response.ok(gzipped, SceneEncoder.MEDIA_TYPE)
                .header("Content-Encoding", "gzip")
                .header("Cache-Control", "private, no-store")
                .build();
    }
}
