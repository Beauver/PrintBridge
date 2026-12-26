package com.beauver.printbridge.modelfile.project;

import com.beauver.printbridge.modelfile.EditorSceneReader;
import com.beauver.printbridge.modelfile.ModelFileType;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.threemf.BambuProjectRewriter;
import com.beauver.printbridge.modelfile.threemf.NewProjectWriter;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes a model with the web slicer's layout as an OrcaSlicer project 3MF (#109): a Bambu Studio
 * / OrcaSlicer project is rewritten so everything but the layout stays, other files (STL, plain
 * 3MF) become a new project with their meshes.
 */
@ApplicationScoped
public class ProjectFileWriter {

    @Inject
    EditorSceneReader reader;

    /**
     * @param maxTriangles as for the editor scene: a model the editor couldn't open isn't written
     * @throws InvalidLayoutException when the layout doesn't fit the model
     */
    public void write(Path source, ModelFileType type, ProjectLayout layout, Path target, long maxTriangles)
            throws ModelAnalysisException {
        try {
            if (getSourceKind(source, type) == SourceKind.SLICER_PROJECT) {
                BambuProjectRewriter.rewrite(source, layout, target);
            } else {
                NewProjectWriter.write(reader.read(source, type, null, maxTriangles), layout, target);
            }
        } catch (ModelAnalysisException e) {
            throw e;
        } catch (IOException e) {
            throw new ModelAnalysisException("Could not write the project", e);
        }
    }

    /** Whether the file is a slicer project (rewritten) or a plain model (made into a new project). */
    public SourceKind getSourceKind(Path source, ModelFileType type) {
        if (type == ModelFileType.THREE_MF && BambuProjectRewriter.canRewrite(source)) {
            return SourceKind.SLICER_PROJECT;
        }
        return SourceKind.PLAIN_MODEL;
    }
}
