package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.modelfile.mesh.SceneSlot;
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
                List.of(new SceneSlot("PLA", "#FF0000"), SceneSlot.UNKNOWN),
                List.of(new SceneObject(0, 4, "Body", 1, placement,
                                List.of(ScenePart.unpainted(5, 1, new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0},
                                                new int[]{0, 1, 2}),
                                        new ScenePart(6, 2, true, 1, new float[]{5, 5, 5, 6, 5, 5, 5, 6, 5},
                                                new int[]{2, 1, 0}))),
                        new SceneObject(3, 9, null, 1, placement,
                                List.of(ScenePart.unpainted(9, 1, new float[]{7, 0, 0, 8, 0, 0, 7, 1, 0},
                                        new int[]{0, 2, 1})))));

        MeshFiles.Decoded decoded = MeshFiles.decodeScene(encoder.encode(scene), true);

        assertEquals("{\"bed\":{\"x\":256,\"y\":256,\"z\":250},\"plates\":[{\"index\":1,\"name\":\"Lid\"}],"
                        + "\"slots\":[{\"type\":\"PLA\",\"color\":\"#FF0000\"},{\"type\":null,\"color\":null}],"
                        + "\"objects\":[{\"buildItem\":0,\"objectId\":4,\"name\":\"Body\",\"plate\":1,"
                        + "\"placement\":[1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,1.0,10.0,20.0,0.0],"
                        + "\"parts\":[{\"part\":5,\"slot\":1,\"painted\":false,\"paintedSlot\":0,"
                        + "\"vertices\":3,\"triangles\":1},"
                        + "{\"part\":6,\"slot\":2,\"painted\":true,\"paintedSlot\":1,"
                        + "\"vertices\":3,\"triangles\":1}]},"
                        + "{\"buildItem\":3,\"objectId\":9,\"name\":null,\"plate\":1,"
                        + "\"placement\":[1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,1.0,10.0,20.0,0.0],"
                        + "\"parts\":[{\"part\":9,\"slot\":1,\"painted\":false,\"paintedSlot\":0,"
                        + "\"vertices\":3,\"triangles\":1}]}]}",
                decoded.header().toString());
        ByteBuffer body = decoded.body();
        assertEquals(1f, body.getFloat(12));
        assertEquals(5f, body.getFloat(48));
        assertEquals(7f, body.getFloat(96));
        assertEquals(2, body.getInt(132 + 4));
        assertEquals(144, body.remaining());
    }
}
