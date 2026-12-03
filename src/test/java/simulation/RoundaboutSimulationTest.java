package simulation;

import config.SimulationConfig;
import model.Lane;
import model.SegmentType;
import model.Vehicle;
import model.VehicleSnapshot;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundaboutSimulationTest {
    @Test
    void seededSimulationIsDeterministicAndPreservesTrafficInvariants() {
        SimulationConfig config = new SimulationConfig(8, 100, 1.2, 3, 12, 0.8, 42);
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
        SimulationConfig config = new SimulationConfig(4, 100, 1.2, 3, 12, 0.0, 42);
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
        assertEquals(1, innerCirculator.position());
        assertTrue(innerCirculator.velocity() > 0);

        simulation.step();

        VehicleSnapshot transferredVehicle = snapshotFor(simulation, 1);
        assertEquals(SegmentType.EXIT, transferredVehicle.segment());
        assertEquals(0, transferredVehicle.position());
        assertTrue(transferredVehicle.velocity() > 0);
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
