package simulation;

import config.SimulationConfig;
import model.Lane;
import model.SegmentType;
import model.Vehicle;
import model.VehicleSnapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

public final class RoundaboutSimulation {
    private static final int ARM_COUNT = 4;
    private static final String[] ARM_NAMES = {"N", "E", "S", "W"};
    private static final char[] DESTINATION_MARKERS = {'N', 'E', 'S', 'W'};

    private record LaneChangeProposal(
            Vehicle vehicle, Lane source, int sourcePosition, Lane target, int targetPosition, int remainingToExit) {
    }

    private final SimulationConfig config;
    private final Random random;
    private final List<VehicleSnapshot> completedThisStep = new ArrayList<>();
    private Vehicle[][] approaches;
    private Vehicle[][] ring;
    private Vehicle[][] exits;
    private long timeStep;
    private long nextVehicleId;
    private long totalSpawned;
    private long totalCompleted;
    private boolean frozen;

    public RoundaboutSimulation(SimulationConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Simulation config is required.");
        }
        this.config = config;
        this.random = new Random(config.seed());
        this.approaches = new Vehicle[ARM_COUNT][config.laneCellsTotal()];
        this.ring = new Vehicle[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            this.ring[lane.index()] = new Vehicle[ringLength(lane)];
        }
        this.exits = new Vehicle[ARM_COUNT][config.laneCellsTotal()];
    }

    public void step() {
        completedThisStep.clear();
        Vehicle[][] previousApproaches = approaches;
        Vehicle[][] previousRing = ring;
        Vehicle[][] previousExits = exits;
        Vehicle[][] nextExits = advanceExits();
        Vehicle[][] nextRing = advanceRing(nextExits);
        Vehicle[][] nextApproaches = advanceApproaches();

        transferVehiclesFromRing(nextRing, nextExits);
        transferVehiclesFromApproaches(nextApproaches, nextRing);

        ring = nextRing;
        approaches = nextApproaches;
        exits = nextExits;
        spawnVehicles();
        timeStep++;
        frozen = isPermanentlyFrozen(previousApproaches, previousRing, previousExits);
    }

    /**
     * True once the system is completely frozen: the last step left every vehicle exactly where it was
     * (so all velocities are 0), at least one vehicle is present, and no new vehicle can ever be spawned
     * (spawning is disabled or every spawn cell is occupied). Since the dynamics are deterministic apart
     * from spawning, nothing can ever change again, so there is no point in simulating further.
     */
    public boolean isFrozen() {
        return frozen;
    }

    private boolean isPermanentlyFrozen(
            Vehicle[][] previousApproaches, Vehicle[][] previousRing, Vehicle[][] previousExits) {
        if (!completedThisStep.isEmpty()) {
            return false;
        }
        if (!Arrays.deepEquals(previousApproaches, approaches)
                || !Arrays.deepEquals(previousRing, ring)
                || !Arrays.deepEquals(previousExits, exits)) {
            return false;
        }
        boolean anyVehicle = false;
        boolean spawnPossible = config.spawnProbability() > 0;
        boolean someSpawnCellFree = false;
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            anyVehicle |= countVehicles(approaches[arm]) + countVehicles(exits[arm]) > 0;
            someSpawnCellFree |= approaches[arm][0] == null;
        }
        for (Lane lane : Lane.values()) {
            anyVehicle |= countVehicles(ring[lane.index()]) > 0;
        }
        return anyVehicle && !(spawnPossible && someSpawnCellFree);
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

    public List<VehicleSnapshot> getVehicleSnapshots() {
        List<VehicleSnapshot> snapshots = new ArrayList<>();
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            appendSnapshots(snapshots, approaches[arm], SegmentType.APPROACH, arm);
            appendSnapshots(snapshots, exits[arm], SegmentType.EXIT, arm);
        }
        for (Lane lane : Lane.values()) {
            appendSnapshots(snapshots, ring[lane.index()], SegmentType.RING, -1);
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
                "step=%d spawned=%d completed=%d%n",
                timeStep, totalSpawned, totalCompleted));
        for (Lane lane : Lane.values()) {
            state.append(lane.label()).append(": ").append(renderLane(ring[lane.index()])).append('\n');
        }
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            state.append(ARM_NAMES[arm]).append(" approach ");
            state.append(countVehicles(approaches[arm]));
            state.append(" | exit ").append(countVehicles(exits[arm]));
            state.append('\n');
        }
        return state.toString();
    }

    private Vehicle[][] advanceRing(Vehicle[][] nextExits) {
        Vehicle[][] currentRing = applyLaneChanges();
        Vehicle[][] next = new Vehicle[Lane.values().length][];
        boolean[] reservedExitArms = new boolean[ARM_COUNT];
        for (Lane lane : Lane.values()) {
            next[lane.index()] = new Vehicle[ringLength(lane)];
            Vehicle[] currentLane = currentRing[lane.index()];
            Vehicle[] nextLane = next[lane.index()];
            for (int position = 0; position < currentLane.length; position++) {
                Vehicle vehicle = currentLane[position];
                if (vehicle == null) {
                    continue;
                }

                if (vehicle.remainingToExit() == 0) {
                    if (lane == Lane.INNER) {
                        vehicle = vehicle.withRemainingToExit(ringLength(lane));
                    } else {
                        int destination = vehicle.destination();
                        if (nextExits[destination][0] == null && !reservedExitArms[destination]) {
                            reservedExitArms[destination] = true;
                        } else {
                            vehicle = vehicle.withSpeed(0);
                        }
                        nextLane[position] = vehicle;
                        continue;
                    }
                }

                int gap = distanceToNextVehicle(currentLane, position, true);
                int speed = updateSpeed(vehicle.speed(), gap);
                if (lane == Lane.INNER && isNearExit(vehicle)) {
                    // Anticipation: slow down towards V_min_ant to be able to move to the outer lane,
                    // but never below it (a positive speed is never reduced to a full stop).
                    speed = Math.min(speed, config.minimumAnticipationSpeed());
                }
                if (lane == Lane.INNER && speed >= vehicle.remainingToExit()) {
                    vehicle = vehicle.withRemainingToExit(ringLength(lane));
                }
                if (lane == Lane.OUTER && speed >= vehicle.remainingToExit()) {
                    int destination = vehicle.destination();
                    if (nextExits[destination][0] == null && !reservedExitArms[destination]) {
                        reservedExitArms[destination] = true;
                    } else {
                        int exitDistance = vehicle.remainingToExit();
                        int exitPosition = (position + exitDistance) % currentLane.length;
                        Vehicle waitingVehicle = vehicle.afterRingMovement(exitDistance).withSpeed(0);
                        putVehicle(nextLane, exitPosition, waitingVehicle);
                        continue;
                    }
                }
                speed = Math.min(speed, vehicle.remainingToExit());
                int nextPosition = (position + speed) % currentLane.length;
                putVehicle(nextLane, nextPosition, vehicle.afterRingMovement(speed));
            }
        }
        return next;
    }

    private boolean isNearExit(Vehicle vehicle) {
        return vehicle.remainingToExit() <= config.laneChangeThresholdCells();
    }

    /**
     * Speed a vehicle could reach next step if it were at {@code position} of {@code laneCells}.
     * Used to answer "am I faster in the inner or the outer lane?".
     */
    private int achievableSpeed(Vehicle[] laneCells, int position, int currentSpeed) {
        int gap = distanceToNextVehicle(laneCells, position, true);
        return Math.min(Math.min(currentSpeed + 1, config.maximumSpeed()), gap);
    }

    private int mapPosition(int position, Lane from, Lane to) {
        int fromLength = ringLength(from);
        int toLength = ringLength(to);
        return (int) Math.round((double) position * toLength / fromLength) % toLength;
    }

    /**
     * Lane choice has two questions only:
     * <ol>
     *   <li>Am I near my exit (remaining cells &lt;= n_ant)? Then I want the outer lane and never leave it.</li>
     *   <li>Otherwise, am I faster in the other lane? Then I move there (ties favour the inner lane,
     *       whose path is shorter, as long as the speed is positive).</li>
     * </ol>
     */
    private Vehicle[][] applyLaneChanges() {
        Vehicle[][] current = ring;
        int[][] proposalCounts = new int[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            proposalCounts[lane.index()] = new int[ringLength(lane)];
        }
        List<LaneChangeProposal> proposals = new ArrayList<>();

        for (Lane source : Lane.values()) {
            Lane target = source == Lane.INNER ? Lane.OUTER : Lane.INNER;
            Vehicle[] sourceCells = current[source.index()];
            Vehicle[] targetCells = current[target.index()];
            for (int position = 0; position < sourceCells.length; position++) {
                Vehicle vehicle = sourceCells[position];
                if (vehicle == null) {
                    continue;
                }
                int targetPosition = mapPosition(position, source, target);
                if (targetCells[targetPosition] != null) {
                    continue;
                }
                int targetRemaining = distanceToExit(targetPosition, vehicle.destination(), target);
                boolean nearExit = isNearExit(vehicle);

                boolean wantsChange;
                if (nearExit) {
                    wantsChange = source == Lane.INNER;
                } else if (target == Lane.INNER && targetRemaining <= config.laneChangeThresholdCells()) {
                    wantsChange = false; // would be "near exit" in the inner lane and bounce straight back
                } else {
                    int here = achievableSpeed(sourceCells, position, vehicle.speed());
                    int there = achievableSpeed(targetCells, targetPosition, vehicle.speed());
                    wantsChange = there > here || (there == here && there > 0 && target == Lane.INNER);
                }
                if (!wantsChange) {
                    continue;
                }
                if (target == Lane.OUTER && targetRemaining == 0 && !nearExit) {
                    continue;
                }
                proposals.add(new LaneChangeProposal(vehicle, source, position, target, targetPosition, targetRemaining));
                proposalCounts[target.index()][targetPosition]++;
            }
        }

        Vehicle[][] projected = new Vehicle[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            projected[lane.index()] = current[lane.index()].clone();
        }
        for (LaneChangeProposal proposal : proposals) {
            if (proposalCounts[proposal.target().index()][proposal.targetPosition()] == 1) {
                projected[proposal.target().index()][proposal.targetPosition()] = proposal.vehicle();
            }
        }

        Vehicle[][] updatedRing = new Vehicle[Lane.values().length][];
        for (Lane lane : Lane.values()) {
            updatedRing[lane.index()] = current[lane.index()].clone();
        }
        List<LaneChangeProposal> accepted = new ArrayList<>();
        for (LaneChangeProposal proposal : proposals) {
            if (proposalCounts[proposal.target().index()][proposal.targetPosition()] == 1
                    && hasSafeGap(projected[proposal.target().index()], proposal.targetPosition(), proposal.vehicle())) {
                accepted.add(proposal);
            }
        }
        for (LaneChangeProposal proposal : accepted) {
            updatedRing[proposal.source().index()][proposal.sourcePosition()] = null;
        }
        for (LaneChangeProposal proposal : accepted) {
            updatedRing[proposal.target().index()][proposal.targetPosition()] =
                    proposal.vehicle().inLane(proposal.target(), proposal.remainingToExit());
        }
        return updatedRing;
    }

    private boolean hasSafeGap(Vehicle[] targetLane, int targetPosition, Vehicle vehicle) {
        if (targetLane[targetPosition] == null || targetLane[targetPosition].id() != vehicle.id()) {
            return false;
        }

        int frontGap = distanceToNextVehicle(targetLane, targetPosition, true);
        int requiredFrontGap = Math.min(config.maximumSpeed(), vehicle.speed() + 1);
        if (frontGap < requiredFrontGap) {
            return false;
        }

        int rearPosition = findPreviousVehiclePosition(targetLane, targetPosition);
        if (rearPosition < 0) {
            return true;
        }

        int rearGap = (targetPosition - rearPosition + targetLane.length) % targetLane.length - 1;
        return rearGap >= targetLane[rearPosition].speed();
    }

    private int findPreviousVehiclePosition(Vehicle[] lane, int position) {
        for (int distance = 1; distance < lane.length; distance++) {
            int previousPosition = (position - distance + lane.length) % lane.length;
            if (lane[previousPosition] != null) {
                return previousPosition;
            }
        }
        return -1;
    }

    private int distanceToExit(int position, int destination, Lane lane) {
        int exitPosition = armPosition(destination, lane);
        return (exitPosition - position + ringLength(lane)) % ringLength(lane);
    }

    private Vehicle[][] advanceApproaches() {
        Vehicle[][] next = new Vehicle[ARM_COUNT][config.laneCellsTotal()];
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            Vehicle[] currentLane = approaches[arm];
            Vehicle[] nextLane = next[arm];
            for (int position = 0; position < currentLane.length; position++) {
                Vehicle vehicle = currentLane[position];
                if (vehicle == null) {
                    continue;
                }

                int gap = distanceToNextVehicle(currentLane, position, false);
                int speed = updateSpeed(vehicle.speed(), gap);
                speed = Math.min(speed, currentLane.length - 1 - position);
                int nextPosition = Math.min(position + speed, currentLane.length - 1);
                putVehicle(nextLane, nextPosition, vehicle.afterRoadMovement(speed));
            }
        }
        return next;
    }

    private Vehicle[][] advanceExits() {
        Vehicle[][] next = new Vehicle[ARM_COUNT][config.laneCellsTotal()];
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            Vehicle[] currentLane = exits[arm];
            Vehicle[] nextLane = next[arm];
            for (int position = 0; position < currentLane.length; position++) {
                Vehicle vehicle = currentLane[position];
                if (vehicle == null) {
                    continue;
                }

                int gap = distanceToNextVehicle(currentLane, position, false);
                int destinationPosition = currentLane.length - 1;
                int speed = Math.min(updateSpeed(vehicle.speed(), gap), destinationPosition - position);
                int nextPosition = position + speed;
                if (nextPosition >= destinationPosition) {
                    totalCompleted++;
                    completedThisStep.add(new VehicleSnapshot(
                            timeStep + 1,
                            vehicle.id(),
                            SegmentType.EXIT,
                            arm,
                            vehicle.lane(),
                            destinationPosition,
                            speed,
                            vehicle.distanceTravelledCells() + speed,
                            vehicle.origin(),
                            vehicle.destination(),
                            true));
                } else {
                    putVehicle(nextLane, nextPosition, vehicle.afterRoadMovement(speed));
                }
            }
        }
        return next;
    }

    private void transferVehiclesFromRing(Vehicle[][] nextRing, Vehicle[][] nextExits) {
        for (Lane lane : Lane.values()) {
            Vehicle[] ringLane = nextRing[lane.index()];
            for (int position = 0; position < ringLane.length; position++) {
                Vehicle vehicle = ringLane[position];
                if (vehicle == null || vehicle.remainingToExit() != 0) {
                    continue;
                }

                Vehicle[] exitLane = nextExits[vehicle.destination()];
                if (exitLane[0] == null) {
                    exitLane[0] = vehicle.withSpeed(speedAfterTransfer(vehicle));
                    ringLane[position] = null;
                }
            }
        }
    }

    private void transferVehiclesFromApproaches(Vehicle[][] nextApproaches, Vehicle[][] nextRing) {
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            Vehicle[] approachLane = nextApproaches[arm];
            int approachEnd = approachLane.length - 1;
            Vehicle vehicle = approachLane[approachEnd];
            if (vehicle == null) {
                continue;
            }

            Lane lane = chooseEntryLane(arm, vehicle, nextRing);
            if (lane == null) {
                continue;
            }
            int entryPosition = armPosition(arm, lane);
            int remaining = distanceToExit(entryPosition, vehicle.destination(), lane);
            if (remaining == 0) {
                remaining = ringLength(lane);
            }
            nextRing[lane.index()][entryPosition] =
                    vehicle.withSpeed(speedAfterTransfer(vehicle)).inLane(lane, remaining);
            approachLane[approachEnd] = null;
        }
    }

    /** Entry lane: outer if the exit is within n_ant cells, otherwise the faster free lane (ties: inner). */
    private Lane chooseEntryLane(int arm, Vehicle vehicle, Vehicle[][] nextRing) {
        boolean outerFree = nextRing[Lane.OUTER.index()][armPosition(arm, Lane.OUTER)] == null;
        boolean innerFree = nextRing[Lane.INNER.index()][armPosition(arm, Lane.INNER)] == null;

        int outerRemaining = distanceToExit(armPosition(arm, Lane.OUTER), vehicle.destination(), Lane.OUTER);
        if (outerRemaining == 0) {
            outerRemaining = ringLength(Lane.OUTER);
        }
        if (outerRemaining <= config.laneChangeThresholdCells()) {
            return outerFree ? Lane.OUTER : null;
        }
        if (!outerFree) {
            return innerFree ? Lane.INNER : null;
        }
        if (!innerFree) {
            return Lane.OUTER;
        }
        int entrySpeed = speedAfterTransfer(vehicle);
        int innerSpeed = achievableSpeed(nextRing[Lane.INNER.index()], armPosition(arm, Lane.INNER), entrySpeed);
        int outerSpeed = achievableSpeed(nextRing[Lane.OUTER.index()], armPosition(arm, Lane.OUTER), entrySpeed);
        return outerSpeed > innerSpeed ? Lane.OUTER : Lane.INNER;
    }

    private int speedAfterTransfer(Vehicle vehicle) {
        return Math.clamp(vehicle.speed(), 1, config.maximumSpeed());
    }

    private void spawnVehicles() {
        for (int arm = 0; arm < ARM_COUNT; arm++) {
            if (random.nextDouble() >= config.spawnProbability()) {
                continue;
            }

            int destination = random.nextInt(ARM_COUNT);
            if (approaches[arm][0] != null) {
                continue;
            }

            // The ring lane is chosen when the vehicle enters the ring, not at spawn.
            approaches[arm][0] =
                    new Vehicle(nextVehicleId++, arm, destination, Lane.OUTER, 0, 0, 0);
            totalSpawned++;
        }
    }

    private int updateSpeed(int currentSpeed, int gap) {
        int speed = Math.min(currentSpeed + 1, config.maximumSpeed());
        return Math.min(speed, gap);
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

    /**
     * Position of an arm on a ring lane. Positions increase counterclockwise, so the arms are
     * laid out as N, W, S, E. This makes the outer lane the right-hand lane for right-hand traffic.
     */
    private int armPosition(int arm, Lane lane) {
        int counterclockwiseArm = (ARM_COUNT - arm) % ARM_COUNT;
        return (int) ((long) counterclockwiseArm * ringLength(lane) / ARM_COUNT);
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
            int arm) {
        for (int position = 0; position < laneState.length; position++) {
            Vehicle vehicle = laneState[position];
            if (vehicle != null) {
                snapshots.add(new VehicleSnapshot(
                        timeStep,
                        vehicle.id(),
                        segment,
                        arm,
                        vehicle.lane(),
                        position,
                        vehicle.speed(),
                        vehicle.distanceTravelledCells(),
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

}
