package output;

import config.SimulationConfig;
import model.SegmentType;
import model.VehicleSnapshot;
import simulation.RoundaboutSimulation;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.StringJoiner;

public final class CsvResultsWriter implements Closeable {
    private static final String[] ARM_NAMES = {"N", "E", "S", "W"};

    private final BufferedWriter writer;
    private final boolean includeExperimentParameters;

    public CsvResultsWriter(Path path) throws IOException {
        this(path, false);
    }

    public CsvResultsWriter(Path path, boolean includeExperimentParameters) throws IOException {
        Path parentDirectory = path.toAbsolutePath().getParent();
        if (parentDirectory != null) {
            Files.createDirectories(parentDirectory);
        }
        this.writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
        this.includeExperimentParameters = includeExperimentParameters;
        if (includeExperimentParameters) {
            writeRow("recordType", "runId", "spawnProbability", "maximumSpeed", "laneChangeThresholdCells",
                    "minimumAnticipationSpeed", "step", "vehicleId", "segment", "arm", "lane", "position",
                    "velocity", "distanceTravelledCells", "origin", "destination", "completed", "totalSpawned",
                    "totalCompleted", "configurationId", "repetition", "seed");
        } else {
            writeRow("step", "vehicleId", "segment", "arm", "lane", "position", "velocity",
                    "distanceTravelledCells", "origin", "destination", "completed");
        }
    }

    public void writeSnapshot(RoundaboutSimulation simulation) throws IOException {
        if (includeExperimentParameters) {
            throw new IllegalStateException("Use writeExperimentSnapshot when experiment parameters are enabled.");
        }
        writeSnapshot(simulation, null, null);
    }

    public void writeExperimentSnapshot(
            RoundaboutSimulation simulation,
            long runId,
            SimulationConfig config) throws IOException {
        if (!includeExperimentParameters) {
            throw new IllegalStateException("Experiment parameters were not enabled for this CSV writer.");
        }
        if (simulation == null || config == null) {
            throw new IllegalArgumentException("Simulation and config are required.");
        }
        writeSnapshot(simulation, runId, config);
    }

    private void writeSnapshot(
            RoundaboutSimulation simulation,
            Long runId,
            SimulationConfig config) throws IOException {
        List<VehicleSnapshot> snapshots = simulation.getVehicleSnapshots();
        for (VehicleSnapshot snapshot : snapshots) {
            if (includeExperimentParameters) {
                writeRow(
                        "snapshot",
                        Long.toString(runId),
                        Double.toString(config.spawnProbability()),
                        Integer.toString(config.maximumSpeed()),
                        Integer.toString(config.laneChangeThresholdCells()),
                        Integer.toString(config.minimumAnticipationSpeed()),
                        Long.toString(snapshot.step()),
                        Long.toString(snapshot.vehicleId()),
                        segmentName(snapshot.segment()),
                        snapshot.arm() < 0 ? "" : ARM_NAMES[snapshot.arm()],
                        snapshot.lane().label(),
                        Integer.toString(snapshot.position()),
                        Integer.toString(snapshot.velocity()),
                        Long.toString(snapshot.distanceTravelledCells()),
                        ARM_NAMES[snapshot.origin()],
                        ARM_NAMES[snapshot.destination()],
                        Boolean.toString(snapshot.completed()),
                        "",
                        "",
                        "",
                        "",
                        "");
            } else {
                writeRow(
                        Long.toString(snapshot.step()),
                        Long.toString(snapshot.vehicleId()),
                        segmentName(snapshot.segment()),
                        snapshot.arm() < 0 ? "" : ARM_NAMES[snapshot.arm()],
                        snapshot.lane().label(),
                        Integer.toString(snapshot.position()),
                        Integer.toString(snapshot.velocity()),
                        Long.toString(snapshot.distanceTravelledCells()),
                        ARM_NAMES[snapshot.origin()],
                        ARM_NAMES[snapshot.destination()],
                        Boolean.toString(snapshot.completed()));
            }
        }
    }

    public void writeExperimentSummary(
            RoundaboutSimulation simulation,
            long runId,
            long configurationId,
            int repetition,
            SimulationConfig config) throws IOException {
        if (!includeExperimentParameters) {
            throw new IllegalStateException("Experiment parameters were not enabled for this CSV writer.");
        }
        if (simulation == null || config == null) {
            throw new IllegalArgumentException("Simulation and config are required.");
        }
        writeRow(
                "summary",
                Long.toString(runId),
                Double.toString(config.spawnProbability()),
                Integer.toString(config.maximumSpeed()),
                Integer.toString(config.laneChangeThresholdCells()),
                Integer.toString(config.minimumAnticipationSpeed()),
                Long.toString(simulation.getTimeStep()),
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                Long.toString(simulation.getTotalSpawned()),
                Long.toString(simulation.getTotalCompleted()),
                Long.toString(configurationId),
                Integer.toString(repetition),
                Long.toString(config.seed()));
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }

    private void writeRow(String... fields) throws IOException {
        StringJoiner row = new StringJoiner(",");
        for (String field : fields) {
            row.add(escape(field));
        }
        writer.write(row.toString());
        writer.newLine();
    }

    private static String escape(String field) {
        if (field.indexOf(',') >= 0 || field.indexOf('"') >= 0 || field.indexOf('\n') >= 0) {
            return '"' + field.replace("\"", "\"\"") + '"';
        }
        return field;
    }

    private static String segmentName(SegmentType segment) {
        return segment.name().toLowerCase(java.util.Locale.ROOT);
    }
}
