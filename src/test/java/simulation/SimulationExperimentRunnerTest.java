package simulation;

import config.ExperimentConfig;
import config.SimulationConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationExperimentRunnerTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void runsEverySpeedAndThresholdCombinationAndLabelsCsvRows() throws Exception {
        Path outputPath = temporaryDirectory.resolve("experiments.csv");
        SimulationConfig baseConfig = new SimulationConfig(100, 1.2, 3, 12, 0.25, 42);

        long runCount = new SimulationExperimentRunner().run(
                baseConfig,
                1.0,
                1.0,
                0.1,
                5,
                9,
                2,
                1,
                5,
                2,
                1,
                42,
                outputPath);

        assertEquals(9, runCount);
        var rows = Files.readAllLines(outputPath);
        assertTrue(rows.getFirst().startsWith(
                "recordType,runId,spawnProbability,maximumSpeed,laneChangeThresholdCells,minimumAnticipationSpeed,step,"));
        assertTrue(rows.getFirst().endsWith(",configurationId,repetition,seed"));
        Set<String> runParameters = rows.stream()
                .skip(1)
                .filter(row -> row.startsWith("summary,"))
                .map(row -> {
                    String[] fields = row.split(",", 6);
                    return String.join(",", fields[0], fields[1], fields[2], fields[3], fields[4]);
                })
                .collect(Collectors.toSet());
        assertEquals(Set.of(
                "summary,1,1.0,5,1",
                "summary,2,1.0,5,3",
                "summary,3,1.0,5,5",
                "summary,4,1.0,7,1",
                "summary,5,1.0,7,3",
                "summary,6,1.0,7,5",
                "summary,7,1.0,9,1",
                "summary,8,1.0,9,3",
                "summary,9,1.0,9,5"), runParameters);
    }

    @Test
    void writesSummaryForRunWithNoVehicleSnapshots() throws Exception {
        Path outputPath = temporaryDirectory.resolve("empty-run.csv");
        SimulationConfig baseConfig = new SimulationConfig(100, 1.2, 3, 12, 0.25, 42);

        long runCount = new SimulationExperimentRunner().run(
                baseConfig,
                0.0,
                0.0,
                0.1,
                5,
                5,
                1,
                1,
                1,
                1,
                0,
                42,
                outputPath);

        assertEquals(1, runCount);
        String summary = Files.readAllLines(outputPath).get(1);
        String[] fields = summary.split(",", -1);
        assertEquals("summary", fields[0]);
        assertEquals("0", fields[16]);
        assertEquals("0", fields[17]);
    }

    @Test
    void stopsARunEarlyWhenTheSystemFreezes() throws Exception {
        Path outputPath = temporaryDirectory.resolve("frozen-run.csv");
        SimulationConfig baseConfig = new SimulationConfig(100, 1.2, 3, 12, 0.25, 42);

        long runCount = new SimulationExperimentRunner().run(
                baseConfig, 0.4, 0.4, 0.1, 5, 5, 1, 10, 10, 1, 3000, 42, outputPath);

        assertEquals(1, runCount);
        var rows = Files.readAllLines(outputPath);
        String[] summary = rows.getLast().split(",", -1);
        assertEquals("summary", summary[0]);
        long lastStep = Long.parseLong(summary[6]);
        assertTrue(lastStep > 0 && lastStep < 3000, "The run should stop early, but ended at step " + lastStep);
    }

    @Test
    void acceptsAnticipationThresholdsAcrossRequestedRange() {
        assertEquals(1, new SimulationConfig(100, 1.2, 10, 1, 0.1, 42)
                .laneChangeThresholdCells());
        assertEquals(100, new SimulationConfig(100, 1.2, 10, 100, 0.1, 42)
                .laneChangeThresholdCells());
    }

    @Test
    void runsFromExperimentConfigIncludingMinimumAnticipationSpeedSweep() throws Exception {
        Path outputPath = temporaryDirectory.resolve("config-sweep.csv");
        Path configPath = temporaryDirectory.resolve("config.json");
        Files.writeString(configPath, """
                {
                  "mode": "sweep",
                  "steps": 0,
                  "seed": 42,
                  "outputCsv": "%s",
                  "fixed": { "outerRingCells": 100, "outerRadiusRatio": 1.2 },
                  "sweep": {
                    "spawnProbability": 0.0,
                    "maximumSpeed": 5,
                    "laneChangeThresholdCells": 1,
                    "minimumAnticipationSpeed": { "min": 1, "max": 2, "step": 1 }
                  }
                }
                """.formatted(outputPath.toString().replace("\\", "\\\\")));

        ExperimentConfig config = ExperimentConfig.load(configPath);
        long runCount = new SimulationExperimentRunner().run(config);

        assertEquals(2, runCount);
        var rows = Files.readAllLines(outputPath);
        Set<String> mins = rows.stream().skip(1)
                .filter(r -> r.startsWith("summary,"))
                .map(r -> r.split(",", -1)[5])
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("1", "2"), mins);
    }

    @Test
    void runsEachConfigurationWithRequestedRepetitionsAndSeeds() throws Exception {
        Path outputPath = temporaryDirectory.resolve("repetitions.csv");
        Path configPath = temporaryDirectory.resolve("repetitions.json");
        Files.writeString(configPath, """
                {
                  "mode": "sweep",
                  "steps": 0,
                  "seed": 42,
                  "repetitions": 3,
                  "outputCsv": "%s",
                  "sweep": {
                    "spawnProbability": { "min": 0.0, "max": 0.1, "step": 0.1 },
                    "maximumSpeed": 5,
                    "laneChangeThresholdCells": 1,
                    "minimumAnticipationSpeed": 1
                  }
                }
                """.formatted(outputPath.toString().replace("\\", "\\\\")));

        ExperimentConfig config = ExperimentConfig.load(configPath);
        long runCount = new SimulationExperimentRunner().run(config);

        assertEquals(6, runCount);
        var summaries = Files.readAllLines(outputPath).stream()
                .filter(row -> row.startsWith("summary,"))
                .toList();
        assertEquals(6, summaries.size());

        String[] expectedConfigurationIds = {"1", "1", "1", "2", "2", "2"};
        String[] expectedRepetitions = {"1", "2", "3", "1", "2", "3"};
        String[] expectedSeeds = {"42", "43", "44", "42", "43", "44"};
        for (int index = 0; index < summaries.size(); index++) {
            String[] fields = summaries.get(index).split(",", -1);
            assertEquals(Integer.toString(index + 1), fields[1]);
            assertEquals(expectedConfigurationIds[index], fields[18]);
            assertEquals(expectedRepetitions[index], fields[19]);
            assertEquals(expectedSeeds[index], fields[20]);
        }
    }
}
