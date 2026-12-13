package com.beauver.printbridge.modelfile.project;

import com.beauver.printbridge.modelfile.geometry.Transform;

/**
 * One object of a {@link LayoutPlate}.
 *
 * @param buildItem which build item of the file it is (as in the editor scene)
 * @param placement where it goes on its plate's bed
 */
public record LayoutObject(int buildItem, Transform placement) {
}
