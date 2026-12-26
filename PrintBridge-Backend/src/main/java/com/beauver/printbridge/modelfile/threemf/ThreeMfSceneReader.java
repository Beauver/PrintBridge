package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.ReadBudget;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.geometry.Bounds;
import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.modelfile.mesh.SceneSlot;
import com.beauver.printbridge.modelfile.threemf.ThreeMfGeometry.BuildItem;
import com.beauver.printbridge.modelfile.threemf.ThreeMfGeometry.ComponentFilter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The editor scene of a 3MF (#108): one object per build item, its meshes in the object's own
 * coordinates and its placement on the bed. Plates are placed like in the preview (see
 * {@code PreviewMeshReader}), with the same limits.
 */
public final class ThreeMfSceneReader {

    private ThreeMfSceneReader() {
    }

    public static EditorScene read(Path file, PreviewBed bed, long maxTriangles) throws IOException {
        ReadBudget budget = ReadBudget.placing(maxTriangles * ThreeMfMeshReader.PLACED_VERTICES_PER_TRIANGLE);
        try (ThreeMfPackage pkg = ThreeMfPackage.open(file, budget)) {
            ThreeMfGeometry geometry = ThreeMfGeometry.loadWithTriangles(pkg);
            Reading reading = new Reading(geometry, geometry.buildItems(), new TriangleCounter(maxTriangles));
            if (!BambuProject.isPresent(pkg)) {
                return singlePlate(reading, ComponentFilter.ALL, null, bed);
            }
            BambuProject project = BambuProject.read(pkg);
            if (project.plates().isEmpty()) {
                return singlePlate(reading, project::isPrintedPart, project, bed);
            }
            return plates(reading, project, bed);
        }
    }

    /** Everything in the build on one plate, centred on the bed together. */
    private static EditorScene singlePlate(Reading reading, ComponentFilter filter, BambuProject project,
                                           PreviewBed bed) throws IOException {
        List<ReadObject> objects = new ArrayList<>();
        for (int index = 0; index < reading.items().size(); index++) {
            readObject(reading, index, 1, filter, project).ifPresent(objects::add);
        }
        if (objects.isEmpty()) {
            throw new ModelAnalysisException("The 3MF contains no geometry");
        }
        return new EditorScene(bed, List.of(new PreviewPlate(1, null)), slots(project), centre(objects, bed));
    }

    private static EditorScene plates(Reading reading, BambuProject project, PreviewBed bed) throws IOException {
        Optional<ProjectSettings> settings = project.settings();
        Map<Integer, List<BuildItem>> itemsByObject = new HashMap<>();
        for (BuildItem item : reading.items()) {
            itemsByObject.computeIfAbsent(item.objectId(), id -> new ArrayList<>()).add(item);
        }
        Integer projectBedWidth = settings.map(ProjectSettings::bedWidth).orElse(null);
        Integer projectBedDepth = settings.map(ProjectSettings::bedDepth).orElse(null);
        int columns = (int) Math.ceil(Math.sqrt(project.plates().size()));
        List<PreviewPlate> plates = new ArrayList<>();
        List<SceneObject> objects = new ArrayList<>();
        for (BambuProject.Plate plate : project.plates()) {
            plates.add(new PreviewPlate(plate.index(), plate.name()));
            List<ReadObject> plateObjects = new ArrayList<>();
            for (BambuProject.Instance instance : plate.instances()) {
                Optional<BuildItem> item = ThreeMfAnalyzer.itemFor(itemsByObject, instance);
                if (item.isPresent()) {
                    int index = indexOf(reading.items(), item.get());
                    readObject(reading, index, plate.index(), project::isPrintedPart, project)
                            .ifPresent(plateObjects::add);
                }
            }
            if (projectBedWidth != null && projectBedDepth != null) {
                double[] offset = ThreeMfMeshReader.plateOffset(plate.index(), columns, projectBedWidth,
                        projectBedDepth, bed);
                objects.addAll(moved(plateObjects, Transform.translation(offset[0], offset[1], 0)));
            } else {
                objects.addAll(centre(plateObjects, bed));
            }
        }
        if (objects.isEmpty()) {
            throw new ModelAnalysisException("The project has no objects on its plates");
        }
        return new EditorScene(bed, plates, slots(project), objects);
    }

    /**
     * The meshes of one build item in the object's own coordinates (the components' transforms
     * applied, the item's not), and where the item puts them. Empty when nothing of it is printed.
     */
    private static Optional<ReadObject> readObject(Reading reading, int index, int plate, ComponentFilter filter,
                                                   BambuProject project) throws IOException {
        BuildItem item = reading.items().get(index);
        Transform placement = item.transform();
        BuildItem unplaced = new BuildItem(item.objectId(), item.path(), Transform.identity());
        List<ScenePart> parts = new ArrayList<>();
        Bounds bounds = new Bounds();
        int filamentCount = ThreeMfMeshReader.filamentCount(project);
        reading.geometry().meshes(unplaced, filter, mesh -> {
            if (mesh.triangleCount() == 0) {
                return;
            }
            int slot = 1;
            if (project != null) {
                slot = knownSlot(project, project.slotOf(item.objectId(), mesh.part()));
            }
            Transform transform = mesh.transform();
            for (PaintedMeshSplitter.Region region
                    : PaintedMeshSplitter.regionsOf(mesh, filamentCount, reading.counter())) {
                float[] positions = region.positions();
                for (int i = 0; i + 2 < positions.length; i += 3) {
                    double x = transform.x(positions[i], positions[i + 1], positions[i + 2]);
                    double y = transform.y(positions[i], positions[i + 1], positions[i + 2]);
                    double z = transform.z(positions[i], positions[i + 1], positions[i + 2]);
                    positions[i] = (float) x;
                    positions[i + 1] = (float) y;
                    positions[i + 2] = (float) z;
                    bounds.add(placement.x(x, y, z), placement.y(x, y, z), placement.z(x, y, z));
                }
                parts.add(new ScenePart(mesh.part(), slot, region.painted(), region.filament(), positions,
                        region.indices()));
            }
        });
        if (parts.isEmpty()) {
            return Optional.empty();
        }
        String name = null;
        if (project != null) {
            name = project.nameOf(item.objectId());
        }
        return Optional.of(new ReadObject(index, item.objectId(), name, plate, placement, bounds, parts));
    }

    /** The objects centred on the bed (or on 0, 0 without one) as a group, standing on it. */
    private static List<SceneObject> centre(List<ReadObject> objects, PreviewBed bed) {
        if (objects.isEmpty()) {
            return List.of();
        }
        Bounds all = new Bounds();
        for (ReadObject object : objects) {
            all.add(object.bounds());
        }
        double centreX = 0;
        double centreY = 0;
        if (bed != null) {
            centreX = bed.x() / 2.0;
            centreY = bed.y() / 2.0;
        }
        Transform move = Transform.translation(centreX - (all.minX() + all.maxX()) / 2,
                centreY - (all.minY() + all.maxY()) / 2, -all.minZ());
        return moved(objects, move);
    }

    private static List<SceneObject> moved(List<ReadObject> objects, Transform move) {
        return objects.stream()
                .map(object -> new SceneObject(object.buildItem(), object.objectId(), object.name(), object.plate(),
                        object.placement().then(move).values(), object.parts()))
                .toList();
    }

    /** The project's filaments as slots; one unknown slot for a file without them. */
    private static List<SceneSlot> slots(BambuProject project) {
        if (project == null || project.filaments().isEmpty()) {
            return List.of(SceneSlot.UNKNOWN);
        }
        return project.filaments().stream()
                .map(filament -> new SceneSlot(filament.type(), filament.color()))
                .toList();
    }

    /** A slot the project has no filament for counts as slot 1, so every part has a slot of the scene. */
    private static int knownSlot(BambuProject project, int slot) {
        if (slot < 1 || slot > Math.max(1, project.filaments().size())) {
            return 1;
        }
        return slot;
    }

    /** By identity: two build items may look the same. */
    private static int indexOf(List<BuildItem> items, BuildItem item) {
        for (int index = 0; index < items.size(); index++) {
            if (items.get(index) == item) {
                return index;
            }
        }
        throw new IllegalStateException("Build item not in the build");
    }

    private record Reading(ThreeMfGeometry geometry, List<BuildItem> items, TriangleCounter counter) {
    }

    /** An object as read, before it is moved onto the bed; {@code bounds} as the file places it. */
    private record ReadObject(int buildItem, int objectId, String name, int plate, Transform placement,
                              Bounds bounds, List<ScenePart> parts) {
    }
}
