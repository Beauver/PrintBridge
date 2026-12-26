package com.beauver.printbridge.modelfile.project;

import java.util.List;

/** One plate of a {@link ProjectLayout}; {@code name} may be empty. */
public record LayoutPlate(String name, List<LayoutObject> objects) {
}
