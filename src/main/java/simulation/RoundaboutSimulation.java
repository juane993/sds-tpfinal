package simulation;

import config.SimulationConfig;
import model.Lane;
import model.SegmentType;
import model.Vehicle;
import model.VehicleSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

public final class RoundaboutSimulation {
    private static final int ARM_COUNT = 4;
    private static final String[] ARM_NAMES = {"N", "E", "S", "W"};
    private static final char[] DESTINATION_MARKERS = {'N', 'E', 'S', 'W'};

    private final SimulationConfig config;
    private final Random random;
    private final List<VehicleSnapshot> completedThisStep = new ArrayList<>();
    private Vehicle[][][] approaches;
    private Vehicle[][] ring;
    private Vehicle[][][] exits;
    private long timeStep;
    private long nextVehicleId;
    private long totalSpawned;
    private long totalCompleted;

    public RoundaboutSimulation(SimulationConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Simulation config is required.");
        }
        this.config = config;
        this.random = new Random(config.seed());
        this.approaches = new Vehicle[ARM_COUNT][Lane.values().length][config.laneCellsTotal()];
        this.ring = new Vehicle[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            this.ring[lane.index()] = new Vehicle[ringLength(lane)];
        }
        this.exits = new Vehicle[ARM_COUNT][Lane.values().length][config.laneCellsTotal()];
    }

    public void step() {
        completedThisStep.clear();
        Vehicle[][] nextRing = advanceRing();
        Vehicle[][][] nextApproaches = advanceApproaches(nextRing);
        Vehicle[][][] nextExits = advanceExits();

        transferVehiclesFromRing(nextRing, nextExits);
        transferVehiclesFromApproaches(nextApproaches, nextRing);

        ring = nextRing;
        approaches = nextApproaches;
        exits = nextExits;
        spawnVehicles();
        timeStep++;
    }

    public long getTimeStep() {
        return timeStep;
    }

    public long getTotalSpawned() {
        return totalSpawned;
    }

    public long getTotalCompleted() {
        return totalCompleted;
    }

    public int getActiveVehicleCount() {
        int count = 0;
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                count += countVehicles(approaches[arm][lane.index()]);
                count += countVehicles(exits[arm][lane.index()]);
            }
        }
        for (Lane lane : Lane.values()) {
            count += countVehicles(ring[lane.index()]);
        }
        return count;
    }

    public double getAverageSpeed() {
        long totalSpeed = 0;
        int count = 0;
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                totalSpeed += sumSpeeds(approaches[arm][lane.index()]);
                count += countVehicles(approaches[arm][lane.index()]);
                totalSpeed += sumSpeeds(exits[arm][lane.index()]);
                count += countVehicles(exits[arm][lane.index()]);
            }
        }
        for (Lane lane : Lane.values()) {
            totalSpeed += sumSpeeds(ring[lane.index()]);
            count += countVehicles(ring[lane.index()]);
        }
        return count == 0 ? 0 : (double) totalSpeed / count;
    }

    public List<VehicleSnapshot> getVehicleSnapshots() {
        List<VehicleSnapshot> snapshots = new ArrayList<>(getActiveVehicleCount() + completedThisStep.size());
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                appendSnapshots(snapshots, approaches[arm][lane.index()], SegmentType.APPROACH, arm, lane);
                appendSnapshots(snapshots, exits[arm][lane.index()], SegmentType.EXIT, arm, lane);
            }
        }
        for (Lane lane : Lane.values()) {
            appendSnapshots(snapshots, ring[lane.index()], SegmentType.RING, -1, lane);
        }
        snapshots.addAll(completedThisStep);
        snapshots.sort(Comparator.comparingLong(VehicleSnapshot::vehicleId));
        return List.copyOf(snapshots);
    }

    public String getRingLaneState(Lane lane) {
        if (lane == null) {
            throw new IllegalArgumentException("Lane is required.");
        }
        return renderLane(ring[lane.index()]);
    }

    // Helper function. Prints in the terminal how is the simulation going. Might be unnecessary. 
    public String getState() {
        StringBuilder state = new StringBuilder();
        state.append(String.format(
                "step=%d active=%d spawned=%d completed=%d meanSpeed=%.2f%n",
                timeStep, getActiveVehicleCount(), totalSpawned, totalCompleted, getAverageSpeed()));
        for (Lane lane : Lane.values()) {
            state.append(lane.label()).append(": ").append(renderLane(ring[lane.index()])).append('\n');
        }
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            state.append(ARM_NAMES[arm]).append(" approach ");
            state.append("outer=").append(countVehicles(approaches[arm][Lane.OUTER.index()]));
            state.append(" inner=").append(countVehicles(approaches[arm][Lane.INNER.index()]));
            state.append(" | exit ");
            state.append("outer=").append(countVehicles(exits[arm][Lane.OUTER.index()]));
            state.append(" inner=").append(countVehicles(exits[arm][Lane.INNER.index()]));
            state.append('\n');
        }
        return state.toString();
    }
    // TODO: chequear de aca para abajo. Falta toda la logica de 
        // ej. si estoy a x cantidad de cells de la salida, entonces...
    private Vehicle[][] advanceRing() {
        Vehicle[][] next = new Vehicle[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            next[lane.index()] = new Vehicle[ringLength(lane)];
            Vehicle[] currentLane = ring[lane.index()];
            Vehicle[] nextLane = next[lane.index()];
            for (int position = 0; position < currentLane.length; position++) {
                Vehicle vehicle = currentLane[position];
                if (vehicle == null) {
                    continue;
                }

                if (vehicle.remainingToExit() == 0) {
                    nextLane[position] = vehicle.withSpeed(0);
                    continue;
                }

                int gap = distanceToNextVehicle(currentLane, position, true);
                int speed = updateSpeed(vehicle.speed(), gap);
                speed = Math.min(speed, vehicle.remainingToExit());
                int nextPosition = (position + speed) % currentLane.length;
                putVehicle(nextLane, nextPosition, vehicle.afterRingMovement(speed));
            }
        }
        return next;
    }

    private Vehicle[][][] advanceApproaches(Vehicle[][] nextRing) {
        Vehicle[][][] next = new Vehicle[ARM_COUNT][Lane.values().length][config.laneCellsTotal()];
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                Vehicle[] currentLane = approaches[arm][lane.index()];
                Vehicle[] nextLane = next[arm][lane.index()];
                for (int position = 0; position < currentLane.length; position++) {
                    Vehicle vehicle = currentLane[position];
                    if (vehicle == null) {
                        continue;
                    }

                    int gap = distanceToNextVehicle(currentLane, position, false);
                    int speed = updateSpeed(vehicle.speed(), gap);
                    speed = Math.min(speed, currentLane.length - 1 - position);
                    int nextPosition = Math.min(position + speed, currentLane.length - 1);
                    putVehicle(nextLane, nextPosition, vehicle.withSpeed(speed));
                }
            }
        }
        return next;
    }

    private Vehicle[][][] advanceExits() {
        Vehicle[][][] next = new Vehicle[ARM_COUNT][Lane.values().length][config.laneCellsTotal()];
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                Vehicle[] currentLane = exits[arm][lane.index()];
                Vehicle[] nextLane = next[arm][lane.index()];
                for (int position = 0; position < currentLane.length; position++) {
                    Vehicle vehicle = currentLane[position];
                    if (vehicle == null) {
                        continue;
                    }

                    int gap = distanceToNextVehicle(currentLane, position, false);
                    int speed = updateSpeed(vehicle.speed(), gap);
                    int nextPosition = position + speed;
                    if (nextPosition >= currentLane.length) {
                        totalCompleted++;
                        completedThisStep.add(new VehicleSnapshot(
                                timeStep + 1,
                                vehicle.id(),
                                SegmentType.EXIT,
                                arm,
                                lane,
                                currentLane.length,
                                speed,
                                vehicle.origin(),
                                vehicle.destination(),
                                true));
                    } else {
                        putVehicle(nextLane, nextPosition, vehicle.withSpeed(speed));
                    }
                }
            }
        }
        return next;
    }

    private void transferVehiclesFromRing(Vehicle[][] nextRing, Vehicle[][][] nextExits) {
        for (Lane lane : Lane.values()) {
            Vehicle[] ringLane = nextRing[lane.index()];
            for (int position = 0; position < ringLane.length; position++) {
                Vehicle vehicle = ringLane[position];
                if (vehicle == null || vehicle.remainingToExit() != 0) {
                    continue;
                }

                Vehicle[] exitLane = nextExits[vehicle.destination()][lane.index()];
                if (exitLane[0] == null) {
                    exitLane[0] = vehicle.withSpeed(0);
                    ringLane[position] = null;
                }
            }
        }
    }

    private void transferVehiclesFromApproaches(Vehicle[][][] nextApproaches, Vehicle[][] nextRing) {
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            for (Lane lane : Lane.values()) {
                int entryPosition = armPosition(arm, lane);
                Vehicle[] approachLane = nextApproaches[arm][lane.index()];
                int approachEnd = approachLane.length - 1;
                Vehicle vehicle = approachLane[approachEnd];
                Vehicle[] ringLane = nextRing[lane.index()];
                if (vehicle != null && ringLane[entryPosition] == null) {
                    ringLane[entryPosition] = vehicle.withSpeed(0);
                    approachLane[approachEnd] = null;
                }
            }
        }
    }

    private void spawnVehicles() {
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            if (random.nextDouble() >= config.spawnProbability()) {
                continue;
            }

            boolean outerAvailable = approaches[arm][Lane.OUTER.index()][0] == null;
            boolean innerAvailable = approaches[arm][Lane.INNER.index()][0] == null;
            if (!outerAvailable && !innerAvailable) {
                continue;
            }

            Lane lane;
            if (outerAvailable && innerAvailable) {
                lane = random.nextBoolean() ? Lane.OUTER : Lane.INNER;
            } else {
                lane = outerAvailable ? Lane.OUTER : Lane.INNER;
            }

            int destination = random.nextInt(ARM_COUNT);
            int distanceToExit =
                    armPosition(destination, lane) - armPosition(arm, lane);
            if (distanceToExit <= 0) {
                distanceToExit += ringLength(lane);
            }
            approaches[arm][lane.index()][0] =
                    new Vehicle(nextVehicleId++, arm, destination, lane, 0, distanceToExit);
            totalSpawned++;
        }
    }

    private int updateSpeed(int currentSpeed, int gap) {
        int speed = Math.min(currentSpeed + 1, config.maximumSpeed());
        speed = Math.min(speed, gap);
        if (speed > 0 && random.nextDouble() < config.brakeProbability()) {
            speed--;
        }
        return speed;
    }

    private int distanceToNextVehicle(Vehicle[] lane, int position, boolean circular) {
        for (int distance = 1; distance < lane.length; distance++) {
            int nextPosition = position + distance;
            if (circular) {
                nextPosition %= lane.length;
            } else if (nextPosition >= lane.length) {
                break;
            }
            if (lane[nextPosition] != null) {
                return distance - 1;
            }
        }
        return circular ? lane.length - 1 : lane.length - position;
    }

    private int ringLength(Lane lane) {
        return lane == Lane.OUTER ? config.outerRingCells() : config.innerRingCells();
    }

    private int armPosition(int arm, Lane lane) {
        return (int) ((long) arm * ringLength(lane) / ARM_COUNT);
    }

    private String renderLane(Vehicle[] lane) {
        StringBuilder rendered = new StringBuilder(lane.length);
        for (Vehicle vehicle : lane) {
            rendered.append(vehicle == null ? '.' : DESTINATION_MARKERS[vehicle.destination()]);
        }
        return rendered.toString();
    }

    private void appendSnapshots(
            List<VehicleSnapshot> snapshots,
            Vehicle[] laneState,
            SegmentType segment,
            int arm,
            Lane lane) {
        for (int position = 0; position < laneState.length; position++) {
            Vehicle vehicle = laneState[position];
            if (vehicle != null) {
                snapshots.add(new VehicleSnapshot(
                        timeStep,
                        vehicle.id(),
                        segment,
                        arm,
                        lane,
                        position,
                        vehicle.speed(),
                        vehicle.origin(),
                        vehicle.destination(),
                        false));
            }
        }
    }

    private static void putVehicle(Vehicle[] lane, int position, Vehicle vehicle) {
        if (lane[position] != null) {
            throw new IllegalStateException("Vehicle update produced a collision.");
        }
        lane[position] = vehicle;
    }

    private static int countVehicles(Vehicle[] lane) {
        int count = 0;
        for (Vehicle vehicle : lane) {
            if (vehicle != null) {
                count++;
            }
        }
        return count;
    }

    private static long sumSpeeds(Vehicle[] lane) {
        long total = 0;
        for (Vehicle vehicle : lane) {
            if (vehicle != null) {
                total += vehicle.speed();
            }
        }
        return total;
    }
}
