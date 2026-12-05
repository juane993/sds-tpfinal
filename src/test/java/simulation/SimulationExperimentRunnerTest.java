package simulation;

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
        SimulationConfig baseConfig = new SimulationConfig(8, 100, 1.2, 3, 12, 0.25, 42);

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
                "recordType,runId,spawnProbability,maximumSpeed,laneChangeThresholdCells,step,"));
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
        SimulationConfig baseConfig = new SimulationConfig(8, 100, 1.2, 3, 12, 0.25, 42);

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
        SimulationConfig baseConfig = new SimulationConfig(11, 100, 1.2, 3, 12, 0.25, 42);

        long runCount = new SimulationExperimentRunner().run(
                baseConfig, 0.4, 0.4, 0.1, 5, 5, 1, 10, 10, 1, 3000, 42, outputPath);

        assertEquals(1, runCount);
        var rows = Files.readAllLines(outputPath);
        String[] summary = rows.getLast().split(",", -1);
        assertEquals("summary", summary[0]);
        long lastStep = Long.parseLong(summary[5]);
        assertTrue(lastStep > 0 && lastStep < 3000, "The run should stop early, but ended at step " + lastStep);
    }

    @Test
    void acceptsAnticipationThresholdsAcrossRequestedRange() {
        assertEquals(1, new SimulationConfig(11, 100, 1.2, 10, 1, 0.1, 42)
                .laneChangeThresholdCells());
        assertEquals(100, new SimulationConfig(11, 100, 1.2, 10, 100, 0.1, 42)
                .laneChangeThresholdCells());
    }
}
