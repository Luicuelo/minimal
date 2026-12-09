package minimal;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.Random;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.image.WritablePixelFormat;
import javafx.scene.paint.Color;

/**
 * Draws on a grid of cells holding palette indices and the intensity left on them.
 * Every operation only modifies {@code cells}, and each write refreshes the intensity
 * of the cell, which {@link #step()} drains one point at a time; {@link #paint()}
 * scales the grid to the cell size and flushes it to the canvas in a single pass,
 * pulling every colour towards the background as its intensity drops, so the picture
 * fades out into the backdrop.
 */
final class WorldRenderer {
    private static final int BYTES_PER_PIXEL = 4;
    /** Palette index of the background. */
    private static final int BACKGROUND_VALUE = 0;
    /** Colour bound to the background index: what an empty grid shows. */
    private static final Color BACKGROUND_COLOR = Color.LIGHTGRAY;
    private static final WritablePixelFormat<ByteBuffer> PIXEL_FORMAT = PixelFormat.getByteBgraInstance();
    /** Sine of 45 degrees: the height the walk reaches when it meets the diagonal. */
    private static final double SIN_45 = Math.sqrt(2.0) / 2.0;
    /** Ticks between two drawings of the turning figure: one degree of turn per draw. */
    private static final int TICKS_PER_STEP = 10;

    private final GraphicsContext graphics;
    private final int width;
    private final int height;
    private final int cellSize;
    private final CellGrid cells;
    private final Simulation simulation = new Simulation();
    private final byte[][] palette = new byte[256][BYTES_PER_PIXEL];
    private final Random random = new Random();
    private final byte[] frameBuffer;
    private final WritableImage frameImage;
    private final PixelWriter pixelWriter;

    WorldRenderer(GraphicsContext graphics, int width, int height, int cellSize) {
        this.graphics = Objects.requireNonNull(graphics, "graphics");
        if (width <= 0 || height <= 0 || cellSize <= 0
                || (long) width * height > Integer.MAX_VALUE / BYTES_PER_PIXEL) {
            throw new IllegalArgumentException("Invalid dimensions or cell size");
        }
        this.width = width;
        this.height = height;
        this.cellSize = cellSize;

        // Rounding up includes the partial cells at the edges.
        int columns = 1 + (width - 1) / cellSize;
        int rows = 1 + (height - 1) / cellSize;
        cells = new CellGrid(rows, columns);
        frameBuffer = new byte[width * height * BYTES_PER_PIXEL];
        frameImage = new WritableImage(width, height);
        pixelWriter = frameImage.getPixelWriter();

        initialize();
    }

    private void initialize() {
        fillPalette();
        simulation.initialize(cells,this);
        renderFrame();
    }

    /**
     * Binds the background colour to index 0, keeps the demo colour on index 1 and
     * gives every other index its own colour so that a random pick always shows.
     */
    private void fillPalette() {
        setPaletteColor(BACKGROUND_VALUE, BACKGROUND_COLOR);
        setPaletteColor(1, Color.DODGERBLUE);
        for (int index = 2; index < palette.length; index++) {
            setPaletteColor(index, Color.hsb(360.0 * index / palette.length, 0.75, 0.95));
        }
    }

    /**
     * One simulation iteration, without touching the screen. The cells the model writes
     * come back to full intensity and every other one loses a point, which is what pulls
     * the picture towards the background.
     *
     * @param iterations ticks taken so far, passed to the model to time its behaviour
     */
    void step(long iterations) {
        simulation.step(cells, iterations);
    }

    /** One picture of the current state of the cells. */
    void paint() {
        renderFrame();
    }

    /** Paints one cell with the given palette index. */
    void drawPoint(int cellX, int cellY, int value) {
        requirePaletteValue(value);
        cells.set(cellX, cellY, value);
    }

    /**
     * Writes a random palette index into the cell under a position given in canvas
     * pixels, at full intensity; the background index is left out so something always
     * shows, and the positions outside the grid are discarded.
     *
     * @param pixelX horizontal position on the canvas, in pixels
     * @param pixelY vertical position on the canvas, in pixels
     */
    void drawRandomCell(double pixelX, double pixelY) {
        int cellX = (int) Math.floor(pixelX / cellSize);
        int cellY = (int) Math.floor(pixelY / cellSize);
        cells.set(cellX, cellY, 1 + random.nextInt(palette.length - 1));
    }

    /**
     * Traces a line between two cells with Bresenham's algorithm; the parts that
     * fall outside the grid are discarded.
     */
    void drawLine(int x0, int y0, int x1, int y1, int value) {
        requirePaletteValue(value);
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int stepX = (x0 < x1) ? 1 : -1;
        int stepY = (y0 < y1) ? 1 : -1;
        int error = dx - dy;

        int x = x0;
        int y = y0;
        while (true) {
            cells.set(x, y, value);
            if (x == x1 && y == y1) {
                return;
            }
            int twiceError = 2 * error;
            if (twiceError > -dy) {
                error -= dy;
                x += stepX;
            }
            if (twiceError < dx) {
                error += dx;
                y += stepY;
            }
        }
    }

    /**
     * Draws the outline of a rectangle.
     *
     * @param rectWidth  width in cells, greater than zero
     * @param rectHeight height in cells, greater than zero
     */
    void drawRect(int cellX, int cellY, int rectWidth, int rectHeight, int value) {
        requirePositiveExtent(rectWidth, "Width");
        requirePositiveExtent(rectHeight, "Height");
        int right = cellX + rectWidth - 1;
        int bottom = cellY + rectHeight - 1;
        drawLine(cellX, cellY, right, cellY, value);
        drawLine(cellX, cellY, cellX, bottom, value);
        drawLine(cellX, bottom, right, bottom, value);
        drawLine(right, cellY, right, bottom, value);
    }

    /** Fills a whole rectangle. */
    void fillRect(int cellX, int cellY, int rectWidth, int rectHeight, int value) {
        requirePaletteValue(value);
        requirePositiveExtent(rectWidth, "Width");
        requirePositiveExtent(rectHeight, "Height");
        int right = cellX + rectWidth - 1;
        int firstRow = Math.max(0, cellY);
        long lastRow = Math.min(cells.rows(), (long) cellY + rectHeight);
        for (int row = firstRow; row < lastRow; row++) {
            fillSpan(cellX, right, row, value);
        }
    }

    void draw(long iterations){
        //drawCircle(cells.columns()/2, cells.rows()/2,cells.rows()/2,1);

        if (iterations % TICKS_PER_STEP != 0) return;

        int x=cells.columns() / 2;
        int y=cells.rows() / 2;
        int r=y;
        int sides=7;
        double initialAngle=iterations / (double) TICKS_PER_STEP;
        // The first vertex has to turn with the rest: pinning it to the axis leaves a segment
        // that is not a side of the figure and cuts across it.
        int[] first=pointAtAngle(r,initialAngle);
        int lastX=x + first[0];
        int lastY=y + first[1];
        for (int side = 1; side <= sides; side++) {
            double angle = (360.0 * side / sides)+initialAngle;
            int[] point=   pointAtAngle(r,angle);
            int nextX=x + point[0];
            int nextY=y + point[1];

            drawLine(lastX, lastY, nextX, nextY, 1);

            lastX=nextX;
            lastY=nextY;
        }

    }
    /** Draws the outline of a circle with the midpoint algorithm. */
    void drawCircle(int centerX, int centerY, int radius, int value) {
        requirePaletteValue(value);
        requireRadius(radius);
        int x = radius;
        int y = 0;
        int error = 1 - radius;
        while (x >= y) {
            cells.set(centerX + x, centerY + y, value);
            cells.set(centerX + y, centerY + x, value);
            cells.set(centerX - y, centerY + x, value);
            cells.set(centerX - x, centerY + y, value);
            cells.set(centerX - x, centerY - y, value);
            cells.set(centerX - y, centerY - x, value);
            cells.set(centerX + y, centerY - x, value);
            cells.set(centerX + x, centerY - y, value);

            y++;
            if (error < 0) {
                error += 2 * y + 1;
            } else {
                x--;
                error += 2 * (y - x) + 1;
            }
        }
    }

    /** Fills a circle with horizontal spans. */
    void fillCircle(int centerX, int centerY, int radius, int value) {
        requirePaletteValue(value);
        requireRadius(radius);
        int x = radius;
        int y = 0;
        int error = 1 - radius;
        while (x >= y) {
            fillSpan(centerX - x, centerX + x, centerY + y, value);
            fillSpan(centerX - x, centerX + x, centerY - y, value);
            fillSpan(centerX - y, centerX + y, centerY + x, value);
            fillSpan(centerX - y, centerX + y, centerY - x, value);

            y++;
            if (error < 0) {
                error += 2 * y + 1;
            } else {
                x--;
                error += 2 * (y - x) + 1;
            }
        }
    }

    /**
     * Point of the circle at the given angle, with the same walk as {@link #drawCircle}: the
     * angle picks the octant, which is the step's point the angle asks for out of the eight
     * the walk writes, and instead of running to the diagonal the walk stops at the step the
     * angle covers, so 48 degrees stops on the step of the 45 to 90 octant that covers the 3
     * degrees left. The step is estimated without trigonometry; the point returned is one the
     * walk really visits, not a spot worked out by hand.
     *
     * @param radius  radius in cells, zero or more
     * @param degrees angle, growing from +X towards the top of the screen and repeating
     *                every turn
     * @return the offset from the centre, {@code {x, y}}; rows grow downwards, so a point
     *         above the centre has a negative {@code y}
     */
    int[] pointAtAngle(int radius, double degrees) {
        requireRadius(radius);
        double turn = degrees % 360.0;
        if (turn < 0) {
            turn += 360.0;
        }
        int octant = (int) (turn / 45.0);
        // Each octant measures the angle from the axis it starts at, the diagonal in the odd
        // ones, so those run the same arc from the far end; hence the subtraction.
        double insideOctant = octant % 2 == 0
                ? turn - octant * 45.0
                : (octant + 1) * 45.0 - turn;

        // Spreading the angle evenly over the steps falls short, because the walk climbs one
        // row per step and its height follows the sine, not the angle: half the octant lands
        // on 20.7 degrees instead of 22.5. The straight line from the axis to the diagonal
        // lands within half a degree, and its height read off that line is the sine to run;
        // the quotient of the line's two coordinates is its tangent, hence the Pythagorean
        // step back to the sine.
        double share = insideOctant / 45.0;
        double lineY = share * SIN_45;     // t·sin 45°
        double lineX = 1.0 - share * (1.0 - SIN_45); // 1 − t·(1 − cos 45°)
        double tangent = lineY / lineX;
        int steps = (int) Math.round(radius * tangent / Math.sqrt(1.0 + tangent * tangent));

        // The step is a guess at how far the angle is; the walk now hands back the point it
        // really visits there.
        int x = radius;
        int y = 0;
        int error = 1 - radius;
        for (int step = 0; step < steps; step++) {
            y++;
            if (error < 0) {
                error += 2 * y + 1;
            } else {
                x--;
                error += 2 * (y - x) + 1;
            }
        }

        // The eight points of the step, in the order drawCircle writes them, with the row
        // negated: the grid grows downwards and 90 degrees must point at the top.
        int[] offsetsX = {x, y, -y, -x, -x, -y, y, x};
        int[] offsetsY = {-y, -x, -x, -y, y, x, x, y};
        return new int[] {offsetsX[octant], offsetsY[octant]};
    }

    /** Resets every cell to the background index, at full intensity. */
    void clearCells() {
        cells.fill(BACKGROUND_VALUE);
    }

    /** Fills one row between two columns, clipping the ends. */
    private void fillSpan(int startX, int endX, int cellY, int value) {
        int left = Math.max(0, startX);
        int right = Math.min(cells.columns() - 1, endX);
        for (int column = left; column <= right; column++) {
            cells.set(column, cellY, value);
        }
    }

    private void requirePaletteValue(int value) {
        if (value < 0 || value >= palette.length) {
            throw new IllegalArgumentException(
                    "Palette index must be between 0 and " + (palette.length - 1));
        }
    }

    private static void requirePositiveExtent(int extent, String name) {
        if (extent <= 0) {
            throw new IllegalArgumentException(name + " must be greater than zero");
        }
    }

    private static void requireRadius(int radius) {
        if (radius < 0) {
            throw new IllegalArgumentException("Radius cannot be negative");
        }
    }

    private void setPaletteColor(int index, Color color) {
        palette[index][0] = (byte) Math.round(color.getBlue() * 255);
        palette[index][1] = (byte) Math.round(color.getGreen() * 255);
        palette[index][2] = (byte) Math.round(color.getRed() * 255);
        palette[index][3] = (byte) Math.round(color.getOpacity() * 255);
    }

    private void renderFrame() {
        for (int y = 0; y < cells.rows(); y++) {
            for (int x = 0; x < cells.columns(); x++) {
                writeCell(x, y, palette[cells.index(x, y)], cells.intensity(x, y));
            }
        }
        pixelWriter.setPixels(0, 0, width, height, PIXEL_FORMAT, frameBuffer, 0, width * BYTES_PER_PIXEL);
        present();
    }

    /** Shows the image on the canvas exactly as it is now. */
    private void present() {
        graphics.clearRect(0, 0, width, height);
        graphics.drawImage(frameImage, 0, 0);
    }

    /**
     * Expands one cell into the buffer and clips the block at the edges. The three
     * colour channels start at the background colour and move the part of them that is
     * still lit towards the palette colour, so a cell fades back into the backdrop
     * instead of going dark. The alpha stays as it is and the picture remains opaque.
     */
    private void writeCell(int cellX, int cellY, byte[] color, int intensity) {
        byte[] background = palette[BACKGROUND_VALUE];
        int blue = fadeTowards(background[0], color[0], intensity);
        int green = fadeTowards(background[1], color[1], intensity);
        int red = fadeTowards(background[2], color[2], intensity);
        int startX = cellX * cellSize;
        int startY = cellY * cellSize;
        int cellWidth = Math.min(cellSize, width - startX);
        int cellHeight = Math.min(cellSize, height - startY);
        for (int y = 0; y < cellHeight; y++) {
            int position = ((startY + y) * width + startX) * BYTES_PER_PIXEL;
            for (int x = 0; x < cellWidth; x++) {
                frameBuffer[position++] = (byte) blue;
                frameBuffer[position++] = (byte) green;
                frameBuffer[position++] = (byte) red;
                frameBuffer[position++] = color[3];
            }
        }
    }

    /**
     * One channel of a cell: the background value plus the share of the distance to the
     * palette value that the intensity still covers, that is,
     * {@code background + (color - background) * intensity / MAX_INTENSITY}.
     *
     * @param background channel of the background colour, signed as the palette holds it
     * @param color      channel of the palette colour of the cell, also signed
     * @param intensity  intensity left on the cell, between 0 and {@link CellGrid#MAX_INTENSITY}
     * @return the channel to paint, between 0 and 255
     */
    private static int fadeTowards(byte background, byte color, int intensity) {
        int backgroundValue = background & 0xFF;
        int distance = (color & 0xFF) - backgroundValue;
        return backgroundValue + distance * intensity / CellGrid.MAX_INTENSITY;
    }
}