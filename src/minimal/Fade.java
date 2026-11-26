package minimal;

import java.util.Map;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

/** Window, controls and application lifecycle. */
public class Fade extends Application {
    private static final int DEFAULT_WIDTH = 800;
    private static final int DEFAULT_HEIGHT = 600;
    private static final int DEFAULT_CELL_SIZE = 8;
    private static final long MAX_FRAME_BYTES = 128L * 1024 * 1024;
    /** Simulation ticks that must elapse before the screen is painted again. */
    private static final int TICKS_PER_PAINT = 1;

    private final FrameTimer frameTimer = new FrameTimer();
    private WorldRenderer renderer;
    private AnimationTimer animationTimer;
    private int ticksSincePaint;
    private Button startButton;
    private Button pauseButton;
    private Button iterationButton;
    private Button resetButton;
    private Label iterationLabel;
    private long iterations;
    private boolean running;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        Map<String, String> parameters = getParameters().getNamed();
        int width = positiveParameter(parameters, "width", DEFAULT_WIDTH);
        int height = positiveParameter(parameters, "height", DEFAULT_HEIGHT);
        int cellSize = positiveParameter(parameters, "cell-size", DEFAULT_CELL_SIZE);
        if ((long) width * height > MAX_FRAME_BYTES / 4) {
            System.err.println("Dimensions are too large; using the defaults.");
            width = DEFAULT_WIDTH;
            height = DEFAULT_HEIGHT;
        }

        Canvas canvas = new Canvas(width, height);
        renderer = new WorldRenderer(canvas.getGraphicsContext2D(), width, height, cellSize);
        canvas.setOnMousePressed(event -> paintCellUnderMouse(event));
        canvas.setOnMouseDragged(event -> paintCellUnderMouse(event));

        startButton = new Button("Start");
        pauseButton = new Button("Pause");
        iterationButton = new Button("Iteration");
        resetButton = new Button("Reset");
        iterationLabel = new Label();
        startButton.setOnAction(event -> startAnimation());
        pauseButton.setOnAction(event -> pauseAnimation());
        iterationButton.setOnAction(event -> advance(iterations));
        resetButton.setOnAction(event -> resetCells());

        HBox toolbar = new HBox(6, startButton, pauseButton, iterationButton, resetButton, iterationLabel);
        toolbar.setPadding(new Insets(4, 8, 4, 8));
        BorderPane root = new BorderPane();
        root.setCenter(canvas);
        root.setBottom(toolbar);

        animationTimer = new AnimationTimer() {
            /**
             * One pulse: advances the simulation by the ticks that fit in the elapsed
             * time and, every {@code TICKS_PER_PAINT} ticks, paints the screen.
             */
            @Override
            public void handle(long now) {
                try {
                    int ticks = frameTimer.ticksFor(now);
                    for (int i = 0; i < ticks; i++) {
                        renderer.step(iterations);
                        iterations++;
                    }
                    ticksSincePaint += ticks;
                    if (ticksSincePaint >= TICKS_PER_PAINT) {
                        ticksSincePaint = 0;      // at most one picture per pulse
                        renderer.paint();
                        iterationLabel.setText("Iteration: " + iterations);
                    }
                } catch (RuntimeException exception) {
                    pauseAnimation();
                    exception.printStackTrace();
                }
            }
        };
        updateControls();
        stage.setTitle("Minimal");
        stage.setScene(new Scene(root));
        stage.setResizable(false);
        stage.show();
    }

    private static int positiveParameter(Map<String, String> parameters, String name, int fallback) {
        String value = parameters.get(name);
        if (value == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException ignored) {
            // Non-integer values fall back to the same default as negative ones.
        }
        System.err.println("Invalid --" + name + " parameter; using " + fallback + ".");
        return fallback;
    }

    private void startAnimation() {
        frameTimer.reset();
        ticksSincePaint = 0;
        running = true;
        updateControls();
        animationTimer.start();
    }

    private void pauseAnimation() {
        animationTimer.stop();
        running = false;
        updateControls();
    }

    /** One manual iteration: a single tick followed by its picture. */
    private void advance(long tick) {
        renderer.step(tick);
        iterations++;
        renderer.paint();
        iterationLabel.setText("Iteration: " + iterations);
    }

    /** Marks with a random palette value the cell the pointer rests on, if it is inside. */
    private void paintCellUnderMouse(MouseEvent event) {
        renderer.drawRandomCell(event.getX(), event.getY());
    }

    /** Empties the grid back to the background colour and shows it right away. */
    private void resetCells() {
        renderer.clearCells();
        renderer.paint();
    }

    private void updateControls() {
        startButton.setDisable(running);
        pauseButton.setDisable(!running);
        iterationButton.setDisable(running);
        iterationLabel.setText("Iteration: " + iterations);
    }

    @Override
    public void stop() {
        if (animationTimer != null) {
            animationTimer.stop();
        }
    }

    /**
     * Turns the time between pulses into fixed-length ticks, so the simulation
     * speed does not depend on the screen refresh rate.
     */
    private static final class FrameTimer {
        /** Length of one simulation tick: sixty per second. */
        private static final long TICK_NANOS = 1_000_000_000L / 60;
        /**
         * Longest delay one pulse makes up: four ticks, that is, down to about
         * fifteen pulses per second.
         */
        private static final int MAX_TICKS_PER_PULSE = 4;

        /** Timestamp of the previous pulse, in nanoseconds; -1 before the first one. */
        private long last = -1;
        /** Time left over from the previous pulses, in nanoseconds. */
        private long pending;

        /** Forgets the count so that a pause does not become a burst of ticks. */
        void reset() {
            last = -1;
            pending = 0;
        }

        /**
         * Tells how many ticks the simulation must advance to keep its pace.
         *
         * @param now timestamp of the pulse, in nanoseconds
         * @return ticks to advance now: 0, 1 or more if the machine is falling behind
         */
        int ticksFor(long now) {
            if (last < 0) {
                last = now;
                return 0;                      // the first pulse only opens the count
            }
            long elapsed = Math.max(0,
                    Math.min(now - last, TICK_NANOS * MAX_TICKS_PER_PULSE));
            last = now;
            pending += elapsed;

            int ticks = 0;
            while (pending >= TICK_NANOS) {
                pending -= TICK_NANOS;
                ticks++;
            }
            return ticks;
        }
    }
}