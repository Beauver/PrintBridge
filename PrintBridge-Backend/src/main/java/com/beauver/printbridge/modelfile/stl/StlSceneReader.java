package com.beauver.printbridge.modelfile.stl;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.geometry.Bounds;
import com.beauver.printbridge.modelfile.geometry.MeshBuilder;
import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.modelfile.mesh.SceneSlot;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** The editor scene of an STL (#108): one object on one plate, centred on the bed and standing on it. */
public final class StlSceneReader {

    private StlSceneReader() {
    }

    public static EditorScene read(Path file, PreviewBed bed, long maxTriangles) throws IOException {
        MeshBuilder builder = new MeshBuilder(maxTriangles);
        StlAnalyzer.readTriangles(file, builder);
        if (builder.triangleCount() == 0) {
            throw new ModelAnalysisException("The model has no triangles");
        }
        float[] positions = builder.positions();
        Bounds bounds = new Bounds();
        for (int i = 0; i + 2 < positions.length; i += 3) {
            bounds.add(positions[i], positions[i + 1], positions[i + 2]);
        }
        double centreX = 0;
        double centreY = 0;
        if (bed != null) {
            centreX = bed.x() / 2.0;
            centreY = bed.y() / 2.0;
        }
        Transform placement = Transform.translation(centreX - (bounds.minX() + bounds.maxX()) / 2,
                centreY - (bounds.minY() + bounds.maxY()) / 2, -bounds.minZ());
        SceneObject object = new SceneObject(0, 1, null, 1, placement.values(),
                List.of(ScenePart.unpainted(1, 1, positions, builder.indices())));
        return new EditorScene(bed, List.of(new PreviewPlate(1, null)), List.of(SceneSlot.UNKNOWN), List.of(object));
    }
}
