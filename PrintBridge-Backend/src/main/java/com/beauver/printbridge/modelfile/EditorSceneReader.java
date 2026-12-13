package com.beauver.printbridge.modelfile;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.stl.StlSceneReader;
import com.beauver.printbridge.modelfile.threemf.ThreeMfSceneReader;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Reads a model file for the web slicer's editor (#108): like {@link PreviewMeshReader}, but per
 * object, so each object keeps its own meshes and placement and can be moved on its own.
 */
@ApplicationScoped
public class EditorSceneReader {

    /**
     * @param bed          where to place the model; {@code null} centres it on 0, 0
     * @param maxTriangles more placed triangles than this give a
     *                     {@link com.beauver.printbridge.modelfile.exception.ModelTooDetailedException}
     */
    public EditorScene read(Path file, ModelFileType type, PreviewBed bed, long maxTriangles)
            throws ModelAnalysisException {
        try {
            return switch (type) {
                case STL -> StlSceneReader.read(file, bed, maxTriangles);
                case THREE_MF -> ThreeMfSceneReader.read(file, bed, maxTriangles);
            };
        } catch (ModelAnalysisException e) {
            throw e;
        } catch (IOException e) {
            throw new ModelAnalysisException("Could not read the file", e);
        }
    }
}
