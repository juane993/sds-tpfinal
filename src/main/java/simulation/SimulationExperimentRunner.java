package simulation;

import config.ExperimentConfig;
import config.SimulationConfig;
import output.CsvResultsWriter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.SecureRandom;

public final class SimulationExperimentRunner {
    private static final SecureRandom RANDOM_SEEDS = new SecureRandom();

    public long run(ExperimentConfig experimentConfig) throws IOException {
        if (experimentConfig == null) {
            throw new IllegalArgumentException("Experiment config is required.");
        }
        return run(
                experimentConfig.baseConfig(),
                experimentConfig.spawnProbabilityRangeOrFixed(),
                experimentConfig.maximumSpeedRangeOrFixed(),
                experimentConfig.laneChangeThresholdRangeOrFixed(),
                experimentConfig.minimumAnticipationSpeedRangeOrFixed(),
                experimentConfig.steps(),
                experimentConfig.seed(),
                experimentConfig.randomSeed(),
                experimentConfig.repetitions(),
                experimentConfig.outputCsv());
    }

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
        return run(
                baseConfig,
                new ExperimentConfig.DoubleRange(spawnProbabilityMinimum, spawnProbabilityMaximum, spawnProbabilityStep),
                new ExperimentConfig.IntRange(maximumSpeedMinimum, maximumSpeedMaximum, maximumSpeedStep),
                new ExperimentConfig.IntRange(laneChangeThresholdMinimum, laneChangeThresholdMaximum, laneChangeThresholdStep),
                new ExperimentConfig.IntRange(
                        baseConfig.minimumAnticipationSpeed(),
                        baseConfig.minimumAnticipationSpeed(),
                        1),
                steps,
                seed,
                outputPath);
    }

    public long run(
            SimulationConfig baseConfig,
            ExperimentConfig.DoubleRange spawnProbabilityRange,
            ExperimentConfig.IntRange maximumSpeedRange,
            ExperimentConfig.IntRange laneChangeThresholdRange,
            ExperimentConfig.IntRange minimumAnticipationSpeedRange,
            int steps,
            Path outputPath) throws IOException {
        if (baseConfig == null) {
            throw new IllegalArgumentException("Base simulation config is required.");
        }
        return run(baseConfig, spawnProbabilityRange, maximumSpeedRange, laneChangeThresholdRange,
                minimumAnticipationSpeedRange, steps, baseConfig.seed(), outputPath);
    }

    public long run(
            SimulationConfig baseConfig,
            ExperimentConfig.DoubleRange spawnProbabilityRange,
            ExperimentConfig.IntRange maximumSpeedRange,
            ExperimentConfig.IntRange laneChangeThresholdRange,
            ExperimentConfig.IntRange minimumAnticipationSpeedRange,
            int steps,
            long seed,
            Path outputPath) throws IOException {
        return run(
                baseConfig,
                spawnProbabilityRange,
                maximumSpeedRange,
                laneChangeThresholdRange,
                minimumAnticipationSpeedRange,
                steps,
                seed,
                1,
                outputPath);
    }

    public long run(
            SimulationConfig baseConfig,
            ExperimentConfig.DoubleRange spawnProbabilityRange,
            ExperimentConfig.IntRange maximumSpeedRange,
            ExperimentConfig.IntRange laneChangeThresholdRange,
            ExperimentConfig.IntRange minimumAnticipationSpeedRange,
            int steps,
            long seed,
            int repetitions,
            Path outputPath) throws IOException {
        return run(
                baseConfig,
                spawnProbabilityRange,
                maximumSpeedRange,
                laneChangeThresholdRange,
                minimumAnticipationSpeedRange,
                steps,
                seed,
                false,
                repetitions,
                outputPath);
    }

    public long run(
            SimulationConfig baseConfig,
            ExperimentConfig.DoubleRange spawnProbabilityRange,
            ExperimentConfig.IntRange maximumSpeedRange,
            ExperimentConfig.IntRange laneChangeThresholdRange,
            ExperimentConfig.IntRange minimumAnticipationSpeedRange,
            int steps,
            long seed,
            boolean randomSeed,
            int repetitions,
            Path outputPath) throws IOException {
        if (baseConfig == null) {
            throw new IllegalArgumentException("Base simulation config is required.");
        }
        if (outputPath == null) {
            throw new IllegalArgumentException("Experiment output path is required.");
        }
        if (spawnProbabilityRange == null || maximumSpeedRange == null
                || laneChangeThresholdRange == null || minimumAnticipationSpeedRange == null) {
            throw new IllegalArgumentException("Sweep ranges are required.");
        }
        if (spawnProbabilityRange.min() < 0 || spawnProbabilityRange.max() > 1) {
            throw new IllegalArgumentException("Spawn probabilities must be in [0, 1].");
        }
        if (steps < 0) {
            throw new IllegalArgumentException("Number of steps must be non-negative.");
        }
        if (repetitions < 1) {
            throw new IllegalArgumentException("Number of repetitions must be at least 1.");
        }
        if (maximumSpeedRange.max() >= Math.min(baseConfig.innerRingCells(), baseConfig.outerRingCells())) {
            throw new IllegalArgumentException("Maximum speed range must be smaller than each ring lane.");
        }
        if (laneChangeThresholdRange.min() < 1) {
            throw new IllegalArgumentException("Lane-change threshold range must be at least 1.");
        }
        if (minimumAnticipationSpeedRange.min() < 1) {
            throw new IllegalArgumentException("Minimum anticipation speed range must be at least 1.");
        }

        BigDecimal probabilityMinimum = BigDecimal.valueOf(spawnProbabilityRange.min());
        BigDecimal probabilityMaximum = BigDecimal.valueOf(spawnProbabilityRange.max());
        BigDecimal probabilityStep = BigDecimal.valueOf(spawnProbabilityRange.step());
        long runCount = 0;
        long configurationId = 0;

        try (CsvResultsWriter writer = new CsvResultsWriter(outputPath, true)) {
            for (BigDecimal probability = probabilityMinimum;
                    probability.compareTo(probabilityMaximum) <= 0;
                    probability = probability.add(probabilityStep)) {
                for (int maximumSpeed = maximumSpeedRange.min(); ; maximumSpeed += maximumSpeedRange.step()) {
                    for (int threshold = laneChangeThresholdRange.min(); ; threshold += laneChangeThresholdRange.step()) {
                        for (int minimumAnticipationSpeed = minimumAnticipationSpeedRange.min(); ;
                                minimumAnticipationSpeed += minimumAnticipationSpeedRange.step()) {
                            configurationId++;
                            for (int repetition = 1; repetition <= repetitions; repetition++) {
                                long runSeed = randomSeed ? RANDOM_SEEDS.nextLong() : seed + (repetition - 1L);
                                SimulationConfig config = new SimulationConfig(
                                        baseConfig.outerRingCells(),
                                        baseConfig.outerRadiusRatio(),
                                        maximumSpeed,
                                        threshold,
                                        probability.doubleValue(),
                                        runSeed,
                                        minimumAnticipationSpeed);
                                RoundaboutSimulation simulation = new RoundaboutSimulation(config);
                                long runId = ++runCount;
                                writer.writeExperimentSnapshot(simulation, runId, config);
                                for (int step = 0; step < steps; step++) {
                                    simulation.step();
                                    writer.writeExperimentSnapshot(simulation, runId, config);
                                    if (simulation.isFrozen()) {
                                        break;
                                    }
                                }
                                writer.writeExperimentSummary(
                                        simulation, runId, configurationId, repetition, config);
                            }
                            if (minimumAnticipationSpeed >= minimumAnticipationSpeedRange.max()) {
                                break;
                            }
                        }
                        if (threshold >= laneChangeThresholdRange.max()) {
                            break;
                        }
                    }
                    if (maximumSpeed >= maximumSpeedRange.max()) {
                        break;
                    }
                }
            }
        }
        return runCount;
    }
}
