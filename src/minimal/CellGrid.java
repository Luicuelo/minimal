package minimal;

import java.util.Arrays;

/**
 * The world as two parallel matrices: the palette index of every cell and the
 * intensity that is left on it. Both are written together through {@link #set} and
 * {@link #fill}, so an index never exists without the full intensity that comes with
 * it; {@link #fade()} is the only thing that takes intensity away.
 */
final class CellGrid {
    /** Intensity given to a cell when it is written, and the divisor of its colour. */
    static final int MAX_INTENSITY = 100;

    private final int[][] indices;
    private final int[][] intensities;

    CellGrid(int rows, int columns) {
        if (rows <= 0 || columns <= 0) {
            throw new IllegalArgumentException("The grid needs at least one cell");
        }
        indices = new int[rows][columns];
        intensities = new int[rows][columns];
    }

    int rows() {
        return indices.length;
    }

    int columns() {
        return indices[0].length;
    }

    /** Palette index of one cell. */
    int index(int cellX, int cellY) {
        return indices[cellY][cellX];
    }

    /** Intensity left on one cell, between 0 and {@value #MAX_INTENSITY}. */
    int intensity(int cellX, int cellY) {
        return intensities[cellY][cellX];
    }

    /** Writes an index with its full intensity, ignoring positions outside the grid. */
    void set(int cellX, int cellY, int value) {
        if (cellY >= 0 && cellY < indices.length
                && cellX >= 0 && cellX < indices[cellY].length) {
            indices[cellY][cellX] = value;
            intensities[cellY][cellX] = MAX_INTENSITY;
        }
    }

    /** Refills the whole grid with one index, all of it at full intensity. */
    void fill(int value) {
        for (int row = 0; row < indices.length; row++) {
            Arrays.fill(indices[row], value);
            Arrays.fill(intensities[row], MAX_INTENSITY);
        }
    }

    /** Takes one point of intensity off every cell that still has some. */
    void fade() {
        for (int[] row : intensities) {
            for (int column = 0; column < row.length; column++) {
                if (row[column] > 0) {
                    row[column]--;
                }
            }
        }
    }
}
