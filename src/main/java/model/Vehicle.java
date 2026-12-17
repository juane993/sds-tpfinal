package model;

public record Vehicle(
        long id,
        int origin,
        int destination,
        Lane lane,
        int speed,
        int remainingToExit,
        // TODO: distance Travelled is an observable!!!
        long distanceTravelledCells) {
    public Vehicle {
        if (id < 0 || origin < 0 || origin >= 4 || destination < 0 || destination >= 4) {
            throw new IllegalArgumentException("Vehicle id and arm indexes are invalid.");
        }
        if (lane == null || speed < 0 || remainingToExit < 0 || distanceTravelledCells < 0) {
            throw new IllegalArgumentException("Vehicle lane and speed are invalid.");
        }
    }

    public Vehicle withSpeed(int newSpeed) {
        return new Vehicle(id, origin, destination, lane, newSpeed, remainingToExit, distanceTravelledCells);
    }

    public Vehicle afterRingMovement(int newSpeed) {
        return new Vehicle(
                id,
                origin,
                destination,
                lane,
                newSpeed,
                remainingToExit - newSpeed,
                distanceTravelledCells + newSpeed);
    }

    public Vehicle afterRoadMovement(int newSpeed) {
        return new Vehicle(
                id,
                origin,
                destination,
                lane,
                newSpeed,
                //TODO: shouldn't this be remainingToExit - newSpeed?
                remainingToExit,
                distanceTravelledCells + newSpeed);
    }

    public Vehicle inLane(Lane newLane, int newRemainingToExit) {
        return new Vehicle(
                id, origin, destination, newLane, speed, newRemainingToExit, distanceTravelledCells);
    }

    public Vehicle withRemainingToExit(int newRemainingToExit) {
        return new Vehicle(
                id, origin, destination, lane, speed, newRemainingToExit, distanceTravelledCells);
    }
}
