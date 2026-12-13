package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.support.MeshFiles;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneEncoderTest {

    final SceneEncoder encoder = new SceneEncoder();

    SceneEncoderTest() {
        encoder.objectMapper = new ObjectMapper();
    }

    @Test
    void writesObjectsWithTheirPartsInOrder() {
        double[] placement = {1, 0, 0, 0, 1, 0, 0, 0, 1, 10, 20, 0};
        EditorScene scene = new EditorScene(new PreviewBed(256, 256, 250),
                List.of(new PreviewPlate(1, "Lid")),
                List.of(new SceneObject(0, "Body", 1, placement,
                                List.of(new ScenePart("#FF0000", new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0},
                                                new int[]{0, 1, 2}),
                                        new ScenePart(null, new float[]{5, 5, 5, 6, 5, 5, 5, 6, 5},
                                                new int[]{2, 1, 0}))),
                        new SceneObject(3, null, 1, placement,
                                List.of(new ScenePart(null, new float[]{7, 0, 0, 8, 0, 0, 7, 1, 0},
                                        new int[]{0, 2, 1})))));

        MeshFiles.Decoded decoded = MeshFiles.decodeScene(encoder.encode(scene), true);

        assertEquals("{\"bed\":{\"x\":256,\"y\":256,\"z\":250},\"plates\":[{\"index\":1,\"name\":\"Lid\"}],"
                        + "\"objects\":[{\"buildItem\":0,\"name\":\"Body\",\"plate\":1,"
                        + "\"placement\":[1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,1.0,10.0,20.0,0.0],"
                        + "\"parts\":[{\"color\":\"#FF0000\",\"vertices\":3,\"triangles\":1},"
                        + "{\"color\":null,\"vertices\":3,\"triangles\":1}]},"
                        + "{\"buildItem\":3,\"name\":null,\"plate\":1,"
                        + "\"placement\":[1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,1.0,10.0,20.0,0.0],"
                        + "\"parts\":[{\"color\":null,\"vertices\":3,\"triangles\":1}]}]}",
                decoded.header().toString());
        ByteBuffer body = decoded.body();
        assertEquals(1f, body.getFloat(12));
        assertEquals(5f, body.getFloat(48));
        assertEquals(7f, body.getFloat(96));
        assertEquals(2, body.getInt(132 + 4));
        assertEquals(144, body.remaining());
    }
}
