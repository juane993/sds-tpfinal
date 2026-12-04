package config;

public record SimulationConfig(
        int laneCellsTotal,
        int ringCellsTotal,
        double outerRadiusRatio,
        int maximumSpeed,
        int laneChangeThresholdCells,
        double spawnProbability,
        long seed,
        int minimumAnticipationSpeed) {

    /** Default V_min_ant: while anticipating an exit, a car slows down to 1 cell/step but never stops. */
    public static final int DEFAULT_MINIMUM_ANTICIPATION_SPEED = 1;

    public SimulationConfig(
            int laneCellsTotal,
            int ringCellsTotal,
            double outerRadiusRatio,
            int maximumSpeed,
            int laneChangeThresholdCells,
            double spawnProbability,
            long seed) {
        this(laneCellsTotal, ringCellsTotal, outerRadiusRatio, maximumSpeed, laneChangeThresholdCells,
                spawnProbability, seed, DEFAULT_MINIMUM_ANTICIPATION_SPEED);
    }

    public SimulationConfig {
        if (laneCellsTotal < 2) {
            throw new IllegalArgumentException("Lane cell count must be at least 2.");
        }
        if (ringCellsTotal < 8) {
            throw new IllegalArgumentException("Total ring cells must be at least 8.");
        }
        if (!Double.isFinite(outerRadiusRatio) || outerRadiusRatio <= 1) {
            throw new IllegalArgumentException("Outer radius ratio must be greater than 1.");
        }
        int outerCells = calculateOuterRingCells(ringCellsTotal, outerRadiusRatio);
        int innerCells = ringCellsTotal - outerCells;
        if (outerCells < 4 || innerCells < 4) {
            throw new IllegalArgumentException("Each ring lane must have at least 4 cells.");
        }
        if (maximumSpeed < 0 || maximumSpeed >= Math.min(laneCellsTotal, Math.min(innerCells, outerCells))) {
            throw new IllegalArgumentException(
                    "Maximum speed must be non-negative and smaller than each lane length.");
        }
        if (laneChangeThresholdCells < 1) {
            throw new IllegalArgumentException("Lane-change threshold must be at least 1.");
        }
        validateProbability(spawnProbability);
        if (minimumAnticipationSpeed < 1) {
            throw new IllegalArgumentException("Minimum anticipation speed must be at least 1.");
        }
    }

    public int outerRingCells() {
        return calculateOuterRingCells(ringCellsTotal, outerRadiusRatio);
    }

    public int innerRingCells() {
        return ringCellsTotal - outerRingCells();
    }

    private static int calculateOuterRingCells(int totalCells, double radiusRatio) {
        double outerFraction = radiusRatio / (1 + radiusRatio);
        return (int) Math.round(totalCells * outerFraction);
    }

    private static void validateProbability(double probability) {
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("Spawn probability" + " must be between 0 and 1.");
        }
    }
}
