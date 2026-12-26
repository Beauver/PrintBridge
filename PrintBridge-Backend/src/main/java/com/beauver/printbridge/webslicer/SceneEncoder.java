package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Writes an {@link EditorScene} for the web slicer's editor (#108), gzipped, in the same binary
 * layout as the preview mesh ({@code MeshEncoder}) but grouped per object. All numbers
 * little-endian:
 * <pre>
 * "PBS1"                  magic, 4 bytes
 * uint32 headerLength     bytes of the header, a multiple of 4
 * header                  UTF-8 JSON, padded with spaces:
 *                         {"bed": {"x","y","z"} | null, "plates": [{"index","name"}],
 *                          "slots": [{"type","color"}],
 *                          "objects": [{"buildItem","objectId","name","plate","placement": [12 numbers],
 *                                       "parts": [{"part","slot","painted","paintedSlot",
 *                                                  "vertices","triangles"}]}]}
 * per part, in order:     float32[vertices × 3] positions (mm), uint32[triangles × 3] indices
 * </pre>
 * {@code placement} is a 3MF transform: {@code m00 m01 m02 m10 m11 m12 m20 m21 m22 m30 m31 m32},
 * applied to row vectors, so the last three numbers are the translation. A painted mesh (#121) is
 * drawn in {@code paintedSlot} whatever its part's {@code slot}.
 */
@ApplicationScoped
public class SceneEncoder {

    public static final String MEDIA_TYPE = "application/vnd.printbridge.scene";
    static final byte[] MAGIC = "PBS1".getBytes(StandardCharsets.US_ASCII);

    @Inject
    ObjectMapper objectMapper;

    /** The gzipped bytes; to be sent with {@code Content-Encoding: gzip}. */
    public byte[] encode(EditorScene scene) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (OutputStream out = new GZIPOutputStream(bytes, 64 * 1024)) {
            byte[] header = header(scene);
            out.write(MAGIC);
            out.write(littleEndian(4).putInt(header.length).array());
            out.write(header);
            for (SceneObject object : scene.objects()) {
                for (ScenePart part : object.parts()) {
                    ByteBuffer positions = littleEndian(part.positions().length * 4);
                    positions.asFloatBuffer().put(part.positions());
                    out.write(positions.array());
                    ByteBuffer indices = littleEndian(part.indices().length * 4);
                    indices.asIntBuffer().put(part.indices());
                    out.write(indices.array());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private byte[] header(EditorScene scene) throws JsonProcessingException {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("bed", scene.bed());
        header.put("plates", scene.plates());
        header.put("slots", scene.slots());
        header.put("objects", scene.objects().stream().map(SceneEncoder::objectHeader).toList());
        StringBuilder json = new StringBuilder(objectMapper.writeValueAsString(header));
        while (json.toString().getBytes(StandardCharsets.UTF_8).length % 4 != 0) {
            json.append(' ');
        }
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, Object> objectHeader(SceneObject object) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("buildItem", object.buildItem());
        entry.put("objectId", object.objectId());
        entry.put("name", object.name());
        entry.put("plate", object.plate());
        entry.put("placement", object.placement());
        List<Map<String, Object>> parts = object.parts().stream().map(part -> {
            Map<String, Object> partEntry = new LinkedHashMap<>();
            partEntry.put("part", part.part());
            partEntry.put("slot", part.slot());
            partEntry.put("painted", part.painted());
            partEntry.put("paintedSlot", part.paintedSlot());
            partEntry.put("vertices", part.vertexCount());
            partEntry.put("triangles", part.triangleCount());
            return partEntry;
        }).toList();
        entry.put("parts", parts);
        return entry;
    }

    private static ByteBuffer littleEndian(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }
}
