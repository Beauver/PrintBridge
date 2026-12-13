package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.ReadBudget;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.project.InvalidLayoutException;
import com.beauver.printbridge.modelfile.project.LayoutObject;
import com.beauver.printbridge.modelfile.project.LayoutPlate;
import com.beauver.printbridge.modelfile.project.ProjectLayout;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLEventFactory;
import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLEventWriter;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.events.Attribute;
import javax.xml.stream.events.StartElement;
import javax.xml.stream.events.XMLEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Writes a Bambu Studio / OrcaSlicer project with the web slicer's layout (#109): a copy of the
 * original in which only the build items' placements, the plates and (optionally) a few project
 * settings change. Everything else (objects, parts, modifiers, painting, profiles) stays as it is.
 * Build items the layout leaves out are removed.
 */
public final class BambuProjectRewriter {

    /** Plate settings that stay with a plate number; the rest of a plate is written anew. */
    private static final Set<String> REWRITTEN_PLATE_KEYS = Set.of("plater_id", "plater_name", "locked", "index");
    /** Plate settings a new plate copies from plate 1 (which filaments go to which nozzle). */
    private static final Set<String> SHARED_PLATE_KEYS = Set.of("filament_map_mode", "filament_maps",
            "filament_volume_maps");
    /** Results of an earlier slice, which no longer match the plates. */
    private static final Pattern STALE_PARTS = Pattern.compile(
            "metadata/(slice_info\\.config|plate_\\d+\\.gcode(\\.md5)?|_rels/model_settings\\.config\\.rels)");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final XMLEventFactory EVENTS = XMLEventFactory.newInstance();
    private static final XMLOutputFactory OUTPUT = XMLOutputFactory.newInstance();

    private BambuProjectRewriter() {
    }

    /** Whether {@code file} is a Bambu Studio / OrcaSlicer project this class can rewrite. */
    public static boolean canRewrite(Path file) {
        try (ThreeMfPackage pkg = ThreeMfPackage.open(file, new ReadBudget())) {
            return BambuProject.isPresent(pkg);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static void rewrite(Path source, ProjectLayout layout, Path target) throws IOException {
        if (layout.plates().isEmpty()) {
            throw new InvalidLayoutException("Nothing to place");
        }
        try (ThreeMfPackage pkg = ThreeMfPackage.open(source, new ReadBudget());
             ZipFile zip = new ZipFile(source.toFile());
             OutputStream file = Files.newOutputStream(target);
             ZipOutputStream out = new ZipOutputStream(file)) {
            String rootModel = pkg.rootModelPath();
            List<Integer> objectIds = buildObjectIds(pkg, rootModel);
            Placements placements = Placements.of(layout, objectIds);
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = ThreeMfPackage.normalize(entry.getName());
                if (entry.isDirectory() || STALE_PARTS.matcher(name).matches()) {
                    continue;
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream in = zip.getInputStream(entry)) {
                    if (name.equals(rootModel)) {
                        writeRootModel(in, out, placements);
                    } else if (name.equals(ThreeMfPackage.normalize(BambuProject.MODEL_SETTINGS))) {
                        writeModelSettings(in, out, placements, layout);
                    } else if (name.equals(ThreeMfPackage.normalize(BambuProject.PROJECT_SETTINGS))
                            && !layout.projectSettings().isEmpty()) {
                        writeProjectSettings(in, out, layout.projectSettings());
                    } else {
                        in.transferTo(out);
                    }
                }
                out.closeEntry();
            }
        } catch (XMLStreamException e) {
            throw Xml.failure("Invalid 3MF model XML", e);
        }
    }

    /** The object id of every build item of the root model, in order. */
    private static List<Integer> buildObjectIds(ThreeMfPackage pkg, String rootModel)
            throws IOException, XMLStreamException {
        List<Integer> objectIds = new ArrayList<>();
        try (InputStream in = pkg.open(rootModel)) {
            XMLEventReader reader = Xml.eventReader(in);
            boolean inBuild = false;
            while (reader.hasNext()) {
                XMLEvent event = reader.nextEvent();
                if (event.isStartElement()) {
                    StartElement start = event.asStartElement();
                    String name = start.getName().getLocalPart();
                    if (name.equals("build")) {
                        inBuild = true;
                    } else if (inBuild && name.equals("item")) {
                        objectIds.add(objectIdOf(start));
                    }
                } else if (event.isEndElement() && event.asEndElement().getName().getLocalPart().equals("build")) {
                    inBuild = false;
                }
            }
            reader.close();
        }
        return objectIds;
    }

    private static int objectIdOf(StartElement item) throws ModelAnalysisException {
        Attribute attribute = item.getAttributeByName(new QName("objectid"));
        try {
            return Integer.parseInt(attribute.getValue().trim());
        } catch (NullPointerException | NumberFormatException e) {
            throw new ModelAnalysisException("Invalid build item", e);
        }
    }

    /** Copies the root model, with new transforms on the placed items and without the others. */
    private static void writeRootModel(InputStream in, OutputStream out, Placements placements)
            throws XMLStreamException {
        XMLEventReader reader = Xml.eventReader(in);
        XMLEventWriter writer = OUTPUT.createXMLEventWriter(new UnclosableOutputStream(out), "UTF-8");
        boolean inBuild = false;
        int itemIndex = 0;
        int skipDepth = 0;
        while (reader.hasNext()) {
            XMLEvent event = reader.nextEvent();
            if (skipDepth > 0) {
                if (event.isStartElement()) {
                    skipDepth++;
                } else if (event.isEndElement()) {
                    skipDepth--;
                }
                continue;
            }
            if (event.isStartElement()) {
                StartElement start = event.asStartElement();
                String name = start.getName().getLocalPart();
                if (name.equals("build")) {
                    inBuild = true;
                } else if (inBuild && name.equals("item")) {
                    Placed placed = placements.byItem().get(itemIndex);
                    itemIndex++;
                    if (placed == null) {
                        skipDepth = 1;
                        continue;
                    }
                    event = withTransform(start, placed.transform());
                }
            } else if (event.isEndElement() && event.asEndElement().getName().getLocalPart().equals("build")) {
                inBuild = false;
            }
            writer.add(event);
        }
        writer.flush();
        writer.close();
        reader.close();
    }

    private static StartElement withTransform(StartElement item, String transform) {
        List<Attribute> attributes = new ArrayList<>();
        Iterator<Attribute> existing = item.getAttributes();
        while (existing.hasNext()) {
            Attribute attribute = existing.next();
            if (!attribute.getName().getLocalPart().equals("transform")) {
                attributes.add(attribute);
            }
        }
        attributes.add(EVENTS.createAttribute("transform", transform));
        return EVENTS.createStartElement(item.getName(), attributes.iterator(), item.getNamespaces());
    }

    /** Replaces the plates: the layout's, with each object's instance. */
    private static void writeModelSettings(InputStream in, OutputStream out, Placements placements,
                                           ProjectLayout layout) throws IOException {
        Document document = Xml.document(new LimitedInputStream(in, new ReadBudget(), BambuProject.MODEL_SETTINGS,
                ReadBudget.MAX_METADATA_BYTES));
        Element config = document.getDocumentElement();
        Map<Integer, Element> oldPlates = new HashMap<>();
        Map<String, String> identifyIds = new HashMap<>();
        for (Element plate : children(config, "plate")) {
            readOldPlate(plate, oldPlates, identifyIds);
            config.removeChild(plate);
        }
        Node before = children(config, "assemble").stream().findFirst().orElse(null);
        for (int index = 0; index < layout.plates().size(); index++) {
            int number = index + 1;
            Element plate = document.createElement("plate");
            addMetadata(plate, "plater_id", String.valueOf(number));
            addMetadata(plate, "plater_name", nameOf(layout.plates().get(index)));
            addMetadata(plate, "locked", "false");
            copyPlateSettings(plate, oldPlates.get(number), oldPlates.get(1));
            for (Placed placed : placements.onPlate(number)) {
                Element instance = document.createElement("model_instance");
                addMetadata(instance, "object_id", String.valueOf(placed.objectId()));
                addMetadata(instance, "instance_id", String.valueOf(placed.instanceId()));
                String identifyId = identifyIds.get(placed.originalInstanceKey());
                if (identifyId != null) {
                    addMetadata(instance, "identify_id", identifyId);
                }
                plate.appendChild(instance);
            }
            config.insertBefore(plate, before);
        }
        Xml.write(document, new UnclosableOutputStream(out));
    }

    private static void readOldPlate(Element plate, Map<Integer, Element> oldPlates, Map<String, String> identifyIds) {
        String id = metadataOf(plate).get("plater_id");
        try {
            oldPlates.putIfAbsent(Integer.parseInt(id), plate);
        } catch (NumberFormatException e) {
            // A plate without a number keeps nothing.
        }
        for (Element instance : children(plate, "model_instance")) {
            Map<String, String> metadata = metadataOf(instance);
            String identifyId = metadata.get("identify_id");
            if (identifyId != null) {
                identifyIds.put(metadata.get("object_id") + "/" + metadata.get("instance_id"), identifyId);
            }
        }
    }

    /** The plate's own settings when it existed (thumbnails, filament maps), else plate 1's filament maps. */
    private static void copyPlateSettings(Element plate, Element oldPlate, Element firstPlate) {
        Element sourcePlate = oldPlate;
        Set<String> keys = null;
        if (sourcePlate == null) {
            sourcePlate = firstPlate;
            keys = SHARED_PLATE_KEYS;
        }
        if (sourcePlate == null) {
            return;
        }
        for (Element metadata : children(sourcePlate, "metadata")) {
            String key = metadata.getAttribute("key");
            if (REWRITTEN_PLATE_KEYS.contains(key) || (keys != null && !keys.contains(key))) {
                continue;
            }
            addMetadata(plate, key, metadata.getAttribute("value"));
        }
    }

    private static void writeProjectSettings(InputStream in, OutputStream out, Map<String, String> changes)
            throws IOException {
        byte[] bytes = new LimitedInputStream(in, new ReadBudget(), BambuProject.PROJECT_SETTINGS,
                ReadBudget.MAX_SETTINGS_BYTES).readAllBytes();
        if (!(JSON.readTree(bytes) instanceof ObjectNode settings)) {
            out.write(bytes);
            return;
        }
        changes.forEach(settings::put);
        out.write(JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(settings));
    }

    private static String nameOf(LayoutPlate plate) {
        if (plate.name() == null) {
            return "";
        }
        return plate.name();
    }

    private static void addMetadata(Element parent, String key, String value) {
        Element metadata = parent.getOwnerDocument().createElement("metadata");
        metadata.setAttribute("key", key);
        metadata.setAttribute("value", value);
        parent.appendChild(metadata);
    }

    private static Map<String, String> metadataOf(Element parent) {
        Map<String, String> values = new HashMap<>();
        for (Element metadata : children(parent, "metadata")) {
            values.put(metadata.getAttribute("key"), metadata.getAttribute("value"));
        }
        return values;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> elements = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element element
                    && element.getTagName().toLowerCase(Locale.ROOT).equals(name)) {
                elements.add(element);
            }
        }
        return elements;
    }

    /**
     * One placed build item.
     *
     * @param instanceId         its instance number among the kept items of the same object
     * @param originalInstanceId its instance number in the original, to keep its identity
     */
    private record Placed(int plate, int objectId, int instanceId, int originalInstanceId, String transform) {

        String originalInstanceKey() {
            return objectId + "/" + originalInstanceId;
        }
    }

    /** The layout matched to the build items: by item index, and per plate in order. */
    private record Placements(Map<Integer, Placed> byItem) {

        static Placements of(ProjectLayout layout, List<Integer> objectIds) {
            Map<Integer, LayoutObject> objects = new HashMap<>();
            Map<Integer, Integer> plateOf = new HashMap<>();
            for (int index = 0; index < layout.plates().size(); index++) {
                for (LayoutObject object : layout.plates().get(index).objects()) {
                    if (object.buildItem() < 0 || object.buildItem() >= objectIds.size()) {
                        throw new InvalidLayoutException("Object " + object.buildItem() + " isn't in the model");
                    }
                    if (objects.put(object.buildItem(), object) != null) {
                        throw new InvalidLayoutException("Object " + object.buildItem() + " is placed twice");
                    }
                    plateOf.put(object.buildItem(), index + 1);
                }
            }
            PlateGrid grid = new PlateGrid(layout.plates().size(), layout.bed());
            Map<Integer, Integer> keptPerObject = new HashMap<>();
            Map<Integer, Integer> seenPerObject = new HashMap<>();
            Map<Integer, Placed> byItem = new HashMap<>();
            for (int item = 0; item < objectIds.size(); item++) {
                int objectId = objectIds.get(item);
                int originalInstance = seenPerObject.merge(objectId, 1, Integer::sum) - 1;
                LayoutObject object = objects.get(item);
                if (object == null) {
                    continue;
                }
                int instance = keptPerObject.merge(objectId, 1, Integer::sum) - 1;
                int plate = plateOf.get(item);
                String transform = object.placement().then(grid.toPlate(plate)).toAttribute();
                byItem.put(item, new Placed(plate, objectId, instance, originalInstance, transform));
            }
            return new Placements(byItem);
        }

        List<Placed> onPlate(int plate) {
            return byItem.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue)
                    .filter(placed -> placed.plate() == plate)
                    .toList();
        }
    }
}
