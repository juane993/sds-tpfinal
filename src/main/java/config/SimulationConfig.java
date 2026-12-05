package config;

public record SimulationConfig(
        int outerRingCells,
        double outerRadiusRatio,
        int maximumSpeed,
        int laneChangeThresholdCells,
        double spawnProbability,
        long seed,
        int minimumAnticipationSpeed) {

    /** Fixed length of every inbound approach and outbound exit lane, in cells. */
    public static final int APPROACH_EXIT_CELLS = 8;

    /** Default V_min_ant: while anticipating an exit, a car slows down to 1 cell/step but never stops. */
    public static final int DEFAULT_MINIMUM_ANTICIPATION_SPEED = 1;

    public SimulationConfig(
            int outerRingCells,
            double outerRadiusRatio,
            int maximumSpeed,
            int laneChangeThresholdCells,
            double spawnProbability,
            long seed) {
        this(outerRingCells, outerRadiusRatio, maximumSpeed, laneChangeThresholdCells,
                spawnProbability, seed, DEFAULT_MINIMUM_ANTICIPATION_SPEED);
    }

    public SimulationConfig {
        if (!Double.isFinite(outerRadiusRatio) || outerRadiusRatio <= 1) {
            throw new IllegalArgumentException("Outer radius ratio must be greater than 1.");
        }
        int innerCells = calculateInnerRingCells(outerRingCells, outerRadiusRatio);
        if (outerRingCells < 4 || innerCells < 4) {
            throw new IllegalArgumentException("Each ring lane must have at least 4 cells.");
        }
        if (maximumSpeed < 0 || maximumSpeed >= Math.min(innerCells, outerRingCells)) {
            throw new IllegalArgumentException(
                    "Maximum speed must be non-negative and smaller than each ring lane length.");
        }
        if (laneChangeThresholdCells < 1) {
            throw new IllegalArgumentException("Lane-change threshold must be at least 1.");
        }
        validateProbability(spawnProbability);
        if (minimumAnticipationSpeed < 1) {
            throw new IllegalArgumentException("Minimum anticipation speed must be at least 1.");
        }
    }

    /**
     * Cells of the inner ring lane. The cell size is the same in both lanes, so the inner lane has
     * {@code outerRingCells / outerRadiusRatio} cells (rounded to the nearest integer).
     */
    public int innerRingCells() {
        return calculateInnerRingCells(outerRingCells, outerRadiusRatio);
    }

    /** Fixed number of cells in each inbound approach and outbound exit lane. */
    public int laneCellsTotal() {
        return APPROACH_EXIT_CELLS;
    }

    private static int calculateInnerRingCells(int outerCells, double radiusRatio) {
        return (int) Math.round(outerCells / radiusRatio);
    }

    private static void validateProbability(double probability) {
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("Spawn probability" + " must be between 0 and 1.");
        }
    }
}
