package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.ReadBudget;
import com.beauver.printbridge.modelfile.mesh.MeshPlacement;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewMesh;
import com.beauver.printbridge.modelfile.mesh.PreviewPart;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.threemf.ThreeMfGeometry.BuildItem;
import com.beauver.printbridge.modelfile.threemf.ThreeMfGeometry.ComponentFilter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The preview mesh and plate images of a 3MF, read with the same parsing and limits as the model
 * info (see {@code PreviewMeshReader} for how plates are placed on the bed).
 */
public final class ThreeMfMeshReader {

    /** Plate images are a few dozen kB; anything far bigger isn't one. */
    static final long MAX_THUMBNAIL_BYTES = 5L * 1024 * 1024;
    /** Bambu Studio leaves a fifth of the bed between plates. */
    static final double PLATE_STRIDE = 1.2;
    /**
     * Placed vertices allowed per allowed triangle. A mesh can't use more than three vertices per
     * triangle, so a model within the triangle limit stays within this one; vertices no triangle
     * uses would only cost memory.
     */
    static final long PLACED_VERTICES_PER_TRIANGLE = 3;

    private ThreeMfMeshReader() {
    }

    /** The image saved of a plate ({@code Metadata/plate_N.png}); empty when there is none. */
    public static Optional<byte[]> thumbnail(Path file, int plate) throws IOException {
        try (ThreeMfPackage pkg = ThreeMfPackage.open(file, new ReadBudget(MAX_THUMBNAIL_BYTES, 0))) {
            Optional<InputStream> image = pkg.openIfPresent("Metadata/plate_" + plate + ".png");
            if (image.isEmpty()) {
                return Optional.empty();
            }
            try (InputStream in = image.get()) {
                return Optional.of(in.readAllBytes());
            }
        }
    }

    /** The parts of a 3MF, plate by plate for a Bambu Studio / OrcaSlicer project. */
    public static PreviewMesh read(Path file, PreviewBed bed, long maxTriangles) throws IOException {
        ReadBudget budget = ReadBudget.placing(maxTriangles * PLACED_VERTICES_PER_TRIANGLE);
        try (ThreeMfPackage pkg = ThreeMfPackage.open(file, budget)) {
            ThreeMfGeometry geometry = ThreeMfGeometry.loadWithTriangles(pkg);
            TriangleCounter counter = new TriangleCounter(maxTriangles);
            if (!BambuProject.isPresent(pkg)) {
                return singlePlate(geometry, ComponentFilter.ALL, null, bed, counter);
            }
            BambuProject project = BambuProject.read(pkg);
            if (project.plates().isEmpty()) {
                return singlePlate(geometry, project::isPrintedPart, project, bed, counter);
            }
            return plates(geometry, project, bed, counter);
        }
    }

    /** Everything in the build as one plate, centred. */
    private static PreviewMesh singlePlate(ThreeMfGeometry geometry, ComponentFilter filter, BambuProject project,
                                           PreviewBed bed, TriangleCounter counter) throws IOException {
        List<PreviewPart> parts = new ArrayList<>();
        for (BuildItem item : geometry.buildItems()) {
            addParts(parts, 1, item, geometry, filter, project, counter);
        }
        if (parts.isEmpty()) {
            throw new ModelAnalysisException("The 3MF contains no geometry");
        }
        MeshPlacement.centre(parts, bed);
        return new PreviewMesh(bed, List.of(new PreviewPlate(1, null)), parts);
    }

    private static PreviewMesh plates(ThreeMfGeometry geometry, BambuProject project, PreviewBed bed,
                                      TriangleCounter counter) throws IOException {
        Optional<ProjectSettings> settings = project.settings();
        Map<Integer, List<BuildItem>> itemsByObject = new HashMap<>();
        for (BuildItem item : geometry.buildItems()) {
            itemsByObject.computeIfAbsent(item.objectId(), id -> new ArrayList<>()).add(item);
        }
        Integer projectBedWidth = settings.map(ProjectSettings::bedWidth).orElse(null);
        Integer projectBedDepth = settings.map(ProjectSettings::bedDepth).orElse(null);
        int columns = (int) Math.ceil(Math.sqrt(project.plates().size()));
        List<PreviewPlate> plates = new ArrayList<>();
        List<PreviewPart> parts = new ArrayList<>();
        for (BambuProject.Plate plate : project.plates()) {
            plates.add(new PreviewPlate(plate.index(), plate.name()));
            List<PreviewPart> plateParts = new ArrayList<>();
            for (BambuProject.Instance instance : plate.instances()) {
                Optional<BuildItem> item = ThreeMfAnalyzer.itemFor(itemsByObject, instance);
                if (item.isPresent()) {
                    addParts(plateParts, plate.index(), item.get(), geometry, project::isPrintedPart, project,
                            counter);
                }
            }
            if (projectBedWidth != null && projectBedDepth != null) {
                double[] offset = plateOffset(plate.index(), columns, projectBedWidth, projectBedDepth, bed);
                MeshPlacement.move(plateParts, offset[0], offset[1], 0);
            } else {
                MeshPlacement.centre(plateParts, bed);
            }
            parts.addAll(plateParts);
        }
        if (parts.isEmpty()) {
            throw new ModelAnalysisException("The project has no objects on its plates");
        }
        return new PreviewMesh(bed, plates, parts);
    }

    /**
     * How far to move plate {@code plateIndex} of a project so it sits on its own bed, centred on
     * {@code bed} (x, y in mm). The project keeps its plates side by side, {@link #PLATE_STRIDE}
     * beds apart, in {@code columns} columns with rows towards −y.
     */
    static double[] plateOffset(int plateIndex, int columns, int projectBedWidth, int projectBedDepth,
                                PreviewBed bed) {
        int position = plateIndex - 1;
        double originX = (position % columns) * projectBedWidth * PLATE_STRIDE;
        double originY = -(position / columns) * projectBedDepth * PLATE_STRIDE;
        double offsetX = -originX;
        double offsetY = -originY;
        if (bed != null) {
            offsetX += (bed.x() - projectBedWidth) / 2.0;
            offsetY += (bed.y() - projectBedDepth) / 2.0;
        }
        return new double[]{offsetX, offsetY};
    }

    /**
     * One part per placed mesh, with its vertices transformed into place; a painted mesh gives one
     * part per filament it is painted with (#121).
     */
    private static void addParts(List<PreviewPart> parts, int plate, BuildItem item, ThreeMfGeometry geometry,
                                 ComponentFilter filter, BambuProject project, TriangleCounter counter)
            throws IOException {
        int filaments = filamentCount(project);
        geometry.meshes(item, filter, mesh -> {
            if (mesh.triangleCount() == 0) {
                return;
            }
            for (PaintedMeshSplitter.Region region : PaintedMeshSplitter.regionsOf(mesh, filaments, counter)) {
                float[] positions = region.positions();
                for (int i = 0; i + 2 < positions.length; i += 3) {
                    double x = positions[i];
                    double y = positions[i + 1];
                    double z = positions[i + 2];
                    positions[i] = (float) mesh.transform().x(x, y, z);
                    positions[i + 1] = (float) mesh.transform().y(x, y, z);
                    positions[i + 2] = (float) mesh.transform().z(x, y, z);
                }
                parts.add(new PreviewPart(plate, colorOf(region, project, item.objectId(), mesh.part()), positions,
                        region.indices()));
            }
        });
    }

    /** The filaments painting can use: the project's; none for a file that isn't a project. */
    static int filamentCount(BambuProject project) {
        if (project == null) {
            return 0;
        }
        return project.filaments().size();
    }

    /** A painted region's filament colour, else the part's own; {@code null} when the file doesn't say. */
    private static String colorOf(PaintedMeshSplitter.Region region, BambuProject project, int objectId, int part) {
        if (project == null) {
            return null;
        }
        if (region.painted()) {
            return project.filaments().get(region.filament() - 1).color();
        }
        return project.colorOf(objectId, part);
    }
}
