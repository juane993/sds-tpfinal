package ihateu;

import java.util.Optional;
import java.util.Random;

public class CarGenerator {
    private final Pair[] spawns = new Pair[4];
    private final Pair[] exits = new Pair[4];
    private final float genProbability;
    private final Random rand;
    private int carIdCounter = 0;

    public CarGenerator(float genProbability) {
        this(genProbability, new Random());
    }

    public CarGenerator(float genProbability, long seed) {
        this(genProbability, new Random(seed));
    }

    private CarGenerator(float genProbability, Random rand) {
        if (!Float.isFinite(genProbability) || genProbability < 0 || genProbability > 1) {
            throw new IllegalArgumentException("genProbability must be between 0 and 1.");
        }
        this.genProbability = genProbability;
        this.rand = rand;

        //TODO make varibable according to total cells if u want
        spawns[0] = new Pair(1, 5);
        spawns[1] = new Pair(26, 5);
        spawns[2] = new Pair(51, 5);
        spawns[3] = new Pair(76, 5);

        exits[0] = new Pair(0, 6);
        exits[1] = new Pair(25, 6);
        exits[2] = new Pair(50, 6);
        exits[3] = new Pair(75, 6);

    }

    public Pair getExit(int index){
        return exits[index];
    }

    public Pair[] getExits(){
        return exits;
    }




    public Optional<Car> spawnCar(int index,int maxSpeed, Car[][] matrix){
        Pair spawn = spawns[index];
        if(rand.nextFloat() < genProbability && matrix[spawn.y()][spawn.x()] == null){
            int exitIndex;
            do {
                exitIndex = rand.nextInt(spawns.length);
            } while (exitIndex == index);

            Pair exit = exits[exitIndex];
            return Optional.of(new Car(
                    carIdCounter++,
                    spawn.x(),
                    spawn.y(),
                    exit,
                    index,
                    exitIndex,
                    maxSpeed,
                    matrix));
        }
        return Optional.empty();
    }

}
