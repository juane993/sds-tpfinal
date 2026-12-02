package model;

public record VehicleSnapshot(
        long step,
        long vehicleId,
        SegmentType segment,
        int arm,
        Lane lane,
        int position,
        int velocity,
        long distanceTravelledCells,
        int origin,
        int destination,
        boolean completed) {

    public VehicleSnapshot {
        if (step < 0 || vehicleId < 0 || position < 0 || velocity < 0 || distanceTravelledCells < 0) {
            throw new IllegalArgumentException(
                    "Snapshot time, vehicle id, position, velocity, and distance must be non-negative.");
        }
        if (segment == null || lane == null || origin < 0 || origin >= 4 || destination < 0 || destination >= 4) {
            throw new IllegalArgumentException("Snapshot segment, lane, origin, or destination is invalid.");
        }
        if (arm < -1 || arm >= 4 || (segment == SegmentType.RING) != (arm == -1)) {
            throw new IllegalArgumentException("Ring snapshots must have no arm; road snapshots need a valid arm.");
        }
        if (completed && segment != SegmentType.EXIT) {
            throw new IllegalArgumentException("Only exit snapshots can be completed.");
        }
    }
}
