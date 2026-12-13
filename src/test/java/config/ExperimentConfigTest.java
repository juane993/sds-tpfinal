package config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ExperimentConfigTest {
    @TempDir
    Path tempDir;

    @Test
    void missingValuesUseDefaults() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, "{}");

        ExperimentConfig loaded = ExperimentConfig.load(config);

        assertEquals(ExperimentConfig.MODE_SINGLE, loaded.mode());
        assertEquals(4000, loaded.steps());
        assertEquals(42L, loaded.seed());
        assertEquals(1, loaded.repetitions());
        assertEquals(Path.of("output", "simulation-results.csv"), loaded.outputCsv());
        SimulationConfig sim = loaded.toSimulationConfig();
        assertEquals(100, sim.outerRingCells());
        assertEquals(1.2, sim.outerRadiusRatio());
        assertEquals(5, sim.maximumSpeed());
        assertEquals(12, sim.laneChangeThresholdCells());
        assertEquals(0.25, sim.spawnProbability());
        assertEquals(1, sim.minimumAnticipationSpeed());
    }

    @Test
    void sweepRangesAndFixedValuesAreResolved() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, """
                {
                  "mode": "sweep",
                  "steps": 10,
                  "seed": 7,
                  "repetitions": 3,
                  "outputCsv": "output/x.csv",
                  "fixed": {
                    "outerRingCells": 100,
                    "outerRadiusRatio": 1.2,
                    "minimumAnticipationSpeed": 2
                  },
                  "sweep": {
                    "spawnProbability": { "min": 0.1, "max": 0.2, "step": 0.1 },
                    "maximumSpeed": 5,
                    "laneChangeThresholdCells": { "min": 1, "max": 3, "step": 2 }
                  }
                }
                """);

        ExperimentConfig loaded = ExperimentConfig.load(config);

        assertEquals(ExperimentConfig.MODE_SWEEP, loaded.mode());
        assertEquals(10, loaded.steps());
        assertEquals(7L, loaded.seed());
        assertEquals(3, loaded.repetitions());
        assertEquals(2, loaded.toSimulationConfig().minimumAnticipationSpeed());
        assertEquals(0.1, loaded.spawnProbabilityRangeOrFixed().min());
        assertEquals(0.2, loaded.spawnProbabilityRangeOrFixed().max());
        assertEquals(5, loaded.maximumSpeedRangeOrFixed().min());
        assertEquals(5, loaded.maximumSpeedRangeOrFixed().max());
        assertEquals(1, loaded.laneChangeThresholdRangeOrFixed().min());
        assertEquals(3, loaded.laneChangeThresholdRangeOrFixed().max());
        assertEquals(2, loaded.minimumAnticipationSpeedRangeOrFixed().min());
        assertEquals(2, loaded.minimumAnticipationSpeedRangeOrFixed().max());
    }

    @Test
    void unknownKeyFails() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, "{ \"oops\": 1 }");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ExperimentConfig.load(config));
        assertTrue(e.getMessage().contains("Unknown key"));
    }

    @Test
    void duplicateFixedAndSweepFails() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, """
                { "fixed": {"maximumSpeed": 5}, "sweep": {"maximumSpeed": {"min":1,"max":2,"step":1}} }
                """);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ExperimentConfig.load(config));
        assertTrue(e.getMessage().contains("both fixed and sweep"));
    }

    @Test
    void repetitionsMustBePositive() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, "{ \"repetitions\": 0 }");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ExperimentConfig.load(config));
        assertTrue(e.getMessage().contains("at least 1"));
    }

    @Test
    void repetitionsAboveOneRequireSweepMode() throws Exception {
        Path config = tempDir.resolve("config.json");
        Files.writeString(config, "{ \"mode\": \"single\", \"repetitions\": 2 }");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ExperimentConfig.load(config));
        assertTrue(e.getMessage().contains("only supported in sweep mode"));
    }
}
