import java.io.IOException;
import java.nio.file.Path;

import config.ExperimentConfig;
import config.SimulationConfig;
import output.CsvResultsWriter;
import simulation.RoundaboutSimulation;
import simulation.SimulationExperimentRunner;

public class Main {
    private static final SimulationConfig DEFAULT_CONFIG =
            new SimulationConfig(100, 1.2, 5, 12, 0.25, 42);
    private static final int DEFAULT_STEPS = 4000;
    private static final Path DEFAULT_CSV_PATH = Path.of("output", "simulation-results.csv");
    private static final Path DEFAULT_EXPERIMENT_CSV_PATH = Path.of("output", "simulation-experiments.csv");

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            printUsage();
            return;
        }
        if (hasConfigArg(args)) {
            runWithConfig(args);
            return;
        }
        if (args.length > 0 && args[0].equals("--sweep")) {
            runSweep(args);
            return;
        }
        if (args.length != 0 && args.length != 7 && args.length != 8) {
            printUsage();
            throw new IllegalArgumentException("Expected either no arguments or seven or eight simulation parameters.");
        }

        SimulationConfig config = args.length == 0
                ? DEFAULT_CONFIG
                : new SimulationConfig(
                        Integer.parseInt(args[0]),
                        Double.parseDouble(args[1]),
                        Integer.parseInt(args[2]),
                        Integer.parseInt(args[3]),
                        Double.parseDouble(args[4]),
                        Long.parseLong(args[6]));
        int steps = args.length == 0 ? DEFAULT_STEPS : Integer.parseInt(args[5]);
        Path csvPath = args.length == 8 ? Path.of(args[7]) : DEFAULT_CSV_PATH;
        runSingle(config, steps, csvPath);
    }

    private static boolean hasConfigArg(String[] args) {
        for (String arg : args) {
            if ("--config".equals(arg) || arg.startsWith("--config=")) {
                return true;
            }
        }
        return false;
    }

    private static void runWithConfig(String[] args) throws IOException {
        Path configPath = null;
        boolean forceSweep = false;
        boolean forceSingle = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--config".equals(arg)) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--config requires a file path.");
                }
                configPath = Path.of(args[++i]);
            } else if (arg.startsWith("--config=")) {
                configPath = Path.of(arg.substring("--config=".length()));
            } else if ("--sweep".equals(arg)) {
                forceSweep = true;
            } else if ("--single".equals(arg)) {
                forceSingle = true;
            } else {
                printUsage();
                throw new IllegalArgumentException("Unknown argument for config mode: " + arg);
            }
        }
        if (configPath == null) {
            throw new IllegalArgumentException("Missing --config <path> argument.");
        }
        if (forceSweep && forceSingle) {
            throw new IllegalArgumentException("Choose only one of --sweep or --single.");
        }

        ExperimentConfig config = ExperimentConfig.load(configPath);
        boolean sweep = forceSweep || (!forceSingle && ExperimentConfig.MODE_SWEEP.equals(config.mode()));
        if (sweep) {
            long runCount = new SimulationExperimentRunner().run(config);
            String repetitions = config.repetitions() > 1
                    ? " (" + config.repetitions() + " repetitions per configuration)"
                    : "";
            System.out.println("Completed " + runCount + " experiment runs" + repetitions + ".");
            System.out.println("CSV results saved to " + config.outputCsv().toAbsolutePath());
        } else {
            SimulationConfig simulationConfig = config.randomSeed()
                    ? config.toSimulationConfig(new java.security.SecureRandom().nextLong())
                    : config.toSimulationConfig();
            runSingle(simulationConfig, config.steps(), config.outputCsv());
        }
    }

    private static void runSingle(SimulationConfig config, int steps, Path csvPath) throws IOException {
        if (steps < 0) {
            throw new IllegalArgumentException("Number of steps must be non-negative.");
        }
        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        try (CsvResultsWriter csvWriter = new CsvResultsWriter(csvPath)) {
            writeState(simulation, csvWriter);
            for (int step = 0; step < steps; step++) {
                simulation.step();
                writeState(simulation, csvWriter);
                if (simulation.isFrozen()) {
                    System.out.println("System completely frozen at step " + simulation.getTimeStep()
                            + "; stopping early (requested " + steps + " steps).");
                    break;
                }
            }
        }
        System.out.println("CSV results saved to " + csvPath.toAbsolutePath());
    }

    private static void writeState(RoundaboutSimulation simulation, CsvResultsWriter csvWriter) throws IOException {
        System.out.println(simulation.getState());
        csvWriter.writeSnapshot(simulation);
    }

    private static void runSweep(String[] args) throws IOException {
        boolean legacySweepArguments = args.length == 10 || args.length == 11;
        boolean steppedSweepArguments = args.length == 12 || args.length == 13;
        if (args.length != 1 && !legacySweepArguments && !steppedSweepArguments) {
            printUsage();
            throw new IllegalArgumentException(
                    "Sweep mode expects no parameters, nine or ten legacy values, or eleven or twelve step-aware values.");
        }

        double probabilityMinimum = args.length == 1 ? 0.10 : Double.parseDouble(args[1]);
        double probabilityMaximum = args.length == 1 ? 0.20 : Double.parseDouble(args[2]);
        double probabilityStep = args.length == 1 ? 0.01 : Double.parseDouble(args[3]);
        int maximumSpeedMinimum = args.length == 1 ? 1 : Integer.parseInt(args[4]);
        int maximumSpeedMaximum = args.length == 1 ? 10 : Integer.parseInt(args[5]);
        int maximumSpeedStep = args.length == 1 || legacySweepArguments ? 1 : Integer.parseInt(args[6]);
        int thresholdMinimum = args.length == 1
                ? 1
                : Integer.parseInt(args[legacySweepArguments ? 6 : 7]);
        int thresholdMaximum = args.length == 1
                ? 25
                : Integer.parseInt(args[legacySweepArguments ? 7 : 8]);
        int thresholdStep = args.length == 1 || legacySweepArguments ? 1 : Integer.parseInt(args[9]);
        int steps = args.length == 1
                ? DEFAULT_STEPS
                : Integer.parseInt(args[legacySweepArguments ? 8 : 10]);
        long seed = args.length == 1
                ? DEFAULT_CONFIG.seed()
                : Long.parseLong(args[legacySweepArguments ? 9 : 11]);
        boolean hasOutputPath = legacySweepArguments ? args.length == 11 : args.length == 13;
        Path csvPath = hasOutputPath
                ? Path.of(args[args.length - 1])
                : DEFAULT_EXPERIMENT_CSV_PATH;

        long runCount = new SimulationExperimentRunner().run(
                DEFAULT_CONFIG,
                probabilityMinimum,
                probabilityMaximum,
                probabilityStep,
                maximumSpeedMinimum,
                maximumSpeedMaximum,
                maximumSpeedStep,
                thresholdMinimum,
                thresholdMaximum,
                thresholdStep,
                steps,
                seed,
                csvPath);
        System.out.println("Completed " + runCount + " experiment runs.");
        System.out.println("CSV results saved to " + csvPath.toAbsolutePath());
    }

    private static void printUsage() {
        System.out.println("Two-lane, four-arm roundabout traffic simulation");
        System.out.println("Usage: java Main [outerRingCells outerRadiusRatio maxSpeed laneChangeThresholdCells spawnProbability steps seed [outputCsv]]");
        System.out.println("Defaults: 100 1.2 5 12 0.25 4000 42");
        System.out.println("Config: java Main [--sweep|--single] --config <path.json>");
        System.out.println("Sweep: java Main --sweep [spawnMin spawnMax spawnStep maxSpeedMin maxSpeedMax maxSpeedStep thresholdMin thresholdMax thresholdStep steps seed [outputCsv]]");
        System.out.println("Sweep defaults: 0.10 0.20 0.01 1 10 1 1 25 1 4000 42");
        System.out.println("Config JSON supports fixed/sweep parameters (missing values use defaults), including minimumAnticipationSpeed.");
        System.out.println("Config JSON supports repetitions (default 1) and seed as an integer or \"random\" (fresh seed per run).");
    }
}
