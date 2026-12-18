# Roundabout traffic simulation

This project simulates traffic on a four-arm roundabout with right-hand traffic.
Vehicles circulate counterclockwise (N -> W -> S -> E), so the outer ring lane is
the right-hand exit lane and the inner ring lane is the faster overtaking lane.
Each arm has one inbound approach lane and one outbound exit lane. The roundabout
itself has two circular lanes: inner and outer. Vehicles are tracked through the
approach, ring, and exit segments and written to a per-step CSV file.

## Run

The Java sources target Java 25. From the project root:

```powershell
mvn package
java -cp target\classes Main
```

Each approach and exit lane is fixed at 8 cells. The default run uses 100 cells
in the outer ring lane (25 per quarter; the inner lane then has 83), maximum speed
5, 4000 steps, and seed 42. It writes `output\simulation-results.csv`.

The optional arguments are:

```text
outerRingCells outerRadiusRatio maxSpeed laneChangeThresholdCells spawnProbability steps seed [outputCsv]
```

For example:

```powershell
java -cp target\classes Main 100 1.2 5 12 0.25 4000 42 output\simulation-results.csv
```

## Parameter sweep

Run every combination of generation probability, maximum speed, and lane-change
anticipation threshold:

```powershell
java -cp target\classes Main --sweep
```

By default this runs spawn probabilities from `0.10` through `0.20` in `0.01`
increments, maximum speeds from `1` through `10`, and anticipation thresholds
from `1` through `25` cells (one quarter of the outer lane). This produces 2,750
runs, each using at most 4000 steps and seed 42. Every step of every run is
logged, so a default sweep produces a very large CSV; pass a smaller `steps` or
narrower ranges for exploratory sweeps. Approach and exit lanes stay fixed at 8
cells for every run, and the sweep uses the same ring geometry as a single run.

Choosing the ranges for the 25-cells-per-quarter geometry:

- `maximumSpeed` up to 10 keeps a vehicle below half a quarter (12.5 cells) per
  step, so it cannot jump over a whole arm segment in one step. The classic
  NaSch value 5 is the single-run default.
- `n_ant` thresholds shorter than `maximumSpeed` are supported but mostly measure
  how often vehicles skip over their exit window (`V_min_ant` only starts to apply
  once the vehicle is inside the window). Thresholds of the inner lap length
  (83 cells) or more are equivalent: every inner vehicle is then always "near its
  exit", so there is nothing to gain from sweeping past that.
- The stationary regime needs thousands of steps (the default is 4000); very short
  runs only show the transient.

The ranges and run settings can be supplied explicitly:

```text
java Main --sweep spawnMin spawnMax spawnStep maxSpeedMin maxSpeedMax maxSpeedStep thresholdMin thresholdMax thresholdStep steps seed [outputCsv]
```

For example, `java Main --sweep 0.10 0.20 0.01 5 9 2 1 99 2 40 42 output\experiments.csv`.
Each parameter range must be evenly divisible by its step, and all steps must
be positive. Maximum-speed and anticipation steps default to `1` in the
standard sweep; the earlier custom syntax without those two step arguments is
still accepted and uses `1` for each. Sweep results are written to
`output\simulation-experiments.csv` by default. They include a summary row for
every combination (including runs with no spawned cars) plus vehicle snapshot
rows; the first columns identify the run and its parameters.

### JSON experiment config

Sweeps can also be described in a JSON file:

```json
{
  "mode": "sweep",
  "outputCsv": "output/simulation-experiments.csv",
  "steps": 4000,
  "seed": 42,
  "repetitions": 10,
  "sweep": {
    "spawnProbability": { "min": 0.10, "max": 0.40, "step": 0.10 },
    "maximumSpeed": { "min": 5, "max": 10, "step": 1 },
    "laneChangeThresholdCells": { "min": 1, "max": 101, "step": 10 }
  }
}
```

Run it with:

```powershell
java -cp target\classes Main --sweep --config config\experiment.json
```

`repetitions` defaults to `1` and runs every sweep combination that many times.
Set `seed` to an integer for reproducible paired runs: repetition `r` uses
`seed + (r - 1)`, so all configurations share the same seed set. Set
`"seed": "random"` (or `null`) to draw a fresh random seed for every run.
Repetitions are only supported in sweep mode.

Each run gets a unique `runId`; all repetitions of the same parameter
combination share a `configurationId`. The sweep CSV ends with three extra
columns, filled only on summary rows:

- `configurationId`: parameter-combination index
- `repetition`: repetition number, starting at `1`
- `seed`: actual seed used by that repetition

Snapshot rows leave those columns empty and are linked to their metadata
through `runId`.

To create the HTML and MP4 animation, install the Python dependencies and run:

```powershell
python -m pip install -r requirements.txt
python scripts\animate_simulation.py output\simulation-results.csv --outer-ring-cells 100 --outer-radius-ratio 1.2
```

The animation defaults to `output\roundabout-animation.html` and
`output\roundabout-animation.mp4`. By default it renders one discrete frame per
CSV step. Three options control smoothness and playback speed:

- `--frames-per-step N` renders `N` frames per CSV step (default `1`). Values above
  `1` insert interpolated frames between consecutive snapshots. Ring wrap-around,
  lane changes, approach/exit transfers, and completed trips are interpolated;
  vehicles that spawn appear on their actual CSV step.
- `--slowdown N` repeats every rendered frame `N` times (default `1`), slowing both
  the HTML and MP4 output without changing the underlying simulation data.
- `--interval-ms MS` sets the delay between rendered frames (default `150` ms).
- `--no-html` skips HTML generation and writes only the MP4. This is useful for
  long animations because the self-contained HTML embeds every frame and can
  become very large; `--output` is ignored when this flag is used.

For example, this renders four interpolated frames per step and plays each frame
twice, so every simulation step lasts eight rendered frames:

```powershell
python scripts\animate_simulation.py output\simulation-results.csv --outer-ring-cells 100 --outer-radius-ratio 1.2 --frames-per-step 4 --slowdown 2
```

Large `--frames-per-step` or `--slowdown` values increase rendering time and
output length substantially.

To plot active vehicles over time as points, and completed trips by timestep
and by total distance travelled, run:

```powershell
python scripts\plot_active_vehicles.py output\simulation-results.csv
python scripts\plot_exit_statistics.py output\simulation-results.csv
```

These scripts save `output\active-vehicles-by-step.png`,
`output\completed-vehicles-by-step.png`, and
`output\exited-vehicle-distances.png` by default. The completed-trip charts
count only snapshots marked `completed=true`; the distance chart uses the
sum of the vehicle's recorded per-step velocities, grouped by vehicle ID.

The active-vehicle and exit-statistics scripts also accept the sweep CSV. They
keep each parameter combination separate and place one run per panel; they do
not combine counts across runs:

```powershell
python scripts\plot_active_vehicles.py output\simulation-experiments-vmax-anticipation-200.csv
python scripts\plot_exit_statistics.py output\simulation-experiments-vmax-anticipation-200.csv
```

The sweep plots use the same measures as the single-run plots: active vehicles
over time, completed vehicles by timestep, and distances of completed
vehicles. They save `output\sweep-active-vehicles-by-step.png`,
`output\sweep-completed-vehicles-by-step.png`, and
`output\sweep-exited-vehicle-distances.png` by default. The `--output`,
`--timeline-output`, and `--distance-output` options can select other paths.

To plot active vehicles (`N`) over time with one curve per run in a single
graph, choose the swept parameter with `--parameter`:

```powershell
python scripts\new\plot_cars_in_simulation.py output\simulation-experiments.csv --parameter spawnProbability
python scripts\new\plot_cars_in_simulation.py output\simulation-experiments.csv --parameter vmax
```

The parameter can be a column name or a short alias (`pgen`, `vmax`, `n_ant`,
`vmin`). The script saves `output\sweep-cars-in-simulation-<parameter>.png` by
default. For multi-dimensional sweeps, each curve label also includes the other
parameters that vary so the runs stay distinguishable.

To split a multi-dimensional sweep into one graph per parameter combination,
use `--curves` with the parameter that should be drawn as the curves. Every
other varying parameter creates a separate graph:

```powershell
python scripts\new\plot_cars_in_simulation.py output\simulation-experiments.csv --curves vmax
```

For the sweep above this produces one graph per `(spawnProbability, n_ant)`
combination, with one curve per `maximumSpeed` in each graph. Graphs are saved
to `output\cars-in-simulation\` by default, with names such as
`pgen-0.1_n_ant-1.png`. Use `--output-dir` to choose another folder,
`--facet-by` to restrict which parameters create separate graphs, and
`--share-y` to use the same Y range in every graph.

To plot the stationary mean number of active vehicles (`<N>`) against a swept
parameter, use `plot_mean_cars_vs_parameter.py`. Each configuration becomes one
point: the mean across repetitions of the per-run time average of `N(t)`,
counting only steps strictly greater than `--warmup` (800 by default). Steps
without vehicle rows count as `N(t) = 0`. Runs that freeze at or before the
warmup are included by carrying their final active count forward to the largest
summary step in the CSV. Error bars show ±1 sample SD of the per-run stationary
means (no bar when only one repetition is usable).

```powershell
python scripts\new\plot_mean_cars_vs_parameter.py output_new\simulation-experiments-iter.csv --parameter pgen --curves vmax --facet-by n_ant --warmup 800
```

This draws one graph per `n_ant` value, one curve per `vmax`, and one point per
`pgen`. Graphs are saved to `output\mean-cars-vs-pgen\` by default, with names
such as `n_ant-21.png`. Use `--output` for a single graph, `--output-dir` to
choose the folder, and `--share-y` for a common Y range. Repetition metadata
(`configurationId` and `repetition`) is used to average repetitions with equal
weight; older CSVs without those columns are still supported by grouping runs
whose parameters match.

To study the traveled distance `LR`, use `plot_lr_frequency_polygon.py`. It
builds a frequency polygon per parameter value, in the same faceted style as
`plot_cars_in_simulation.py`. For each run, `Ne` is the number of completed
vehicles with `step > warmup` and `LR < --lr-max`, and `Nu` is the number of
vehicles still active at the end of the run
(`totalSpawned - totalCompleted`). `LR` values are calculated by summing each
completed vehicle's recorded per-step velocities across its trajectory. They are
binned (20 cells by default, `--bin-size`) only up to `--lr-max` (300 cells by
default, rounded up to a whole bin). Completions at or above that cap are
excluded from the graph and from the denominator; their count is reported on
the console. Regular LR bins are normalized as `count / (Ne + Nu)`, and the
final categorical bin on the right shows `Nu / (Ne + Nu)`, so configurations
that get stuck are displayed instead of skipped. The resulting fractions are
averaged bin-by-bin across repetitions with equal weight; error bars on the LR
bins and the unfinished bin show ±1 sample SD. Only runs with neither a
displayed completion nor an unfinished vehicle are skipped. The summary rows
must contain `totalSpawned` and `totalCompleted`.

```powershell
python scripts\new\plot_lr_frequency_polygon.py output_new\simulation-experiments-iter.csv --curves pgen --facet-by vmax n_ant --warmup 800 --bin-size 20
```

This draws one graph per `(vmax, n_ant)` combination, with one polygon per
`pgen`. Graphs are saved to `output\lr-frequency-polygon\` by default, with
names such as `vmax-5_n_ant-21.png`. Use `--lr-max` to change the visible LR
range, `--output-dir` to choose another folder, `--share-y` for a common Y
range, and `--title` to override the graph title.

The travel time `T` can be studied with the analogous
`plot_t_frequency_polygon.py`. For each completed vehicle, `T` is the number of
steps between its first snapshot (its spawn step) and its completion snapshot.
Only vehicles completing after `--warmup` are counted, using their full `T`
even if they spawned earlier. The script uses the same conventions as the LR
plot: bins are `--bin-size` steps wide (20 by default), values are shown only
up to `--t-max` (300 by default, rounded up to a whole bin), values at or above
the cap are excluded from the graph and denominator with their count reported
on the console, and the rightmost unfinished bin uses
`Nu = totalSpawned - totalCompleted`. Repetitions are averaged with equal
weight and error bars show ±1 sample SD.

```powershell
python scripts\new\plot_t_frequency_polygon.py output_new\simulation-experiments-iter.csv --curves pgen --facet-by vmax n_ant --warmup 800 --bin-size 20
```

Graphs are saved to `output\t-frequency-polygon\` by default. Use `--t-max` to
change the visible `T` range, `--output-dir`, `--share-y`, and `--title` as in
the LR script.

## Parameters and validation

`outerRingCells` (`#cells`) is the number of cells of the outer ring lane only
(default 100, i.e. 25 per quarter: an exaggeratedly large roundabout). Both lanes
use the same cell size, so the inner lane has
`round(outerRingCells / outerRadiusRatio)` cells (83 for ratio 1.2, about 20.75
per quarter). Positions increase counterclockwise, so arm `k` (N=0, E=1, S=2,
W=3) sits at cell `((4 - k) % 4) * ringCells / 4`; for the outer lane that is
N = 0, W = 25, S = 50, E = 75. The animator uses the same definition: pass
`--outer-ring-cells` and it derives the inner lane with the same rounding.

Approach and exit lanes are fixed at 8 cells and are not configurable. The
configuration rejects:

- Non-finite or `outerRadiusRatio <= 1`.
- Fewer than 4 cells in either ring lane.
- A negative `maximumSpeed` or one greater than or equal to the shortest ring lane.
- A lane-change threshold below 1.
- A non-finite spawn probability or one outside `[0, 1]`.

The seed makes the random sequence reproducible for identical parameters.

## Vehicle generation and route

Origin-destination structure is deliberately not modelled: every generated vehicle
draws its destination uniformly at random from the four arms, including its own
origin arm (a full lap, `O = D`). There is no origin-destination matrix, and no
extra `gap` parameter: the only following-distance rule is that a vehicle never
moves into an occupied cell.

At the end of each simulation step, the simulator considers each arm separately:

1. For each arm, it draws a separate random number `r` in `[0, 1)`. It attempts
   to spawn if and only if `r < spawnProbability`; otherwise, it skips that arm
   for this step. Thus `spawnProbability` is the actual probability of a spawn
   attempt, and the draw is repeated independently for every arm on every step.
2. After a successful spawn draw, it chooses one of the four destination arms
   uniformly at random.
3. If the arm's spawn cell (approach position 0) is occupied, the attempt is
   discarded. It is not queued for a later step, and `totalSpawned` is not
   incremented.
4. Otherwise, a vehicle is created at position 0 with speed 0. The destination is
   uniformly random over all four arms, including the origin arm (a full loop).
   No ring lane is assigned at spawn: the lane is chosen when the vehicle enters
   the ring (see "Ring lane choice"). The CSV `lane` of a vehicle that is still on
   an approach is a placeholder (`outer`) and carries no meaning.

Each approach has 8 cells, so it can hold a finite queue. A full spawn cell
prevents further spawning on that arm, while other arms continue to make their
own attempts.

## One simulation step

Each call to `step()` performs these operations in order:

1. Advance vehicles already on exit roads. A vehicle transfers into exit cell 0,
   traverses the 8-cell exit lane, and is completed (removed) when it reaches the
   last exit cell, 7. This is the point aligned with the spawn cells at the far
   ends of the approaches.
2. Advance the ring, using the exit-road occupancy after those exits have moved.
   The simulator reserves each available exit entry cell so that at most one ring
   vehicle can claim it during the step.
3. Advance vehicles on the approaches.
4. Transfer eligible ring vehicles to their destination exit roads, then transfer
   approach vehicles into the ring lane they choose if its entry cell is free.
5. Commit the new lane states, attempt spawns, and increment the timestep.

Vehicles spawned at the end of a step begin moving on the following step.

## Speed and following distance

For regular movement, the simulator calculates a candidate speed in this order:

1. Accelerate by one cell per step, capped at `maximumSpeed`.
2. Limit speed to the number of empty cells before the next vehicle (or the
   segment boundary on a straight road).

Thus a zero gap forces speed 0. There is no random braking. Approach movement is
additionally capped at the end of the approach. Exit movement is capped at the
destination cell so a vehicle does not travel past its completion point.

When a vehicle transfers between segments, its current speed is retained, with a
minimum of 1 when `maximumSpeed` allows movement. A configured `maximumSpeed` of
0 is accepted and means vehicles cannot move.

## Ring lane choice

A vehicle only asks two questions, on entry and then on every step it is on the ring:

1. **Am I near my exit?** (`remainingToExit <= laneChangeThresholdCells`, i.e. `n_ant`).
   If so it wants the outer (right) lane: it enters the ring in the outer lane, or
   moves to it from the inner lane, and never leaves it.
2. **Otherwise, am I faster in the other lane?** The achievable speed in a lane is
   `min(speed + 1, maximumSpeed, free cells ahead)`. A vehicle changes lane (in either
   direction) if the other lane is strictly faster. On a tie with positive speed it
   prefers the inner lane, which has the shorter path. It does not move to the inner
   lane if it would immediately be "near its exit" there.

Entry uses the same rules: outer if the exit is within `n_ant` cells, otherwise the
faster free entry cell (ties: inner). If the chosen entry cell is occupied the
vehicle takes the other lane when that is allowed, otherwise it waits.

Lane changes map a position to the same angle in the other lane. A change is
rejected if several vehicles target the same cell, if the front gap is smaller than
`min(maximumSpeed, vehicleSpeed + 1)`, or if the gap behind is smaller than the
follower's current speed.

### Anticipation (`V_min_ant`)

An inner-lane vehicle that is near its exit slows down to `V_min_ant`
(`minimumAnticipationSpeed`, default 1 cell/step) so that it does not skip over its
window and can merge into the outer lane. It never slows to a full stop: a positive
speed is capped at `V_min_ant`, not at 0. If it still reaches its destination in
the inner lane it keeps circulating and tries again on the next lap.

## Congestion and blocked entries/exits

- **Ring entry is occupied:** An approach vehicle remains at the end of its
  approach. Since it cannot advance past the end, its speed becomes 0 while it
  waits. It enters as soon as its assigned ring entry cell is free.
- **Spawn cell is occupied:** That arm's spawn attempt is skipped for that step;
  no additional vehicle is put on top of the queue.
- **Desired outer lane cell is occupied or unsafe:** The vehicle stays in the
  inner lane at (at most) `V_min_ant` and retries lane changes while it remains
  within the exit threshold. If it misses the exit, it continues around the inner
  lane and gets another opportunity on the next lap.
- **Destination exit entry is occupied:** An outer-lane vehicle waits at its
  destination position on the ring with speed 0 until the exit entry cell is
  available. Inner-lane vehicles do not wait at their destination; they continue
  around the ring at regular traffic speed and can try to change lanes again on
  the next lap.
- **Several vehicles target the same exit in one step:** Only one may reserve the
  exit entry cell; other outer-lane vehicles wait at their destination positions.

These cases are covered by automated regression tests. Run them from the project
root with:

```powershell
mvn test
```

The tests check deterministic vehicle flow, position and speed invariants,
vehicle accounting, exit completion, and the behavior of outer- and inner-lane
vehicles when a destination exit is occupied.

## Early stop when the system is frozen

At high generation rates the ring can gridlock: every vehicle has speed 0, nothing
can move and no vehicle can ever be spawned again. `RoundaboutSimulation.isFrozen()`
reports this state after each `step()`. It is true when all of the following hold:

- the last step left every vehicle exactly where it was (all velocities are 0),
- at least one vehicle is present, and
- no spawn is possible: `spawnProbability` is 0 or all four spawn cells are occupied.

The dynamics are deterministic apart from spawning, so a frozen state never changes
again. `Main` (single run) and the sweep stop that run as soon as it is frozen
instead of simulating the remaining steps. Early stopping does not change how the
summary is recorded: its `step` column holds the last simulated step, so a run with
`step < requested steps` ended frozen, and its last snapshot is the state that
persists for the rest of the time. When averaging cars present over time in the
analysis, extend the final state to the requested number of steps (and do not
treat the frozen window as a stationary flowing regime). A single run prints
`System completely frozen at step N` to the console.

## CSV and animation

The CSV contains a snapshot for each active vehicle and completed vehicles for
the step in which they finish. Its `lane` value records the vehicle's assigned
inner/outer ring lane; it is not a second physical lane on an approach or exit.
The animation uses one shared path for each approach/exit road and uses marker
shape to show the assigned ring lane. On the ring, inner and outer lanes have
separate paths.

The animator rejects a CSV with no vehicle records. This can happen when there
are zero steps or no vehicles spawn.

## Isolated `ihateu` package

`src/main/java/ihateu` is a standalone, simplified roundabout engine. It does
not import the main `simulation`, `model`, `config`, or `output` packages, so it
can be run and studied on its own. Its `step()` method advances the simulation by
exactly one tick, updates the cell matrix, and records a snapshot of every active
car. Completed cars are recorded once with `completed=true`.

### Run the simulation

Build the project (Java 25, or override the release if your JDK is older):

```bash
mvn -q -Dmaven.compiler.release=21 package
```

The `ihateu.Main` runner takes:

```text
genProbability maxVel maxT [outputCsv] [seed]
```

For example:

```bash
java -cp target/classes ihateu.Main 0.35 5 200 output/ihateu-simulation.csv 42
```

This generates at most one car per arm per step with probability `0.35`, allows
speeds up to `5`, runs `200` steps, uses seed `42`, and writes
`output/ihateu-simulation.csv`. The default output is
`output/ihateu-simulation.csv`; the default seed is `42`.

The CSV schema is:

```text
step,carId,x,y,speed,phase,origin,destination,completed
```

`phase` is `APPROACH`, `RING`, or `EXIT`. On the ring, `x` is the ring cell and
`y = 1`. On an approach or exit lane, `x` is the arm column and `y` is the
distance from the ring.

### Animate the result

Install the Python dependencies once:

```bash
python3 -m venv .venv
source .venv/bin/activate
python -m pip install -r requirements.txt
```

Then render the isolated simulation:

```bash
python scripts/animate_ihateu.py output/ihateu-simulation.csv \
  --output output/ihateu-animation.html \
  --mp4-output output/ihateu-animation.mp4 \
  --frames-per-step 2 \
  --slowdown 1 \
  --interval-ms 100
```

`--mp4-output` is optional; omit it for HTML only. To skip the HTML and write
only the MP4, pass `--no-html` together with `--mp4-output`.

The animator uses a roundabout polar view: the ring cell `x` maps to an angle,
the row `y` maps to the radius, cars are colored by destination, marker shape
shows the phase, and an `X` marks a completed trip. `--frames-per-step` inserts
interpolated frames between CSV steps and `--slowdown` repeats frames for slower
playback. The self-contained HTML embeds every rendered frame, so long runs with
many interpolated frames can produce a large file; use a shorter `maxT`, fewer
frames per step, or `--no-html` for long animations.

Tests for the isolated package live in `src/test/java/ihateu` and run with:

```bash
mvn -q -Dmaven.compiler.release=21 test
```
