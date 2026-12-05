package ihateu;

import java.nio.file.Path;

/** Standalone runner for the isolated ihateu simulation. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        if (args.length < 3 || args.length > 5) {
            printUsage();
            System.exit(1);
        }

        try {
            float genProbability = Float.parseFloat(args[0]);
            int maxVelocity = Integer.parseInt(args[1]);
            int maxSteps = Integer.parseInt(args[2]);
            Path outputCsv = args.length >= 4
                    ? Path.of(args[3])
                    : Path.of("output", "ihateu-simulation.csv");
            long seed = args.length == 5 ? Long.parseLong(args[4]) : 42L;

            RoundAboutSimulation simulation = new RoundAboutSimulation.Builder()
                    .withGenProbability(genProbability)
                    .withMaxVel(maxVelocity)
                    .withMaxT(maxSteps)
                    .withOutputCsv(outputCsv)
                    .withSeed(seed)
                    .build();

            simulation.runSimulation();

            System.out.printf(
                    "Simulation finished: steps=%d spawned=%d completed=%d%nCSV written to %s%n",
                    simulation.getTimeStep(),
                    simulation.getTotalSpawned(),
                    simulation.getTotalCompleted(),
                    outputCsv.toAbsolutePath());
        } catch (NumberFormatException error) {
            System.err.println("Invalid numeric argument: " + error.getMessage());
            printUsage();
            System.exit(1);
        } catch (RuntimeException error) {
            System.err.println("Simulation failed: " + error.getMessage());
            error.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void printUsage() {
        System.err.println("Usage: java ihateu.Main <genProbability> <maxVel> <maxT> [outputCsv] [seed]");
        System.err.println("Example: java ihateu.Main 0.3 5 500 output/ihateu-simulation.csv 42");
    }
}
