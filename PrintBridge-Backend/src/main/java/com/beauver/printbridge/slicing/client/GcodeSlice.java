package com.beauver.printbridge.slicing.client;

/** A slice that kept its G-code (#112): the numbers as without G-code, plus the files. */
public record GcodeSlice(SliceResponse response, SlicedGcode gcode) {
}
