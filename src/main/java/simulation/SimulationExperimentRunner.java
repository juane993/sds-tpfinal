package simulation;

import config.SimulationConfig;
import output.CsvResultsWriter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;

public final class SimulationExperimentRunner {
    public long run(
            SimulationConfig baseConfig,
            double spawnProbabilityMinimum,
            double spawnProbabilityMaximum,
            double spawnProbabilityStep,
            int maximumSpeedMinimum,
            int maximumSpeedMaximum,
            int maximumSpeedStep,
            int laneChangeThresholdMinimum,
            int laneChangeThresholdMaximum,
            int laneChangeThresholdStep,
            int steps,
            long seed,
            Path outputPath) throws IOException {
        if (baseConfig == null) {
            throw new IllegalArgumentException("Base simulation config is required.");
        }
        if (outputPath == null) {
            throw new IllegalArgumentException("Experiment output path is required.");
        }
        validateRanges(
                spawnProbabilityMinimum,
                spawnProbabilityMaximum,
                spawnProbabilityStep,
                maximumSpeedMinimum,
                maximumSpeedMaximum,
                maximumSpeedStep,
                laneChangeThresholdMinimum,
                laneChangeThresholdMaximum,
                laneChangeThresholdStep,
                steps);
        if (maximumSpeedMaximum >= Math.min(baseConfig.innerRingCells(), baseConfig.outerRingCells())) {
            throw new IllegalArgumentException("Maximum speed range must be smaller than each ring lane.");
        }

        BigDecimal probabilityMinimum = BigDecimal.valueOf(spawnProbabilityMinimum);
        BigDecimal probabilityMaximum = BigDecimal.valueOf(spawnProbabilityMaximum);
        BigDecimal probabilityStep = BigDecimal.valueOf(spawnProbabilityStep);
        long runCount = 0;
        int approachCells = Math.max(baseConfig.laneCellsTotal(), maximumSpeedMaximum + 1);

        try (CsvResultsWriter writer = new CsvResultsWriter(outputPath, true)) {
            for (BigDecimal probability = probabilityMinimum;
                    probability.compareTo(probabilityMaximum) <= 0;
                    probability = probability.add(probabilityStep)) {
                for (int maximumSpeed = maximumSpeedMinimum; ; maximumSpeed += maximumSpeedStep) {
                    for (int threshold = laneChangeThresholdMinimum; ; threshold += laneChangeThresholdStep) {
                        SimulationConfig config = new SimulationConfig(
                                approachCells,
                                baseConfig.ringCellsTotal(),
                                baseConfig.outerRadiusRatio(),
                                maximumSpeed,
                                threshold,
                                probability.doubleValue(),
                                seed);
                        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
                        writer.writeExperimentSnapshot(simulation, ++runCount, config);
                        for (int step = 0; step < steps; step++) {
                            simulation.step();
                            writer.writeExperimentSnapshot(simulation, runCount, config);
                            if (simulation.isFrozen()) {
                                break; // nothing can change anymore; the summary row records the stop step
                            }
                        }
                        writer.writeExperimentSummary(simulation, runCount, config);
                        if (threshold >= laneChangeThresholdMaximum) {
                            break;
                        }
                    }
                    if (maximumSpeed >= maximumSpeedMaximum) {
                        break;
                    }
                }
            }
        }
        return runCount;
    }

    private static void validateRanges(
            double probabilityMinimum,
            double probabilityMaximum,
            double probabilityStep,
            int maximumSpeedMinimum,
            int maximumSpeedMaximum,
            int maximumSpeedStep,
            int thresholdMinimum,
            int thresholdMaximum,
            int thresholdStep,
            int steps) {
        if (!Double.isFinite(probabilityMinimum)
                || !Double.isFinite(probabilityMaximum)
                || !Double.isFinite(probabilityStep)
                || probabilityMinimum < 0
                || probabilityMaximum > 1
                || probabilityMinimum > probabilityMaximum
                || probabilityStep <= 0) {
            throw new IllegalArgumentException(
                    "Spawn probabilities must be in [0, 1], ordered, with a positive step.");
        }
        BigDecimal probabilitySpan =
                BigDecimal.valueOf(probabilityMaximum).subtract(BigDecimal.valueOf(probabilityMinimum));
        if (probabilitySpan.remainder(BigDecimal.valueOf(probabilityStep)).compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalArgumentException(
                    "Spawn probability range must be evenly divisible by its step.");
        }
        if (maximumSpeedMinimum < 0
                || maximumSpeedMinimum > maximumSpeedMaximum
                || maximumSpeedMaximum == Integer.MAX_VALUE
                || maximumSpeedStep < 1) {
            throw new IllegalArgumentException(
                    "Maximum speed range must be ordered, non-negative, and have a positive step.");
        }
        if (((long) maximumSpeedMaximum - maximumSpeedMinimum) % maximumSpeedStep != 0) {
            throw new IllegalArgumentException("Maximum speed range must be evenly divisible by its step.");
        }
        if (thresholdMinimum < 1 || thresholdMinimum > thresholdMaximum || thresholdStep < 1) {
            throw new IllegalArgumentException(
                    "Lane-change threshold range must be ordered, at least 1, and have a positive step.");
        }
        if (((long) thresholdMaximum - thresholdMinimum) % thresholdStep != 0) {
            throw new IllegalArgumentException(
                    "Lane-change threshold range must be evenly divisible by its step.");
        }
        if (steps < 0) {
            throw new IllegalArgumentException("Number of steps must be non-negative.");
        }
    }
}
