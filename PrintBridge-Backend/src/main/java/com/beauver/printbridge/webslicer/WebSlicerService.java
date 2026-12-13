package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.auth.Caller;
import com.beauver.printbridge.common.error.ConflictException;
import com.beauver.printbridge.common.error.ForbiddenException;
import com.beauver.printbridge.common.error.ResourceNotFoundException;
import com.beauver.printbridge.common.error.UnprocessableContentException;
import com.beauver.printbridge.common.transaction.AfterTransaction;
import com.beauver.printbridge.common.transaction.Transactions;
import com.beauver.printbridge.modelfile.EditorSceneReader;
import com.beauver.printbridge.modelfile.ModelFileType;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.preview.PreviewService;
import com.beauver.printbridge.printrequest.PrintRequestService;
import com.beauver.printbridge.printrequest.file.StoredFile;
import com.beauver.printbridge.printrequest.file.UploadedModel;
import com.beauver.printbridge.settings.SettingsService;
import com.beauver.printbridge.storage.FileStorage;
import com.beauver.printbridge.user.UserDeleted;
import com.beauver.printbridge.webslicer.dto.SlicerDraftDto;
import com.beauver.printbridge.webslicer.dto.WebSlicerStatusDto;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The web slicer (#108): who may use it, the drafts of the Slicer page and the scenes the editor
 * edits. A draft is a model file a user opened on the Slicer page; it lives at most
 * {@link #DRAFT_LIFETIME} and a user has at most {@link #MAX_DRAFTS}. Request files are opened
 * where they are, under the same access rules as downloading them.
 */
@ApplicationScoped
public class WebSlicerService {

    static final int MAX_DRAFTS = 3;
    static final Duration DRAFT_LIFETIME = Duration.ofHours(24);
    static final String NOT_AVAILABLE = "The web slicer is not available";
    static final String DRAFT_NOT_FOUND = "Draft not found";
    static final String TOO_DETAILED = "This model is too detailed for the slicer";
    static final String CANNOT_OPEN = "This file can't be opened in the slicer";
    /** Drafts live next to the request directories, which are named by number. */
    private static final String DRAFTS_DIRECTORY = "drafts";

    @Inject
    SettingsService settings;

    @Inject
    SlicerDraftRepository drafts;

    @Inject
    SlicerDraftMapper mapper;

    @Inject
    PrintRequestService requests;

    @Inject
    PreviewService previews;

    @Inject
    EditorSceneReader reader;

    @Inject
    SceneEncoder encoder;

    @Inject
    FileStorage storage;

    @Inject
    AfterTransaction afterTransaction;

    @Inject
    Transactions transactions;

    /** The same limit as the preview: the editor draws every triangle too. */
    @ConfigProperty(name = "printbridge.preview.max-triangles", defaultValue = "2000000")
    long maxTriangles;

    public WebSlicerStatusDto getStatus(Caller caller) {
        return new WebSlicerStatusDto(isAvailable(caller));
    }

    /** The caller's drafts, newest first. */
    @Transactional
    public List<SlicerDraftDto> getDrafts(Caller caller) {
        checkAvailable(caller);
        return drafts.listOwnNewestFirst(caller.id()).stream().map(mapper::toDto).toList();
    }

    /**
     * Stores an upload as a draft of the caller. It goes through the same checks and limits as a
     * request upload. Not one transaction, like a request upload (#39): the copy happens outside.
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public SlicerDraftDto createDraft(UploadedModel upload, Caller caller) {
        checkAvailable(caller);
        transactions.run(() -> checkDraftLimit(caller));
        ModelFileType type = requests.checkUpload(upload);
        String filename = PrintRequestService.sanitizeFilename(upload.filename());
        String storagePath = storage.store(upload.path(), directoryOf(caller.id()), type.extension());
        try {
            SlicerDraft draft = transactions.call(() -> insertDraft(caller, filename, storagePath, type,
                    upload.size()));
            return mapper.toDto(draft);
        } catch (RuntimeException e) {
            storage.deleteFile(storagePath);
            throw e;
        }
    }

    /** Closes a draft of the caller; its file leaves the disk after the commit. Works while the slicer is off too. */
    @Transactional
    public void deleteDraft(long id, Caller caller) {
        SlicerDraft draft = drafts.findOwn(id, caller.id())
                .orElseThrow(() -> new ResourceNotFoundException(DRAFT_NOT_FOUND));
        drafts.delete(draft);
        String storagePath = draft.storagePath;
        afterTransaction.onCommit(() -> storage.deleteFile(storagePath));
    }

    /** The encoded scene of a draft of the caller, on the default printer's bed. */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public byte[] getDraftScene(long id, Caller caller) {
        EditorSource source = getDraftSource(id, caller);
        return encode(source.path(), source.type(), previews.defaultBed());
    }

    /**
     * The encoded scene of a request file, for everyone who may download it, on the bed its
     * preview uses.
     */
    public byte[] getFileScene(long requestId, long fileId, Caller caller) {
        EditorSource source = getFileSource(requestId, fileId, caller);
        return encode(source.path(), source.type(), previews.fileBed(fileId));
    }

    /** A draft of the caller to edit (#109); 403 while the web slicer isn't available to them. */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public EditorSource getDraftSource(long id, Caller caller) {
        checkAvailable(caller);
        SlicerDraft draft = transactions.call(() -> drafts.findOwn(id, caller.id())
                .orElseThrow(() -> new ResourceNotFoundException(DRAFT_NOT_FOUND)));
        Path path = storage.resolve(draft.storagePath);
        if (!Files.isRegularFile(path)) {
            Log.warnf("Draft file %s is missing on disk", draft.storagePath);
            throw new ResourceNotFoundException(DRAFT_NOT_FOUND);
        }
        return new EditorSource(path, draft.fileType, draft.originalFilename, false, 0);
    }

    /** A request file to edit (#109), for everyone who may download it; 403 as above. */
    public EditorSource getFileSource(long requestId, long fileId, Caller caller) {
        checkAvailable(caller);
        StoredFile file = requests.file(requestId, fileId, caller);
        return new EditorSource(file.path(), PreviewService.typeOf(file), file.filename(), true, fileId);
    }

    /** Removes the drafts older than {@link #DRAFT_LIFETIME}; their files leave the disk after the commit. */
    @Transactional
    public int deleteExpiredDrafts(Instant now) {
        List<SlicerDraft> expired = drafts.listCreatedBefore(now.minus(DRAFT_LIFETIME));
        for (SlicerDraft draft : expired) {
            drafts.delete(draft);
            String storagePath = draft.storagePath;
            afterTransaction.onCommit(() -> storage.deleteFile(storagePath));
        }
        return expired.size();
    }

    /** The rows go with the user (ON DELETE CASCADE); the files after the commit. */
    void onUserDeleted(@Observes UserDeleted deleted) {
        String directory = directoryOf(deleted.userId());
        afterTransaction.onCommit(() -> storage.deleteDirectory(directory));
    }

    private boolean isAvailable(Caller caller) {
        return settings.getSlicing().webSlicerAvailable(caller.admin());
    }

    /** 403 while the web slicer isn't available to the caller. */
    public void checkAvailable(Caller caller) {
        if (!isAvailable(caller)) {
            throw new ForbiddenException(NOT_AVAILABLE);
        }
    }

    private void checkDraftLimit(Caller caller) {
        if (drafts.countOwn(caller.id()) >= MAX_DRAFTS) {
            throw new ConflictException("You can have at most " + MAX_DRAFTS + " drafts open. Close a draft first");
        }
    }

    /** Checks the limit again: another upload may have finished in the meantime. */
    private SlicerDraft insertDraft(Caller caller, String filename, String storagePath, ModelFileType type,
                                   long size) {
        checkDraftLimit(caller);
        SlicerDraft draft = new SlicerDraft();
        draft.ownerId = caller.id();
        draft.originalFilename = filename;
        draft.storagePath = storagePath;
        draft.fileType = type;
        draft.sizeBytes = size;
        drafts.persist(draft);
        return draft;
    }

    private byte[] encode(Path path, ModelFileType type, PreviewBed bed) {
        try {
            return encoder.encode(reader.read(path, type, bed, maxTriangles));
        } catch (ModelTooDetailedException e) {
            throw new UnprocessableContentException(TOO_DETAILED);
        } catch (ModelAnalysisException e) {
            Log.infof("No editor scene for %s: %s", path.getFileName(), e.getMessage());
            throw new UnprocessableContentException(CANNOT_OPEN);
        }
    }

    private static String directoryOf(long ownerId) {
        return DRAFTS_DIRECTORY + "/" + ownerId;
    }
}
