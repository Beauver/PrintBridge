package com.beauver.printbridge.modelfile.geometry;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;

import java.util.Optional;

/**
 * Affine transform as 3MF writes it: 12 numbers {@code m00 m01 m02 m10 m11 m12 m20 m21 m22 m30
 * m31 m32}, applied to row vectors ({@code p' = p × M}), so the last three are the translation.
 */
public final class Transform {

    static final Transform IDENTITY = new Transform(new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0});

    private final double[] m;

    private Transform(double[] m) {
        this.m = m;
    }

    /** Leaves every point where it is. */
    public static Transform identity() {
        return IDENTITY;
    }

    /** Moves every point by x, y, z. */
    public static Transform translation(double x, double y, double z) {
        return new Transform(new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1, x, y, z});
    }

    /**
     * The transform of 12 numbers in 3MF order (see the class comment), e.g. from the web slicer's
     * editor (#109); empty when there aren't 12 or one isn't a finite number.
     */
    public static Optional<Transform> of(double[] values) {
        if (values == null || values.length != 12) {
            return Optional.empty();
        }
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return Optional.empty();
            }
        }
        return Optional.of(new Transform(values.clone()));
    }

    /** The 12 numbers in 3MF order (see the class comment); a copy. */
    public double[] values() {
        return m.clone();
    }

    /** Parses the attribute value; a missing attribute means identity. */
    public static Transform parse(String value) throws ModelAnalysisException {
        if (value == null || value.isBlank()) {
            return IDENTITY;
        }
        String[] parts = value.trim().split("\\s+");
        if (parts.length != 12) {
            throw new ModelAnalysisException("Invalid transform: " + abbreviate(value));
        }
        double[] m = new double[12];
        try {
            for (int i = 0; i < 12; i++) {
                m[i] = Double.parseDouble(parts[i]);
                if (!Double.isFinite(m[i])) {
                    throw new ModelAnalysisException("Invalid transform: " + abbreviate(value));
                }
            }
        } catch (NumberFormatException e) {
            throw new ModelAnalysisException("Invalid transform: " + abbreviate(value), e);
        }
        return new Transform(m);
    }

    public double x(double x, double y, double z) {
        return x * m[0] + y * m[3] + z * m[6] + m[9];
    }

    public double y(double x, double y, double z) {
        return x * m[1] + y * m[4] + z * m[7] + m[10];
    }

    public double z(double x, double y, double z) {
        return x * m[2] + y * m[5] + z * m[8] + m[11];
    }

    /** This transform followed by {@code next}. */
    public Transform then(Transform next) {
        double[] a = m;
        double[] b = next.m;
        double[] c = new double[12];
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 3; column++) {
                double sum = 0;
                for (int k = 0; k < 3; k++) {
                    sum += a[row * 3 + k] * b[k * 3 + column];
                }
                if (row == 3) {
                    sum += b[9 + column];
                }
                c[row * 3 + column] = sum;
            }
        }
        return new Transform(c);
    }

    /** As a 3MF {@code transform} attribute. */
    public String toAttribute() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < m.length; i++) {
            if (i > 0) {
                text.append(' ');
            }
            text.append(m[i]);
        }
        return text.toString();
    }

    /** How the transform scales volumes (negative when it mirrors). */
    public double determinant() {
        // The 3×3 part without the translation: where the x, y and z axes end up.
        double xAxisX = m[0];
        double xAxisY = m[1];
        double xAxisZ = m[2];
        double yAxisX = m[3];
        double yAxisY = m[4];
        double yAxisZ = m[5];
        double zAxisX = m[6];
        double zAxisY = m[7];
        double zAxisZ = m[8];
        // The volume of the box the transformed axes span: 1 for a pure rotation, 8 for scale 2.
        return Vectors.tripleProduct(xAxisX, xAxisY, xAxisZ, yAxisX, yAxisY, yAxisZ, zAxisX, zAxisY, zAxisZ);
    }

    private static String abbreviate(String value) {
        if (value.length() <= 60) {
            return value;
        }
        return value.substring(0, 60) + "…";
    }
}
