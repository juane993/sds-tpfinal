package ihateu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class RoundAboutSimulation {
    private static final int ARM_COUNT = Constants.nSpawnsAndExits;

    private final int maxVel; //5 cells x second
    private final int dt;
    private final int roundAboutCells;
    private final int roundAboutRows;
    private final int roundAboutArmsLength;
    private final int maxT;
    private final Path outputCsv;
    private int t = 0;

    private final CarGenerator carGenerator;
    private final Car[][] carsCells;
    private final List<Car> cars;
    private final List<Car> completedThisStep = new ArrayList<>();
    private final SimulationRecorder recorder = new SimulationRecorder();

    private long totalSpawned;
    private long totalCompleted;

    public RoundAboutSimulation(Builder builder) {
        this.maxVel = builder.maxVel;
        this.maxT = builder.maxT;
        this.outputCsv = builder.outputCsv;
        this.carGenerator = builder.seed == null
                ? new CarGenerator(builder.genProbability)
                : new CarGenerator(builder.genProbability, builder.seed);
        this.roundAboutArmsLength = Constants.roundAboutArmsLenght;
        this.cars = new ArrayList<>();

        this.dt = Constants.dt;
        this.roundAboutCells = Constants.roundAboutCells;
        this.roundAboutRows = Constants.roundAboutRows;

        carsCells = new Car[roundAboutRows + roundAboutArmsLength][roundAboutCells];
        //i know there is a waste of space but its only 600 cells there is no need to optimize memory usage
    }

    /**
     * Advances the simulation by exactly one tick and records the resulting state.
     */
    public void step() {
        completedThisStep.clear();
        spawnCars();
        removeFinishedCars();
        moveCars();
        t += dt;
        recorder.recordStep(t, cars, completedThisStep);
    }

    public void runSimulation() {
        while (t < maxT) {
            step();
        }
        try {
            writeCsv();
        } catch (IOException error) {
            throw new UncheckedIOException("Failed to write simulation CSV to " + outputCsv, error);
        }
    }

    /** Writes the snapshots accumulated so far to the configured CSV path. */
    public void writeCsv() throws IOException {
        recorder.writeCsv(outputCsv);
    }

    public int getTimeStep() {
        return t;
    }

    public long getTotalSpawned() {
        return totalSpawned;
    }

    public long getTotalCompleted() {
        return totalCompleted;
    }

    public List<CarSnapshot> getSnapshots() {
        return recorder.getSnapshots();
    }

    public Path getOutputCsv() {
        return outputCsv;
    }

    private void moveCars() {
        for (Car car : cars) {
            car.move();
        }
    }

    private void removeFinishedCars() {
        for (Pair exit : carGenerator.getExits()) {
            Car car = carsCells[exit.y()][exit.x()];
            if (car != null) {
                cars.remove(car);
                carsCells[exit.y()][exit.x()] = null;
                completedThisStep.add(car);
                totalCompleted++;
            }
        }
    }

    private void spawnCars() {
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            Optional<Car> maybeCar = carGenerator.spawnCar(arm, maxVel, carsCells);
            if (maybeCar.isPresent()) {
                Car car = maybeCar.get();
                cars.add(car);
                carsCells[car.getY()][car.getX()] = car;
                totalSpawned++;
            }
        }
    }

    public static class Builder {

        //Defaults
        private float genProbability = 0.05f;
        private int maxVel = 5; //5 cells x second
        private int maxT = 100;
        private Path outputCsv = Path.of("output", "ihateu-simulation.csv");
        private Long seed = null;

        public Builder withGenProbability(float genProbability) {
            this.genProbability = genProbability;
            return this;
        }

        public Builder withMaxVel(int maxVel) {
            this.maxVel = maxVel;
            return this;
        }

        public Builder withMaxT(int maxT) {
            this.maxT = maxT;
            return this;
        }

        public Builder withOutputCsv(Path outputCsv) {
            this.outputCsv = Objects.requireNonNull(outputCsv, "outputCsv");
            return this;
        }

        public Builder withSeed(long seed) {
            this.seed = seed;
            return this;
        }

        public RoundAboutSimulation build() {
            if (!Float.isFinite(genProbability) || genProbability < 0 || genProbability > 1) {
                throw new IllegalArgumentException("genProbability must be between 0 and 1.");
            }
            if (maxVel < 1) {
                throw new IllegalArgumentException("maxVel must be positive.");
            }
            if (maxT < 0) {
                throw new IllegalArgumentException("maxT must be non-negative.");
            }
            return new RoundAboutSimulation(this);
        }
    }
}
