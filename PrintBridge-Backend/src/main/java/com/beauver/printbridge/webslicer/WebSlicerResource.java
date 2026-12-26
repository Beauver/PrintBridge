package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.auth.CurrentUser;
import com.beauver.printbridge.common.ratelimit.RateLimit;
import com.beauver.printbridge.common.ratelimit.RateLimitKey;
import com.beauver.printbridge.printrequest.dto.PrintRequestDto;
import com.beauver.printbridge.printrequest.file.UploadedModel;
import com.beauver.printbridge.slicing.dto.SlicerProfilesDto;
import com.beauver.printbridge.user.Role;
import com.beauver.printbridge.webslicer.dto.EditorSliceDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceOptionsDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceRequestDto;
import com.beauver.printbridge.webslicer.dto.SendDraftRequestDto;
import com.beauver.printbridge.webslicer.dto.SendFileRequestDto;
import com.beauver.printbridge.webslicer.dto.SliceOverridesDto;
import com.beauver.printbridge.webslicer.dto.SlicerDraftDto;
import com.beauver.printbridge.webslicer.dto.WebSlicerStatusDto;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * The web slicer (#108): whether the caller may use it, the drafts of the Slicer page, and the
 * scenes the editor loads; slicing the editor's arrangement (#109). Who may use it is decided by
 * {@link WebSlicerService}.
 */
@Path("/web-slicer")
@RolesAllowed({Role.USER_ROLE, Role.ADMIN_ROLE})
public class WebSlicerResource {

    @Inject
    WebSlicerService service;

    @Inject
    EditorSliceService slices;

    @Inject
    EditorSendService sends;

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

    /** What the editor's slice settings offer for a draft (#109). */
    @GET
    @Path("/drafts/{id}/slice-options")
    @Produces(MediaType.APPLICATION_JSON)
    public EditorSliceOptionsDto getDraftSliceOptions(@PathParam("id") long id) {
        return slices.getOptions(service.getDraftSource(id, currentUser.caller()));
    }

    /** What the editor's slice settings offer for a request file (#109). */
    @GET
    @Path("/requests/{id}/files/{fileId}/slice-options")
    @Produces(MediaType.APPLICATION_JSON)
    public EditorSliceOptionsDto getFileSliceOptions(@PathParam("id") long id, @PathParam("fileId") long fileId) {
        return slices.getOptions(service.getFileSource(id, fileId, currentUser.caller()));
    }

    /** Process and filament profiles for an owned printer and nozzle (#109); 503 when the slicer can't be asked. */
    @GET
    @Path("/profiles")
    @Produces(MediaType.APPLICATION_JSON)
    public SlicerProfilesDto getProfiles(@QueryParam("printerId") long printerId,
                                         @QueryParam("nozzle") BigDecimal nozzle) {
        return slices.getProfiles(printerId, nozzle, currentUser.caller());
    }

    /** Infill, walls and supports of a process profile (#109); 503 when the slicer can't be asked. */
    @GET
    @Path("/process-overrides")
    @Produces(MediaType.APPLICATION_JSON)
    public SliceOverridesDto getProcessOverrides(@QueryParam("process") String process) {
        return slices.getProcessOverrides(process, currentUser.caller());
    }

    /** Slices the editor's arrangement of a draft (#109); the result follows at {@code /slices/{id}}. */
    @POST
    @Path("/drafts/{id}/slices")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimit(limit = 20, windowSeconds = 60, per = RateLimitKey.USER)
    public Response sliceDraft(@PathParam("id") long id, @NotNull @Valid EditorSliceRequestDto request) {
        EditorSource source = service.getDraftSource(id, currentUser.caller());
        return accepted(slices.slice(source, request, currentUser.caller()));
    }

    /** Slices the editor's arrangement of a request file (#109); nothing about the file changes. */
    @POST
    @Path("/requests/{id}/files/{fileId}/slices")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimit(limit = 20, windowSeconds = 60, per = RateLimitKey.USER)
    public Response sliceFile(@PathParam("id") long id, @PathParam("fileId") long fileId,
                              @NotNull @Valid EditorSliceRequestDto request) {
        EditorSource source = service.getFileSource(id, fileId, currentUser.caller());
        return accepted(slices.slice(source, request, currentUser.caller()));
    }

    /**
     * Sends a draft's edited project to PrintBridge as a new request (#111); the draft is closed.
     * 201 with the request.
     */
    @POST
    @Path("/drafts/{id}/send")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimit(limit = 20, windowSeconds = 60, per = RateLimitKey.USER)
    public Response sendDraft(@PathParam("id") long id, @NotNull @Valid SendDraftRequestDto request) {
        return Response.status(Response.Status.CREATED)
                .entity(sends.sendDraft(id, request, currentUser.caller()))
                .build();
    }

    /**
     * Sends a request file's edited project back to its request, as another file or in the file's
     * place (#111). 409 when the caller may no longer change the request's files.
     */
    @POST
    @Path("/requests/{id}/files/{fileId}/send")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimit(limit = 20, windowSeconds = 60, per = RateLimitKey.USER)
    public PrintRequestDto sendFile(@PathParam("id") long id, @PathParam("fileId") long fileId,
                                    @NotNull @Valid SendFileRequestDto request) {
        return sends.sendFile(id, fileId, request, currentUser.caller());
    }

    /** An editor slice of the caller: waiting, running, failed or its result (#109). */
    @GET
    @Path("/slices/{sliceId}")
    @Produces(MediaType.APPLICATION_JSON)
    public EditorSliceDto getSlice(@PathParam("sliceId") String sliceId) {
        return slices.getSlice(sliceId, currentUser.caller());
    }

    /**
     * The G-code of one of the editor's plates of the caller's slice, for the preview (#113).
     * Gzipped on the fly: G-code shrinks to a fifth.
     */
    @GET
    @Path("/slices/{sliceId}/plates/{plate}/gcode")
    @Produces({"text/x-gcode", MediaType.APPLICATION_JSON})
    public Response getPlateGcode(@PathParam("sliceId") String sliceId, @PathParam("plate") int plate) {
        java.nio.file.Path gcode = slices.getPlateGcode(sliceId, plate, currentUser.caller());
        StreamingOutput body = output -> {
            try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
                Files.copy(gcode, gzip);
            }
        };
        return Response.ok(body, "text/x-gcode")
                .header("Content-Encoding", "gzip")
                .header("Cache-Control", "private, no-store")
                .build();
    }

    private static Response accepted(EditorSliceDto slice) {
        return Response.status(Response.Status.ACCEPTED).entity(slice).build();
    }

    /** Gzipped by {@link SceneEncoder}; browsers unpack it themselves. */
    private static Response scene(byte[] gzipped) {
        return Response.ok(gzipped, SceneEncoder.MEDIA_TYPE)
                .header("Content-Encoding", "gzip")
                .header("Cache-Control", "private, no-store")
                .build();
    }
}
