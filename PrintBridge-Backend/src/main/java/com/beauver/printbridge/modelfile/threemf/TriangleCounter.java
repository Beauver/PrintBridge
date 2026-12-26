package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;

/** Triangles placed so far; an object placed twice counts twice. */
final class TriangleCounter {

    private final long max;
    private long triangles;

    TriangleCounter(long max) {
        this.max = max;
    }

    void add(int count) throws ModelTooDetailedException {
        triangles += count;
        if (triangles > max) {
            throw new ModelTooDetailedException("The model has more than " + max + " triangles");
        }
    }
}
