package com.beauver.printbridge.modelfile.project;

import com.beauver.printbridge.modelfile.geometry.Transform;
import java.util.Map;

/**
 * One object of a {@link LayoutPlate}.
 *
 * @param buildItem which build item of the file it is (as in the editor scene)
 * @param placement where it goes on its plate's bed
 * @param partSlots the filament slot (1-based) per part id of the scene (#110); parts that aren't
 *                  listed keep the file's slot
 */
public record LayoutObject(int buildItem, Transform placement, Map<Integer, Integer> partSlots) {
}
