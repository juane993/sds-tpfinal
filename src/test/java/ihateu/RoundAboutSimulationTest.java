package ihateu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundAboutSimulationTest {

    @TempDir
    Path tempDir;

    private RoundAboutSimulation simulation(
            float genProbability, int maxVel, int maxT, long seed, Path outputCsv) {
        return new RoundAboutSimulation.Builder()
                .withGenProbability(genProbability)
                .withMaxVel(maxVel)
                .withMaxT(maxT)
                .withSeed(seed)
                .withOutputCsv(outputCsv)
                .build();
    }

    @Test
    void stepAdvancesTimeAndRecordsOneSnapshotSet() {
        RoundAboutSimulation simulation =
                simulation(1f, 5, 3, 42, tempDir.resolve("step.csv"));

        assertEquals(0, simulation.getTimeStep());
        simulation.step();

        assertEquals(1, simulation.getTimeStep());
        assertEquals(4, simulation.getTotalSpawned());
        assertFalse(simulation.getSnapshots().isEmpty());
        assertTrue(simulation.getSnapshots().stream().allMatch(snapshot -> snapshot.step() == 1));
    }

    @Test
    void completedCarsAreRecordedWithCompletedFlag() {
        RoundAboutSimulation simulation =
                simulation(0.5f, 5, 500, 7, tempDir.resolve("completed.csv"));

        boolean completed = false;
        for (int step = 0; step < 500 && !completed; step++) {
            simulation.step();
            completed = simulation.getSnapshots().stream().anyMatch(CarSnapshot::completed);
        }

        assertTrue(completed, "expected at least one completed trip");
        assertTrue(simulation.getTotalCompleted() > 0);
    }

    @Test
    void runSimulationWritesTheConfiguredCsv() throws Exception {
        Path csv = tempDir.resolve("nested").resolve("simulation.csv");
        RoundAboutSimulation simulation = simulation(0.5f, 5, 50, 42, csv);

        simulation.runSimulation();

        assertTrue(Files.exists(csv));
        List<String> lines = Files.readAllLines(csv);
        assertEquals(SimulationRecorder.CSV_HEADER, lines.get(0));
        assertEquals(simulation.getSnapshots().size(), lines.size() - 1);
        assertTrue(lines.size() > 1);
        for (String line : lines.subList(1, lines.size())) {
            assertTrue(
                    line.matches(
                            "\\d+,\\d+,\\d+,\\d+,\\d+,(APPROACH|RING|EXIT),\\d+,\\d+,(true|false)"),
                    () -> "unexpected CSV row: " + line);
        }
    }

    @Test
    void seededRunsProduceIdenticalSnapshots() {
        RoundAboutSimulation first =
                simulation(0.5f, 5, 60, 99, tempDir.resolve("first.csv"));
        RoundAboutSimulation second =
                simulation(0.5f, 5, 60, 99, tempDir.resolve("second.csv"));

        for (int step = 0; step < 60; step++) {
            first.step();
            second.step();
        }

        assertEquals(first.getSnapshots(), second.getSnapshots());
    }

    @Test
    void runSimulationIsEquivalentToRepeatedSteps() {
        RoundAboutSimulation automatic =
                simulation(0.5f, 4, 80, 123, tempDir.resolve("automatic.csv"));
        RoundAboutSimulation manual =
                simulation(0.5f, 4, 80, 123, tempDir.resolve("manual.csv"));

        automatic.runSimulation();
        for (int step = 0; step < 80; step++) {
            manual.step();
        }

        assertEquals(automatic.getTimeStep(), manual.getTimeStep());
        assertEquals(automatic.getTotalSpawned(), manual.getTotalSpawned());
        assertEquals(automatic.getTotalCompleted(), manual.getTotalCompleted());
        assertEquals(automatic.getSnapshots(), manual.getSnapshots());
    }

    @Test
    void activeCarsInOneStepNeverShareACell() {
        RoundAboutSimulation simulation =
                simulation(0.8f, 5, 200, 21, tempDir.resolve("cells.csv"));

        for (int step = 0; step < 200; step++) {
            simulation.step();
        }

        Map<Integer, Set<String>> occupiedByStep = new HashMap<>();
        for (CarSnapshot snapshot : simulation.getSnapshots()) {
            if (snapshot.completed()) {
                continue;
            }
            String cell = snapshot.x() + ":" + snapshot.y();
            Set<String> occupied =
                    occupiedByStep.computeIfAbsent(snapshot.step(), key -> new HashSet<>());
            assertTrue(
                    occupied.add(cell),
                    () -> "two active cars share cell " + cell + " at step " + snapshot.step());
        }
    }

    @Test
    void snapshotsExposeValidPhasesAndArms() {
        RoundAboutSimulation simulation =
                simulation(0.6f, 5, 100, 5, tempDir.resolve("phases.csv"));
        simulation.runSimulation();

        Set<String> validPhases =
                List.of(CarPhase.values()).stream()
                        .map(Enum::name)
                        .collect(Collectors.toSet());
        for (CarSnapshot snapshot : simulation.getSnapshots()) {
            assertTrue(validPhases.contains(snapshot.phase().name()));
            assertTrue(snapshot.origin() >= 0 && snapshot.origin() < Constants.nSpawnsAndExits);
            assertTrue(
                    snapshot.destination() >= 0
                            && snapshot.destination() < Constants.nSpawnsAndExits);
        }
    }
}
