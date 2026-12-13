package com.beauver.printbridge.preview;

import com.beauver.printbridge.auth.Caller;
import com.beauver.printbridge.common.error.ResourceNotFoundException;
import com.beauver.printbridge.common.error.UnprocessableContentException;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.PreviewMeshReader;
import com.beauver.printbridge.modelfile.ModelFileType;
import com.beauver.printbridge.printrequest.PrintRequestService;
import com.beauver.printbridge.printrequest.file.StoredFile;
import com.beauver.printbridge.printrequest.file.UploadedModel;
import com.beauver.printbridge.settings.printer.BuildPlate;
import com.beauver.printbridge.settings.printer.PrinterSettings;
import com.beauver.printbridge.settings.SettingsService;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.slicing.SlicingService;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.file.Path;
import java.util.Optional;

/**
 * 3D preview of model files (#13): meshes of uploaded files and of files that are about to be
 * uploaded, and the plate images Bambu files carry. Who may see a file is decided by
 * {@link PrintRequestService#file}, like for the download.
 */
@ApplicationScoped
public class PreviewService {

    static final String TOO_DETAILED = "This model is too detailed for a preview";
    static final String NOT_AVAILABLE = "No preview available for this file";

    @Inject
    PrintRequestService requests;

    @Inject
    SettingsService settings;

    @Inject
    SlicingService slicing;

    @Inject
    PreviewMeshReader reader;

    @Inject
    MeshEncoder encoder;

    /** About 36 MB of mesh data at the default; more makes browsers struggle. */
    @ConfigProperty(name = "printbridge.preview.max-triangles", defaultValue = "2000000")
    long maxTriangles;

    /** The encoded mesh of a request file, on the bed of the printer its fit check uses. */
    public byte[] ofFile(long requestId, long fileId, Caller caller) {
        StoredFile file = requests.file(requestId, fileId, caller);
        return encode(file.path(), typeOf(file), fileBed(fileId));
    }

    /** The encoded mesh of a file that isn't uploaded yet, on the default printer's bed. Nothing is stored. */
    public byte[] ofUpload(UploadedModel upload) {
        ModelFileType type = requests.checkUpload(upload);
        return encode(upload.path(), type, defaultBed());
    }

    /**
     * The bed a request file is shown on: of the printer it was sliced for while that is still
     * owned, else the default printer's; {@code null} without printers.
     */
    public PreviewBed fileBed(long fileId) {
        String slicedFor = slicing.find(fileId)
                .filter(result -> result.status == SliceStatus.DONE)
                .map(result -> result.printer)
                .orElse(null);
        return settings.getSlicing().fitPrinter(slicedFor).map(PreviewService::bed).orElse(null);
    }

    /** The default printer's bed; {@code null} without printers. */
    public PreviewBed defaultBed() {
        return Optional.ofNullable(settings.getSlicing().defaultPrinter())
                .map(PreviewService::bed)
                .orElse(null);
    }

    /** The PNG Bambu Studio / OrcaSlicer saved of a plate. */
    public byte[] thumbnail(long requestId, long fileId, int plate, Caller caller) {
        StoredFile file = requests.file(requestId, fileId, caller);
        try {
            return reader.thumbnail(file.path(), typeOf(file), plate)
                    .orElseThrow(() -> new ResourceNotFoundException("This plate has no image"));
        } catch (ModelAnalysisException e) {
            throw new ResourceNotFoundException("This plate has no image");
        }
    }

    private byte[] encode(Path path, ModelFileType type, PreviewBed bed) {
        try {
            return encoder.encode(reader.read(path, type, bed, maxTriangles));
        } catch (ModelTooDetailedException e) {
            throw new UnprocessableContentException(TOO_DETAILED);
        } catch (ModelAnalysisException e) {
            Log.infof("No preview for %s: %s", path.getFileName(), e.getMessage());
            throw new UnprocessableContentException(NOT_AVAILABLE);
        }
    }

    /** Stored files keep the type's extension (see {@code PrintRequestService#create}). */
    public static ModelFileType typeOf(StoredFile file) {
        String name = file.path().getFileName().toString();
        return ModelFileType.fromExtension(name.substring(name.lastIndexOf('.') + 1))
                .orElseThrow(() -> new UnprocessableContentException(NOT_AVAILABLE));
    }

    /** The bed of a printer, as previews and the editor (#109) use it. */
    public static PreviewBed bed(PrinterSettings printer) {
        BuildPlate plate = printer.buildPlate();
        return new PreviewBed(plate.x(), plate.y(), plate.z());
    }
}
