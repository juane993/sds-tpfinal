package config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public final class ExperimentConfig {
    public static final String MODE_SINGLE = "single";
    public static final String MODE_SWEEP = "sweep";

    public static final int DEFAULT_OUTER_RING_CELLS = 100;
    public static final double DEFAULT_OUTER_RADIUS_RATIO = 1.2;
    public static final int DEFAULT_MAXIMUM_SPEED = 5;
    public static final int DEFAULT_LANE_CHANGE_THRESHOLD_CELLS = 12;
    public static final double DEFAULT_SPAWN_PROBABILITY = 0.25;
    public static final int DEFAULT_MINIMUM_ANTICIPATION_SPEED = SimulationConfig.DEFAULT_MINIMUM_ANTICIPATION_SPEED;
    public static final long DEFAULT_SEED = 42L;
    public static final int DEFAULT_REPETITIONS = 1;
    public static final int DEFAULT_STEPS = 4000;
    public static final Path DEFAULT_SINGLE_OUTPUT = Path.of("output", "simulation-results.csv");
    public static final Path DEFAULT_SWEEP_OUTPUT = Path.of("output", "simulation-experiments.csv");

    private static final Set<String> ROOT_KEYS = Set.of(
            "mode", "outputCsv", "steps", "seed", "repetitions", "fixed", "sweep");
    private static final Set<String> PARAMETER_KEYS = Set.of(
            "outerRingCells",
            "outerRadiusRatio",
            "maximumSpeed",
            "laneChangeThresholdCells",
            "spawnProbability",
            "minimumAnticipationSpeed");
    private static final Set<String> RANGE_KEYS = Set.of("min", "max", "step");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final String mode;
    private final Path outputCsv;
    private final int steps;
    private final long seed;
    private final boolean randomSeed;
    private final int repetitions;
    private final int outerRingCells;
    private final double outerRadiusRatio;
    private final int maximumSpeed;
    private final int laneChangeThresholdCells;
    private final double spawnProbability;
    private final int minimumAnticipationSpeed;
    private final DoubleRange spawnProbabilityRange;
    private final IntRange maximumSpeedRange;
    private final IntRange laneChangeThresholdRange;
    private final IntRange minimumAnticipationSpeedRange;

    private ExperimentConfig(
            String mode,
            Path outputCsv,
            int steps,
            long seed,
            boolean randomSeed,
            int repetitions,
            int outerRingCells,
            double outerRadiusRatio,
            int maximumSpeed,
            int laneChangeThresholdCells,
            double spawnProbability,
            int minimumAnticipationSpeed,
            DoubleRange spawnProbabilityRange,
            IntRange maximumSpeedRange,
            IntRange laneChangeThresholdRange,
            IntRange minimumAnticipationSpeedRange) {
        this.mode = mode;
        this.outputCsv = outputCsv;
        this.steps = steps;
        this.seed = seed;
        this.randomSeed = randomSeed;
        this.repetitions = repetitions;
        this.outerRingCells = outerRingCells;
        this.outerRadiusRatio = outerRadiusRatio;
        this.maximumSpeed = maximumSpeed;
        this.laneChangeThresholdCells = laneChangeThresholdCells;
        this.spawnProbability = spawnProbability;
        this.minimumAnticipationSpeed = minimumAnticipationSpeed;
        this.spawnProbabilityRange = spawnProbabilityRange;
        this.maximumSpeedRange = maximumSpeedRange;
        this.laneChangeThresholdRange = laneChangeThresholdRange;
        this.minimumAnticipationSpeedRange = minimumAnticipationSpeedRange;
    }

    public static ExperimentConfig load(Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Config path is required.");
        }
        String json = Files.readString(path, StandardCharsets.UTF_8);
        JsonElement rootElement;
        try {
            rootElement = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Invalid JSON config: " + e.getMessage(), e);
        }
        if (!rootElement.isJsonObject()) {
            throw new IllegalArgumentException("Config root must be a JSON object.");
        }
        JsonObject root = rootElement.getAsJsonObject();
        rejectUnknownKeys(root, ROOT_KEYS, "config");

        JsonObject fixed = getObject(root, "fixed");
        JsonObject sweep = getObject(root, "sweep");
        rejectUnknownKeys(fixed, PARAMETER_KEYS, "fixed");
        rejectUnknownKeys(sweep, PARAMETER_KEYS, "sweep");

        Set<String> duplicates = new LinkedHashSet<>(fixed.keySet());
        duplicates.retainAll(sweep.keySet());
        if (!duplicates.isEmpty()) {
            throw new IllegalArgumentException("Parameters cannot be defined in both fixed and sweep: " + duplicates);
        }

        int outerRingCells = readInt("outerRingCells", fixed, sweep, DEFAULT_OUTER_RING_CELLS);
        double outerRadiusRatio = readDouble("outerRadiusRatio", fixed, sweep, DEFAULT_OUTER_RADIUS_RATIO);
        int maximumSpeed = readInt("maximumSpeed", fixed, sweep, DEFAULT_MAXIMUM_SPEED);
        int laneChangeThresholdCells = readInt("laneChangeThresholdCells", fixed, sweep, DEFAULT_LANE_CHANGE_THRESHOLD_CELLS);
        double spawnProbability = readDouble("spawnProbability", fixed, sweep, DEFAULT_SPAWN_PROBABILITY);
        int minimumAnticipationSpeed = readInt(
                "minimumAnticipationSpeed", fixed, sweep, DEFAULT_MINIMUM_ANTICIPATION_SPEED);
        SeedSetting seedSetting = readSeed(root);
        long seed = seedSetting.value();
        boolean randomSeed = seedSetting.random();
        int steps = readInt(root, "steps", DEFAULT_STEPS);
        int repetitions = readInt(root, "repetitions", DEFAULT_REPETITIONS);
        if (steps < 0) {
            throw new IllegalArgumentException("steps must be non-negative.");
        }
        if (repetitions < 1) {
            throw new IllegalArgumentException("repetitions must be at least 1.");
        }

        DoubleRange spawnProbabilityRange = readDoubleRange("spawnProbability", sweep);
        IntRange maximumSpeedRange = readIntRange("maximumSpeed", sweep);
        IntRange laneChangeThresholdRange = readIntRange("laneChangeThresholdCells", sweep);
        IntRange minimumAnticipationSpeedRange = readIntRange("minimumAnticipationSpeed", sweep);

        boolean hasSweepRanges = spawnProbabilityRange != null || maximumSpeedRange != null
                || laneChangeThresholdRange != null || minimumAnticipationSpeedRange != null;
        String mode = readMode(root, hasSweepRanges);
        if (MODE_SINGLE.equals(mode) && repetitions > 1) {
            throw new IllegalArgumentException("repetitions greater than 1 is only supported in sweep mode.");
        }
        Path defaultOutput = MODE_SWEEP.equals(mode) ? DEFAULT_SWEEP_OUTPUT : DEFAULT_SINGLE_OUTPUT;
        Path outputCsv = readPath(root, "outputCsv", defaultOutput);

        // Validate fixed/base values eagerly.
        new SimulationConfig(
                outerRingCells,
                outerRadiusRatio,
                maximumSpeed,
                laneChangeThresholdCells,
                spawnProbability,
                seed,
                minimumAnticipationSpeed);

        // Validate potential ranges against geometry/base constraints.
        if (maximumSpeedRange != null && maximumSpeedRange.max() >= Math.min(
                SimulationConfig.calculateInnerRingCells(outerRingCells, outerRadiusRatio), outerRingCells)) {
            throw new IllegalArgumentException("Maximum speed range must be smaller than each ring lane.");
        }
        if (minimumAnticipationSpeedRange != null && minimumAnticipationSpeedRange.min() < 1) {
            throw new IllegalArgumentException("minimumAnticipationSpeed range min must be at least 1.");
        }

        return new ExperimentConfig(
                mode,
                outputCsv,
                steps,
                seed,
                randomSeed,
                repetitions,
                outerRingCells,
                outerRadiusRatio,
                maximumSpeed,
                laneChangeThresholdCells,
                spawnProbability,
                minimumAnticipationSpeed,
                spawnProbabilityRange,
                maximumSpeedRange,
                laneChangeThresholdRange,
                minimumAnticipationSpeedRange);
    }

    public SimulationConfig toSimulationConfig() {
        long runSeed = randomSeed ? java.util.concurrent.ThreadLocalRandom.current().nextLong() : seed;
        return toSimulationConfig(runSeed);
    }

    public SimulationConfig toSimulationConfig(long runSeed) {
        return new SimulationConfig(
                outerRingCells,
                outerRadiusRatio,
                maximumSpeed,
                laneChangeThresholdCells,
                spawnProbability,
                runSeed,
                minimumAnticipationSpeed);
    }

    public SimulationConfig baseConfig() {
        return toSimulationConfig();
    }

    public boolean hasSweepRanges() {
        return spawnProbabilityRange != null || maximumSpeedRange != null
                || laneChangeThresholdRange != null || minimumAnticipationSpeedRange != null;
    }

    public String mode() {
        return mode;
    }

    public Path outputCsv() {
        return outputCsv;
    }

    public int steps() {
        return steps;
    }

    public long seed() {
        return seed;
    }

    public boolean randomSeed() {
        return randomSeed;
    }

    public int repetitions() {
        return repetitions;
    }

    public DoubleRange spawnProbabilityRangeOrFixed() {
        return spawnProbabilityRange != null ? spawnProbabilityRange : DoubleRange.fixed(spawnProbability);
    }

    public IntRange maximumSpeedRangeOrFixed() {
        return maximumSpeedRange != null ? maximumSpeedRange : IntRange.fixed(maximumSpeed);
    }

    public IntRange laneChangeThresholdRangeOrFixed() {
        return laneChangeThresholdRange != null ? laneChangeThresholdRange : IntRange.fixed(laneChangeThresholdCells);
    }

    public IntRange minimumAnticipationSpeedRangeOrFixed() {
        return minimumAnticipationSpeedRange != null
                ? minimumAnticipationSpeedRange
                : IntRange.fixed(minimumAnticipationSpeed);
    }

    public String toJsonSummary() {
        return GSON.toJson(this);
    }

    private static String readMode(JsonObject root, boolean hasSweepRanges) {
        String mode = hasSweepRanges ? MODE_SWEEP : MODE_SINGLE;
        if (root.has("mode")) {
            mode = requireString(root, "mode").trim().toLowerCase(Locale.ROOT);
        }
        if (!MODE_SINGLE.equals(mode) && !MODE_SWEEP.equals(mode)) {
            throw new IllegalArgumentException("mode must be 'single' or 'sweep'.");
        }
        return mode;
    }

    private static JsonObject getObject(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) {
            return new JsonObject();
        }
        JsonElement element = root.get(key);
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(key + " must be a JSON object.");
        }
        return element.getAsJsonObject();
    }

    private static void rejectUnknownKeys(JsonObject object, Set<String> allowed, String context) {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException("Unknown key in " + context + ": " + key);
            }
        }
    }

    private static int readInt(String key, JsonObject fixed, JsonObject sweep, int defaultValue) {
        if (sweep.has(key) && sweep.get(key).isJsonObject()) {
            if (fixed.has(key)) {
                return readInt(fixed, key, defaultValue);
            }
            return defaultValue;
        }
        if (fixed.has(key)) {
            return readInt(fixed, key, defaultValue);
        }
        if (sweep.has(key)) {
            return readInt(sweep, key, defaultValue);
        }
        return defaultValue;
    }

    private static double readDouble(String key, JsonObject fixed, JsonObject sweep, double defaultValue) {
        if (sweep.has(key) && sweep.get(key).isJsonObject()) {
            if (fixed.has(key)) {
                return readDouble(fixed, key, defaultValue);
            }
            return defaultValue;
        }
        if (fixed.has(key)) {
            return readDouble(fixed, key, defaultValue);
        }
        if (sweep.has(key)) {
            return readDouble(sweep, key, defaultValue);
        }
        return defaultValue;
    }

    private static int readInt(JsonObject object, String key, int defaultValue) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return defaultValue;
        }
        JsonElement element = object.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(key + " must be a number.");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.rint(value) != value) {
            throw new IllegalArgumentException(key + " must be an integer.");
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(key + " is out of integer range.");
        }
        return (int) value;
    }

    private static long readLong(JsonObject object, String key, long defaultValue) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return defaultValue;
        }
        JsonElement element = object.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(key + " must be a number.");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.rint(value) != value) {
            throw new IllegalArgumentException(key + " must be an integer.");
        }
        return (long) value;
    }

    private static SeedSetting readSeed(JsonObject object) {
        if (!object.has("seed")) {
            return new SeedSetting(DEFAULT_SEED, false);
        }
        if (object.get("seed").isJsonNull()) {
            return new SeedSetting(0L, true);
        }
        JsonElement element = object.get("seed");
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString().trim().toLowerCase(Locale.ROOT);
            if ("random".equals(value)) {
                return new SeedSetting(0L, true);
            }
            throw new IllegalArgumentException("seed must be an integer, null, or \"random\".");
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("seed must be an integer, null, or \"random\".");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.rint(value) != value) {
            throw new IllegalArgumentException("seed must be an integer, null, or \"random\".");
        }
        return new SeedSetting((long) value, false);
    }

    private record SeedSetting(long value, boolean random) {
    }

    private static double readDouble(JsonObject object, String key, double defaultValue) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return defaultValue;
        }
        JsonElement element = object.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(key + " must be a number.");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be finite.");
        }
        return value;
    }

    private static String requireString(JsonObject object, String key) {
        if (!object.has(key) || object.get(key).isJsonNull() || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(key + " must be a string.");
        }
        return object.get(key).getAsString();
    }

    private static Path readPath(JsonObject object, String key, Path defaultValue) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return defaultValue;
        }
        String value = requireString(object, key).trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(key + " must not be empty.");
        }
        return Path.of(value);
    }

    private static IntRange readIntRange(String key, JsonObject sweep) {
        if (!sweep.has(key) || sweep.get(key).isJsonNull()) {
            return null;
        }
        JsonElement element = sweep.get(key);
        if (!element.isJsonObject()) {
            return null; // scalar fixed value
        }
        JsonObject object = element.getAsJsonObject();
        rejectUnknownKeys(object, RANGE_KEYS, "sweep." + key);
        if (!object.has("min") || !object.has("max")) {
            throw new IllegalArgumentException("sweep." + key + " range must define min and max.");
        }
        int min = readInt(object, "min", 0);
        int max = readInt(object, "max", 0);
        int step = readInt(object, "step", 1);
        return new IntRange(min, max, step);
    }

    private static DoubleRange readDoubleRange(String key, JsonObject sweep) {
        if (!sweep.has(key) || sweep.get(key).isJsonNull()) {
            return null;
        }
        JsonElement element = sweep.get(key);
        if (!element.isJsonObject()) {
            return null; // scalar fixed value
        }
        JsonObject object = element.getAsJsonObject();
        rejectUnknownKeys(object, RANGE_KEYS, "sweep." + key);
        if (!object.has("min") || !object.has("max") || !object.has("step")) {
            throw new IllegalArgumentException("sweep." + key + " range must define min, max, and step.");
        }
        double min = readDouble(object, "min", 0);
        double max = readDouble(object, "max", 0);
        double step = readDouble(object, "step", 1);
        return new DoubleRange(min, max, step);
    }

    public record IntRange(int min, int max, int step) {
        public IntRange {
            if (min > max || step < 1) {
                throw new IllegalArgumentException("Integer range must be ordered and have a positive step.");
            }
            if (((long) max - min) % step != 0) {
                throw new IllegalArgumentException("Integer range must be evenly divisible by its step.");
            }
        }

        public static IntRange fixed(int value) {
            return new IntRange(value, value, 1);
        }
    }

    public record DoubleRange(double min, double max, double step) {
        public DoubleRange {
            if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(step) || min > max || step <= 0) {
                throw new IllegalArgumentException("Double range must be finite, ordered, and have a positive step.");
            }
            java.math.BigDecimal span = java.math.BigDecimal.valueOf(max).subtract(java.math.BigDecimal.valueOf(min));
            if (span.remainder(java.math.BigDecimal.valueOf(step)).compareTo(java.math.BigDecimal.ZERO) != 0) {
                throw new IllegalArgumentException("Double range must be evenly divisible by its step.");
            }
        }

        public static DoubleRange fixed(double value) {
            return new DoubleRange(value, value, 1.0);
        }
    }

    // Visible for validation from config loader.
    public static int calculateInnerRingCells(int outerCells, double radiusRatio) {
        return (int) Math.round(outerCells / radiusRatio);
    }
}
