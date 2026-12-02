import java.io.IOException;
import java.nio.file.Path;

import config.SimulationConfig;
import model.Lane;
import output.CsvResultsWriter;
import simulation.RoundaboutSimulation;

public class Main {
    private static final SimulationConfig DEFAULT_CONFIG =
            new SimulationConfig(8, 100, 1.2, 3, 12, 0.2, 0.25, 42);
    private static final int DEFAULT_STEPS = 40;
    private static final Path DEFAULT_CSV_PATH = Path.of("output", "simulation-results.csv");

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            printUsage();
            return;
        }
        if (args.length != 0 && args.length != 9 && args.length != 10) {
            printUsage();
            throw new IllegalArgumentException("Expected either no arguments or nine or ten simulation parameters.");
        }

        SimulationConfig config = args.length == 0
                ? DEFAULT_CONFIG
                : new SimulationConfig(
                        Integer.parseInt(args[0]),
                        Integer.parseInt(args[1]),
                        Double.parseDouble(args[2]),
                        Integer.parseInt(args[3]),
                        Integer.parseInt(args[4]),
                        Double.parseDouble(args[5]),
                        Double.parseDouble(args[6]),
                        Long.parseLong(args[8]));
        int steps = args.length == 0 ? DEFAULT_STEPS : Integer.parseInt(args[7]);
        Path csvPath = args.length == 10 ? Path.of(args[9]) : DEFAULT_CSV_PATH;
        if (steps < 0) {
            throw new IllegalArgumentException("Number of steps must be non-negative.");
        }

        RoundaboutSimulation simulation = new RoundaboutSimulation(config);
        try (CsvResultsWriter csvWriter = new CsvResultsWriter(csvPath)) {
            writeState(simulation, csvWriter);
            for (int step = 0; step < steps; step++) {
                simulation.step();
                writeState(simulation, csvWriter);
            }
        }
        System.out.println("CSV results saved to " + csvPath.toAbsolutePath());
    }

    private static void writeState(RoundaboutSimulation simulation, CsvResultsWriter csvWriter) throws IOException {
        System.out.println(simulation.getState());
        csvWriter.writeSnapshot(simulation);
    }

    private static void printUsage() {
        System.out.println("Two-lane, four-arm Nagel-Schreckenberg roundabout simulation");
        System.out.println("Usage: java Main [laneCellsTotal ringCellsTotal outerRadiusRatio maxSpeed laneChangeThresholdCells brakeProbability spawnProbability steps seed [outputCsv]]");
        System.out.println("Defaults: 8 100 1.2 3 12 0.2 0.25 40 42");
        System.out.println("laneCellsTotal: cells in each inbound and outbound lane.");
        System.out.println("ringCellsTotal: total cells across both circular lanes.");
        System.out.println("outerRadiusRatio: outer circle radius divided by inner circle radius.");
        System.out.println("laneChangeThresholdCells: remaining ring cells before requesting an outer-lane change.");
        System.out.println("brakeProbability: chance a moving car randomly slows by one cell per step.");
        System.out.println("spawnProbability: chance of one spawn attempt on each arm per step.");
        System.out.println("outputCsv: optional file path; defaults to output/simulation-results.csv.");
    }
}
