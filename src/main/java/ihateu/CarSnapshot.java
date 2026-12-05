package ihateu;

/**
 * One recorded car position for one simulation step.
 *
 * <p>{@code x} is the ring cell while the car is on the ring, and the arm
 * column while it is on an approach or exit lane. {@code y} is the grid row.
 */
public record CarSnapshot(
        int step,
        int carId,
        int x,
        int y,
        int speed,
        CarPhase phase,
        int origin,
        int destination,
        boolean completed) {
}
