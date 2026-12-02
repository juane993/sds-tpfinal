package output;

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

    public CsvResultsWriter(Path path) throws IOException {
        Path parentDirectory = path.toAbsolutePath().getParent();
        if (parentDirectory != null) {
            Files.createDirectories(parentDirectory);
        }
        this.writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
        writeRow("step", "vehicleId", "segment", "arm", "lane", "position", "velocity", "distanceTravelledCells",
                "origin", "destination", "completed");
    }

    public void writeSnapshot(RoundaboutSimulation simulation) throws IOException {
        List<VehicleSnapshot> snapshots = simulation.getVehicleSnapshots();
        for (VehicleSnapshot snapshot : snapshots) {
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
