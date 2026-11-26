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
        simulation.initialize(cells);
        renderFrame();
    }

    /**
     * Binds the background colour to index 0, keeps the demo colour on index 1 and
     * gives every other index its own colour so that a random pick always shows.
     */
    private void fillPalette() {
        setColor(BACKGROUND_VALUE, BACKGROUND_COLOR);
        setColor(1, Color.DODGERBLUE);
        for (int index = 2; index < palette.length; index++) {
            setColor(index, Color.hsb(360.0 * index / palette.length, 0.75, 0.95));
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

    private void setColor(int index, Color color) {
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