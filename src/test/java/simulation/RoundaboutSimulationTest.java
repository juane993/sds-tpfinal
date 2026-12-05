package simulation;

import config.SimulationConfig;
import model.Lane;
import model.SegmentType;
import model.Vehicle;
import model.VehicleSnapshot;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RoundaboutSimulationTest {
    @Test
    void seededSimulationIsDeterministicAndPreservesTrafficInvariants() {
        SimulationConfig config = new SimulationConfig(100, 1.2, 3, 12, 0.8, 42);
        RoundaboutSimulation first = new RoundaboutSimulation(config);
        RoundaboutSimulation second = new RoundaboutSimulation(config);
        boolean observedCompletion = false;

        for (int step = 0; step < 160; step++) {
            first.step();
            second.step();

            assertEquals(step + 1L, first.getTimeStep());
            assertEquals(first.getVehicleSnapshots(), second.getVehicleSnapshots());

            Set<Long> vehicleIds = new HashSet<>();
            Set<OccupiedCell> occupiedCells = new HashSet<>();
            long activeVehicles = 0;
            for (VehicleSnapshot snapshot : first.getVehicleSnapshots()) {
                assertTrue(vehicleIds.add(snapshot.vehicleId()), "A vehicle must appear once per snapshot.");
                assertTrue(snapshot.velocity() <= config.maximumSpeed());
                if (!snapshot.completed()) {
                    activeVehicles++;
                } else {
                    observedCompletion = true;
                    assertEquals(config.laneCellsTotal() - 1, snapshot.position());
                }

                Lane physicalLane = snapshot.segment() == SegmentType.RING ? snapshot.lane() : null;
                OccupiedCell cell = new OccupiedCell(
                        snapshot.segment(), snapshot.arm(), physicalLane, snapshot.position());
                assertTrue(occupiedCells.add(cell), "Two vehicles cannot occupy the same physical cell.");
            }

            assertEquals(first.getTotalSpawned(), activeVehicles + first.getTotalCompleted());
        }

        assertTrue(first.getTotalSpawned() > 0);
        assertTrue(first.getTotalCompleted() > 0);
        assertTrue(observedCompletion);
    }

    @Test
    void blockedExitStopsOuterVehicleButInnerVehicleContinuesAndTransfersWhenClear()
            throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 3, 12, 0.0, 42);
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        Vehicle[][] ring = vehicleArray(simulation, "ring");
        ring[Lane.OUTER.index()][config.outerRingCells() - 1] =
                new Vehicle(1, 1, 0, Lane.OUTER, 1, 1, 0);
        ring[Lane.INNER.index()][config.innerRingCells() - 1] =
                new Vehicle(2, 1, 0, Lane.INNER, 1, 1, 0);

        Vehicle[][] exits = vehicleArray(simulation, "exits");
        exits[0][0] = new Vehicle(3, 0, 0, Lane.OUTER, 0, 0, 0);
        exits[0][1] = new Vehicle(4, 0, 0, Lane.OUTER, 0, 0, 0);

        simulation.step();

        VehicleSnapshot outerWaiter = snapshotFor(simulation, 1);
        VehicleSnapshot innerCirculator = snapshotFor(simulation, 2);
        assertEquals(SegmentType.RING, outerWaiter.segment());
        assertEquals(0, outerWaiter.position());
        assertEquals(0, outerWaiter.velocity());
        assertEquals(SegmentType.RING, innerCirculator.segment());
        // Near its exit the inner vehicle anticipates: it slows to V_min_ant (1) but does not stop.
        assertEquals(0, innerCirculator.position());
        assertEquals(1, innerCirculator.velocity());

        simulation.step();

        VehicleSnapshot transferredVehicle = snapshotFor(simulation, 1);
        assertEquals(SegmentType.EXIT, transferredVehicle.segment());
        assertEquals(0, transferredVehicle.position());
        assertTrue(transferredVehicle.velocity() > 0);
    }

    @Test
    void innerVehicleNearExitSlowsToMinimumAnticipationSpeedButDoesNotStop() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 5, 10, 0.0, 42);
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        Vehicle[][] ring = vehicleArray(simulation, "ring");
        // Outer cell at the mapped position is occupied, so the lane change is impossible this step.
        ring[Lane.OUTER.index()][0] = new Vehicle(9, 0, 2, Lane.OUTER, 0, 27, 0);
        ring[Lane.INNER.index()][0] = new Vehicle(1, 0, 1, Lane.INNER, 3, 8, 0);

        simulation.step();

        VehicleSnapshot snapshot = snapshotFor(simulation, 1);
        assertEquals(Lane.INNER, snapshot.lane());
        assertEquals(1, snapshot.velocity());
        assertEquals(1, snapshot.position());
    }

    @Test
    void innerVehicleNearExitMovesToOuterLaneWhenPossible() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 5, 10, 0.0, 42);
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        Vehicle[][] ring = vehicleArray(simulation, "ring");
        ring[Lane.INNER.index()][0] = new Vehicle(1, 0, 1, Lane.INNER, 2, 8, 0);

        simulation.step();

        assertEquals(Lane.OUTER, snapshotFor(simulation, 1).lane());
    }

    @Test
    void vehicleFarFromExitMovesToTheFasterLane() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 5, 5, 0.0, 42);
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        Vehicle[][] ring = vehicleArray(simulation, "ring");
        // Vehicle 1 is stuck right behind vehicle 2 in the inner lane; the outer lane is free.
        ring[Lane.INNER.index()][10] = new Vehicle(1, 0, 3, Lane.INNER, 0, 33, 0);
        ring[Lane.INNER.index()][11] = new Vehicle(2, 0, 3, Lane.INNER, 0, 22, 0);

        simulation.step();

        assertEquals(Lane.OUTER, snapshotFor(simulation, 1).lane());
    }

    @Test
    void enteringVehicleTakesOuterLaneNearItsExitAndInnerLaneOtherwise() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 3, 30, 0.0, 42);
        // Counterclockwise: from N, W is the right turn (25 cells), S is straight (50 cells).
        for (int destination : new int[] {3, 2}) {
            RoundaboutSimulation simulation = new RoundaboutSimulation(config);
            Vehicle[][] approaches = vehicleArray(simulation, "approaches");
            approaches[0][config.laneCellsTotal() - 1] = new Vehicle(1, 0, destination, Lane.OUTER, 1, 0, 0);

            simulation.step();

            VehicleSnapshot snapshot = snapshotFor(simulation, 1);
            assertEquals(SegmentType.RING, snapshot.segment());
            // Destination W (arm 3) is 25 outer cells away (<= n_ant = 30); S (arm 2) is 50 away.
            assertEquals(destination == 3 ? Lane.OUTER : Lane.INNER, snapshot.lane());
        }
    }

    @Test
    void ringHas100OuterCellsAnd25PerQuarterWithArmsAtQuarterPositions() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 5, 30, 0.0, 42);
        assertEquals(100, config.outerRingCells());
        assertEquals(83, config.innerRingCells()); // round(100 / 1.2)

        // A vehicle arriving from arm 2 (S) enters the outer lane at 50. Counterclockwise,
        // its right exit is arm 1 (E) at 75, i.e. 25 cells away, which is within n_ant = 30.
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        vehicleArray(simulation, "approaches")[2][config.laneCellsTotal() - 1] =
                new Vehicle(1, 2, 1, Lane.OUTER, 1, 0, 0);
        simulation.step();
        VehicleSnapshot snapshot = snapshotFor(simulation, 1);
        assertEquals(Lane.OUTER, snapshot.lane());
        assertEquals(50, snapshot.position());
    }

    @Test
    void rightTurnFromEveryArmIsOneQuarterLapCounterclockwise() throws ReflectiveOperationException {
        SimulationConfig config = new SimulationConfig(100, 1.2, 3, 25, 0.0, 42);
        for (int arm = 0; arm < 4; arm++) {
            int rightTurnDestination = (arm + 3) % 4;
            RoundaboutSimulation simulation = new RoundaboutSimulation(config);
            vehicleArray(simulation, "approaches")[arm][config.laneCellsTotal() - 1] =
                    new Vehicle(1, arm, rightTurnDestination, Lane.OUTER, 1, 0, 0);

            simulation.step();

            VehicleSnapshot snapshot = snapshotFor(simulation, 1);
            assertEquals(SegmentType.RING, snapshot.segment());
            assertEquals(Lane.OUTER, snapshot.lane());
            // N = 0, W = 25, S = 50, E = 75: arms advance counterclockwise.
            assertEquals(((4 - arm) % 4) * config.outerRingCells() / 4, snapshot.position());
        }
    }

    @Test
    void gridlockedSystemIsDetectedAsFrozenAndNeverChangesAgain() {
        SimulationConfig config = new SimulationConfig(100, 1.2, 5, 10, 0.4, 42);
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);

        int steps = 0;
        while (!simulation.isFrozen() && steps < 5000) {
            simulation.step();
            steps++;
        }
        assertTrue(simulation.isFrozen(), "A saturated ring should gridlock well before 5000 steps.");

        List<String> frozenState = positionsAndSpeeds(simulation);
        long spawned = simulation.getTotalSpawned();
        long completed = simulation.getTotalCompleted();
        for (int step = 0; step < 100; step++) {
            simulation.step();
            assertTrue(simulation.isFrozen());
        }
        assertEquals(frozenState, positionsAndSpeeds(simulation));
        assertEquals(spawned, simulation.getTotalSpawned());
        assertEquals(completed, simulation.getTotalCompleted());
        assertTrue(frozenState.stream().allMatch(entry -> entry.endsWith("v0")));
    }

    @Test
    void zeroSpeedVehiclesAreFrozenOnlyWhenNothingCanChangeAnymore() throws ReflectiveOperationException {
        // Speed 0 and no spawning: the single vehicle can never move.
        RoundaboutSimulation stuck = new RoundaboutSimulation(new SimulationConfig(100, 1.2, 0, 12, 0.0, 42));
        vehicleArray(stuck, "approaches")[0][0] = new Vehicle(1, 0, 1, Lane.OUTER, 0, 0, 0);
        stuck.step();
        assertTrue(stuck.isFrozen());

        // Same vehicle, but spawning is possible on free spawn cells: the system is not frozen.
        RoundaboutSimulation spawning = new RoundaboutSimulation(new SimulationConfig(100, 1.2, 0, 12, 0.5, 42));
        vehicleArray(spawning, "approaches")[0][0] = new Vehicle(1, 0, 1, Lane.OUTER, 0, 0, 0);
        spawning.step();
        assertFalse(spawning.isFrozen());
    }

    @Test
    void movingOrEmptyOrJustSpawnedSystemsAreNotFrozen() throws ReflectiveOperationException {
        RoundaboutSimulation moving = new RoundaboutSimulation(new SimulationConfig(100, 1.2, 3, 12, 0.0, 42));
        vehicleArray(moving, "approaches")[0][0] = new Vehicle(1, 0, 1, Lane.OUTER, 0, 0, 0);
        moving.step();
        assertFalse(moving.isFrozen());

        RoundaboutSimulation empty = new RoundaboutSimulation(new SimulationConfig(100, 1.2, 3, 12, 0.0, 42));
        empty.step();
        assertFalse(empty.isFrozen());

        // Vehicles spawned in this step have speed 0 but will move next step.
        RoundaboutSimulation fullSpawn = new RoundaboutSimulation(new SimulationConfig(100, 1.2, 3, 12, 1.0, 42));
        fullSpawn.step();
        assertFalse(fullSpawn.isFrozen());
    }

    private static List<String> positionsAndSpeeds(RoundaboutSimulation simulation) {
        return simulation.getVehicleSnapshots().stream()
                .map(snapshot -> snapshot.vehicleId() + ":" + snapshot.segment() + ":" + snapshot.arm() + ":"
                        + snapshot.lane() + ":" + snapshot.position() + ":v" + snapshot.velocity())
                .toList();
    }

    private static Vehicle[][] vehicleArray(RoundaboutSimulation simulation, String fieldName)
            throws ReflectiveOperationException {
        Field field = RoundaboutSimulation.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (Vehicle[][]) field.get(simulation);
    }

    private static VehicleSnapshot snapshotFor(RoundaboutSimulation simulation, long vehicleId) {
        return simulation.getVehicleSnapshots().stream()
                .filter(snapshot -> snapshot.vehicleId() == vehicleId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Vehicle " + vehicleId + " was not found."));
    }

    private record OccupiedCell(SegmentType segment, int arm, Lane lane, int position) {
    }
}
