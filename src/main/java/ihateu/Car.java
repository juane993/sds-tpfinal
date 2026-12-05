package ihateu;

public class Car {
    private int carId;
    private int x;
    private int y;
    private int speed;
    private final int maxSpeed;
    private final Car[][] carMatrix;

    private Pair exit;
    private Pair direction; //MaybeUnused

    private boolean isExitingRoundAbout = false;

    private final int originIndex;
    private final int destinationIndex;

    public Car(
            int carId,
            int x,
            int y,
            Pair exit,
            int originIndex,
            int destinationIndex,
            int maxSpeed,
            Car[][] carMatrix) {
        this.carId = carId;
        this.x = x;
        this.y = y;
        this.exit = exit;
        this.originIndex = originIndex;
        this.destinationIndex = destinationIndex;
        this.carMatrix = carMatrix;
        this.maxSpeed = maxSpeed;
        direction = new Pair(0,-1);
        speed = 1;
    }

    public void move() {

        switch (direction.y())
        {
            case -1:
                moveBeforeJoining();
                break;
            case 0:
                moveForwardInRoundAbout();
                break;
            case 1:
                moveForwardAfterRoundAbout();
        }
    }



    public void moveForwardInRoundAbout() {
        int nextSpeed = Math.min(Math.min(speed + 1, maxSpeed), gapAheadOnRing());
        int remainingToExit = Math.floorMod(exit.x() - x, Constants.roundAboutCells);

        if (remainingToExit <= nextSpeed) {
            if (isExitLaneFree()) {
                enterExitLane();
            } else {
                // The exit is reachable but its entrance is occupied: wait on the ring.
                speed = 0;
            }
            return;
        }

        speed = nextSpeed;
        if (speed == 0) {
            return;
        }

        carMatrix[y][x] = null;
        x = Math.floorMod(x + speed, Constants.roundAboutCells);
        carMatrix[y][x] = this;
    }






    /** Number of free cells ahead on the ring, stopping at the next car or after a full lap. */
    private int gapAheadOnRing() {
        for (int distance = 1; distance < Constants.roundAboutCells; distance++) {
            int position = Math.floorMod(x + distance, Constants.roundAboutCells);
            if (carMatrix[y][position] != null) {
                return distance - 1;
            }
        }
        return Constants.roundAboutCells - 1;
    }

    private boolean isExitLaneFree() {
        int exitY = Constants.roundAboutStartYCoordinate + 1;
        return carMatrix[exitY][exit.x()] == null;
    }

    private void enterExitLane() {
        isExitingRoundAbout = true;
        direction = new Pair(0, 1);
        speed = 1;
        carMatrix[y][x] = null;
        // Turn into the exit lane entrance; the car then advances one cell per step.
        x = exit.x();
        y = Constants.roundAboutStartYCoordinate + 1;
        carMatrix[y][x] = this;
    }

    //Just move upwards at speed 1, the simulator will kill it
    private void moveForwardAfterRoundAbout() {
        carMatrix[y][x] = null;
        y += 1;
        carMatrix[y][x] = this;
    }

    private void moveBeforeJoining() {

        if(y == Constants.roundAboutStartYCoordinate+1) {
            joinRoundAbout();
        }
        else if (carMatrix[y-1][x] == null)
        {
            carMatrix[y][x] = null;
            y-= speed; //speed = 1
            carMatrix[y][x] = this;
        }
    }

    public void joinRoundAbout(){
        //Check if there are cars in nearby spaces to join roundabout.
        //We asume cars will be going at max speed
        int ringY = Constants.roundAboutStartYCoordinate;
        int entryX = Math.floorMod(x + 1, Constants.roundAboutCells);
        boolean canJoin = carMatrix[ringY][entryX] == null;
        for (int i = 1; canJoin && i <= maxSpeed; i++) {
            if (carMatrix[ringY][Math.floorMod(x - i, Constants.roundAboutCells)] != null) {
                canJoin = false;
            }
        }
        if(canJoin) {
            carMatrix[y][x] = null;
            direction = new Pair(1,0);
            speed = 1;
            x = entryX;
            y = ringY;
            carMatrix[y][x] = this;
        }
    }


    public int getCarId() {
        return carId;
    }

    public void setCarId(int carId) {
        this.carId = carId;
    }

    public int getX() {
        return x;
    }

    public void setX(int x) {
        this.x = x;
    }

    public int getY() {
        return y;
    }

    public void setY(int y) {
        this.y = y;
    }

    public int getSpeed() {
        return speed;
    }

    public void setSpeed(int speed) {
        this.speed = speed;
    }

    public Pair getExit() {
        return exit;
    }

    public void setExit(Pair exit) {
        this.exit = exit;
    }

    public int getOriginIndex() {
        return originIndex;
    }

    public int getDestinationIndex() {
        return destinationIndex;
    }

    public CarPhase getPhase() {
        return switch (direction.y()) {
            case -1 -> CarPhase.APPROACH;
            case 0 -> CarPhase.RING;
            case 1 -> CarPhase.EXIT;
            default -> throw new IllegalStateException("Unknown car direction: " + direction.y());
        };
    }

    public boolean isExitingRoundAbout() {
        return isExitingRoundAbout;
    }

    public void setExitingRoundAbout(boolean exitingRoundAbout) {
        isExitingRoundAbout = exitingRoundAbout;
    }
}
