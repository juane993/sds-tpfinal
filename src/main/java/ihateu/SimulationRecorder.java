package ihateu;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Collects per-step car snapshots and writes them to a CSV file. */
public final class SimulationRecorder {
    public static final String CSV_HEADER =
            "step,carId,x,y,speed,phase,origin,destination,completed";

    private final List<CarSnapshot> snapshots = new ArrayList<>();

    public void recordStep(int step, List<Car> cars, List<Car> completedCars) {
        for (Car car : cars) {
            snapshots.add(snapshot(step, car, false));
        }
        for (Car car : completedCars) {
            snapshots.add(snapshot(step, car, true));
        }
    }

    public List<CarSnapshot> getSnapshots() {
        return List.copyOf(snapshots);
    }

    public void writeCsv(Path path) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(CSV_HEADER);
            writer.newLine();
            for (CarSnapshot snapshot : snapshots) {
                writer.write(toCsvRow(snapshot));
                writer.newLine();
            }
        }
    }

    public void clear() {
        snapshots.clear();
    }

    private static CarSnapshot snapshot(int step, Car car, boolean completed) {
        return new CarSnapshot(
                step,
                car.getCarId(),
                car.getX(),
                car.getY(),
                car.getSpeed(),
                car.getPhase(),
                car.getOriginIndex(),
                car.getDestinationIndex(),
                completed);
    }

    private static String toCsvRow(CarSnapshot snapshot) {
        return String.join(",",
                Integer.toString(snapshot.step()),
                Integer.toString(snapshot.carId()),
                Integer.toString(snapshot.x()),
                Integer.toString(snapshot.y()),
                Integer.toString(snapshot.speed()),
                snapshot.phase().name(),
                Integer.toString(snapshot.origin()),
                Integer.toString(snapshot.destination()),
                Boolean.toString(snapshot.completed()));
    }
}
