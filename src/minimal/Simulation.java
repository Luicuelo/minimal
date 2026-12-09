package minimal;

/** Replaceable example: a single cell moves horizontally, leaving a fading trail. */
final class Simulation {
    /** Ticks the cell waits between one step and the next. */
    private static final int TICKS_PER_MOVE = 5;

    private int column;
    private int row;
    private WorldRenderer renderer;

    void initialize(CellGrid cells,WorldRenderer renderer) {
        cells.fill(0);              // 0 is the palette index of the background
        column = 0;
        row = cells.rows() / 2;
        cells.set(column, row, 1);
        this.renderer = renderer;
    }

    /** The values written into the grid are palette indices, between 0 and 255. */
    void step(CellGrid cells, long iterations) {
        cells.fade();

        renderer.draw(iterations);
        if (iterations % TICKS_PER_MOVE != 0) {
            return;
        }
        column = (column + 1) % cells.columns();
        cells.set(column, row, 1);
    }
}