package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.modelfile.project.InvalidLayoutException;
import com.beauver.printbridge.modelfile.project.LayoutObject;
import com.beauver.printbridge.modelfile.project.LayoutPlate;
import com.beauver.printbridge.modelfile.project.ProjectLayout;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a new OrcaSlicer project from the objects of an editor scene (#109), for files that aren't
 * Bambu Studio / OrcaSlicer projects (STL, plain 3MF): every object with its parts, placed as the
 * layout says, and the plates. It has no settings of its own, so it is sliced with chosen profiles.
 */
public final class NewProjectWriter {

    /**
     * OrcaSlicer only reads the plates of a 3MF it recognises as a project of its own (or of Bambu
     * Studio), by this application name and the 3MF version below.
     */
    static final String APPLICATION = "OrcaSlicer-2.5.0";
    private static final String IDENTITY_MATRIX = "1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1";
    private static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
             <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
             <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
             <Default Extension="config" ContentType="text/xml"/>
            </Types>
            """;
    private static final String RELATIONSHIPS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
             <Relationship Target="/3D/3dmodel.model" Id="rel-1" \
            Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
            </Relationships>
            """;

    private NewProjectWriter() {
    }

    /** {@code scene}: the file read for the editor; its placements are replaced by the layout's. */
    public static void write(EditorScene scene, ProjectLayout layout, Path target) throws IOException {
        List<Placed> placed = place(scene, layout);
        try (OutputStream file = Files.newOutputStream(target);
             ZipOutputStream zip = new ZipOutputStream(file)) {
            writeEntry(zip, "[Content_Types].xml", CONTENT_TYPES);
            writeEntry(zip, "_rels/.rels", RELATIONSHIPS);
            zip.putNextEntry(new ZipEntry("3D/3dmodel.model"));
            Writer writer = new BufferedWriter(new OutputStreamWriter(new UnclosableOutputStream(zip),
                    StandardCharsets.UTF_8));
            writeModel(writer, placed);
            writer.close();
            zip.closeEntry();
            writeEntry(zip, BambuProject.MODEL_SETTINGS, modelSettings(placed, layout));
        }
    }

    /** The scene's objects in the layout's order, each with its object ids in the new file. */
    private static List<Placed> place(EditorScene scene, ProjectLayout layout) {
        if (layout.plates().isEmpty()) {
            throw new InvalidLayoutException("Nothing to place");
        }
        Map<Integer, SceneObject> byItem = new HashMap<>();
        for (SceneObject object : scene.objects()) {
            byItem.put(object.buildItem(), object);
        }
        PlateGrid grid = new PlateGrid(layout.plates().size(), layout.bed());
        List<Placed> placed = new ArrayList<>();
        int nextId = 1;
        for (int index = 0; index < layout.plates().size(); index++) {
            int plate = index + 1;
            for (LayoutObject object : layout.plates().get(index).objects()) {
                SceneObject sceneObject = byItem.remove(object.buildItem());
                if (sceneObject == null) {
                    throw new InvalidLayoutException("Object " + object.buildItem()
                            + " isn't in the model or is placed twice");
                }
                List<Integer> partIds = new ArrayList<>();
                List<Integer> slots = new ArrayList<>();
                for (ScenePart part : sceneObject.parts()) {
                    partIds.add(nextId++);
                    slots.add(object.partSlots().getOrDefault(part.part(), part.slot()));
                }
                int objectId = nextId++;
                String name = sceneObject.name();
                if (name == null || name.isBlank()) {
                    name = "Object " + (object.buildItem() + 1);
                }
                placed.add(new Placed(plate, objectId, partIds, slots, name, sceneObject.parts(),
                        object.placement().then(grid.toPlate(plate)).toAttribute()));
            }
        }
        return placed;
    }

    private static void writeModel(Writer writer, List<Placed> placed) throws IOException {
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        writer.write("<model unit=\"millimeter\" xml:lang=\"en-US\" "
                + "xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n");
        writer.write(" <metadata name=\"Application\">" + APPLICATION + "</metadata>\n");
        writer.write(" <metadata name=\"BambuStudio:3mfVersion\">1</metadata>\n");
        writer.write(" <resources>\n");
        for (Placed object : placed) {
            for (int part = 0; part < object.parts().size(); part++) {
                writer.write("  <object id=\"" + object.partIds().get(part) + "\" type=\"model\">");
                writeMesh(writer, object.parts().get(part));
                writer.write("</object>\n");
            }
            writer.write("  <object id=\"" + object.objectId() + "\" type=\"model\"><components>");
            for (int partId : object.partIds()) {
                writer.write("<component objectid=\"" + partId + "\"/>");
            }
            writer.write("</components></object>\n");
        }
        writer.write(" </resources>\n <build>\n");
        for (Placed object : placed) {
            writer.write("  <item objectid=\"" + object.objectId() + "\" transform=\"" + object.transform()
                    + "\" printable=\"1\"/>\n");
        }
        writer.write(" </build>\n</model>\n");
    }

    private static void writeMesh(Writer writer, ScenePart part) throws IOException {
        float[] positions = part.positions();
        writer.write("<mesh><vertices>");
        for (int i = 0; i + 2 < positions.length; i += 3) {
            writer.write("<vertex x=\"" + positions[i] + "\" y=\"" + positions[i + 1] + "\" z=\"" + positions[i + 2]
                    + "\"/>");
        }
        writer.write("</vertices><triangles>");
        int[] indices = part.indices();
        for (int i = 0; i + 2 < indices.length; i += 3) {
            writer.write("<triangle v1=\"" + indices[i] + "\" v2=\"" + indices[i + 1] + "\" v3=\"" + indices[i + 2]
                    + "\"/>");
        }
        writer.write("</triangles></mesh>");
    }

    /** Names, parts and plates, as OrcaSlicer writes them. */
    private static String modelSettings(List<Placed> placed, ProjectLayout layout) {
        StringBuilder text = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<config>\n");
        for (Placed object : placed) {
            text.append(" <object id=\"").append(object.objectId()).append("\">\n");
            metadata(text, "  ", "name", object.name());
            metadata(text, "  ", "extruder", String.valueOf(object.slots().getFirst()));
            for (int part = 0; part < object.partIds().size(); part++) {
                text.append("  <part id=\"").append(object.partIds().get(part)).append("\" subtype=\"normal_part\">\n");
                metadata(text, "   ", "name", object.name());
                metadata(text, "   ", "matrix", IDENTITY_MATRIX);
                metadata(text, "   ", "extruder", String.valueOf(object.slots().get(part)));
                text.append("  </part>\n");
            }
            text.append(" </object>\n");
        }
        for (int index = 0; index < layout.plates().size(); index++) {
            int plate = index + 1;
            text.append(" <plate>\n");
            metadata(text, "  ", "plater_id", String.valueOf(plate));
            metadata(text, "  ", "plater_name", nameOf(layout.plates().get(index)));
            metadata(text, "  ", "locked", "false");
            for (Placed object : placed) {
                if (object.plate() == plate) {
                    text.append("  <model_instance>\n");
                    metadata(text, "   ", "object_id", String.valueOf(object.objectId()));
                    metadata(text, "   ", "instance_id", "0");
                    text.append("  </model_instance>\n");
                }
            }
            text.append(" </plate>\n");
        }
        return text.append("</config>\n").toString();
    }

    private static void metadata(StringBuilder text, String indent, String key, String value) {
        text.append(indent).append("<metadata key=\"").append(key).append("\" value=\"").append(escape(value))
                .append("\"/>\n");
    }

    private static String nameOf(LayoutPlate plate) {
        if (plate.name() == null) {
            return "";
        }
        return plate.name();
    }

    static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /**
     * An object of the new file: its parts get the ids {@code partIds} and the filament slots
     * {@code slots}, the object {@code objectId}.
     */
    private record Placed(int plate, int objectId, List<Integer> partIds, List<Integer> slots, String name,
                          List<ScenePart> parts, String transform) {
    }
}
