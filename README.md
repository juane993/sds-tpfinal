# Roundabout traffic simulation

This project simulates traffic on a four-arm roundabout. Each arm has one inbound
approach lane and one outbound exit lane. The roundabout itself has two circular
lanes: inner and outer. Vehicles are tracked through the approach, ring, and exit
segments and written to a per-step CSV file.

## Run

The Java sources target Java 25. From the project root:

```powershell
mvn package
java -cp target\classes Main
```

The default run uses 8 cells for each approach/exit, 100 cells across the ring,
maximum speed 3, 40 steps, and seed 42. It writes
`output\simulation-results.csv`.

The optional arguments are:

```text
laneCellsTotal ringCellsTotal outerRadiusRatio maxSpeed laneChangeThresholdCells spawnProbability steps seed [outputCsv]
```

For example:

```powershell
java -cp target\classes Main 8 100 1.2 3 12 0.25 40 42 output\simulation-results.csv
```

To create the HTML and MP4 animation, install the Python dependencies and run:

```powershell
python -m pip install -r requirements.txt
python scripts\animate_simulation.py output\simulation-results.csv --lane-cells-total 8 --ring-cells-total 100 --outer-radius-ratio 1.2
```

The animation defaults to `output\roundabout-animation.html` and
`output\roundabout-animation.mp4`.

## Parameters and validation

The ring is split using `outerRadiusRatio`: the outer lane receives the rounded
fraction `ratio / (1 + ratio)` of `ringCellsTotal`, and the inner lane gets the
remaining cells. The configuration rejects:

- Non-finite or `outerRadiusRatio <= 1`.
- Fewer than 2 cells per approach/exit, fewer than 8 ring cells total, or fewer
  than 4 cells in either ring lane after splitting.
- A negative `maximumSpeed` or one greater than or equal to the shortest lane.
- A lane-change threshold below `max(1, maximumSpeed)` or greater than or equal
  to the shorter ring lane.
- A non-finite spawn probability or one outside `[0, 1]`.

The seed makes the random sequence reproducible for identical parameters.

## Vehicle generation and route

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
4. Otherwise, a vehicle is created at position 0 with speed 0. A trip to the next
   arm is assigned to the outer ring lane; trips to a farther arm, including a
   full loop back to the origin, are assigned to the inner lane.

Each approach has `laneCellsTotal` cells, so it can hold a finite queue. A full
spawn cell prevents further spawning on that arm, while other arms continue to
make their own attempts.

## One simulation step

Each call to `step()` performs these operations in order:

1. Advance vehicles already on exit roads. A vehicle is completed when it reaches
   the last exit cell, `laneCellsTotal - 1`. This is the point aligned with the
   spawn cells at the far ends of the approaches.
2. Advance the ring, using the exit-road occupancy after those exits have moved.
   The simulator reserves each available exit entry cell so that at most one ring
   vehicle can claim it during the step.
3. Advance vehicles on the approaches.
4. Transfer eligible ring vehicles to their destination exit roads, then transfer
   approach vehicles into their assigned ring lanes if the entry cell is free.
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

## Ring lane changes

Vehicles do not switch from the outer lane to the inner lane. Vehicles assigned
to the inner lane may request a change to the outer lane on each step once their
`remainingToExit` is at most `laneChangeThresholdCells`. This gives them a chance
to be in the outer lane before their destination.

Lane-change proposals are rejected if multiple vehicles target the same outer
cell. The simulator also projects the unambiguous proposals onto the outer lane
and checks that:

- The gap ahead is at least `min(maximumSpeed, vehicleSpeed + 1)`.
- The gap behind is at least the following vehicle's current speed.

If either check fails, the vehicle stays in the inner lane and may try again on a
later step while it is within the threshold. If it reaches its destination while
still in the inner lane, it continues around the ring and can try again on the
next lap. There is no inner-lane change request for an outer-lane vehicle.

## Congestion and blocked entries/exits

- **Ring entry is occupied:** An approach vehicle remains at the end of its
  approach. Since it cannot advance past the end, its speed becomes 0 while it
  waits. It enters as soon as its assigned ring entry cell is free.
- **Spawn cell is occupied:** That arm's spawn attempt is skipped for that step;
  no additional vehicle is put on top of the queue.
- **Desired outer lane cell is occupied or unsafe:** The vehicle stays in the
  inner lane and retries lane changes while it remains within the exit threshold.
  If it misses the exit, it continues around the inner lane at regular traffic
  speed and gets another opportunity on the next lap.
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

## CSV and animation

The CSV contains a snapshot for each active vehicle and completed vehicles for
the step in which they finish. Its `lane` value records the vehicle's assigned
inner/outer ring lane; it is not a second physical lane on an approach or exit.
The animation uses one shared path for each approach/exit road and uses marker
shape to show the assigned ring lane. On the ring, inner and outer lanes have
separate paths.

The animator rejects a CSV with no vehicle records. This can happen when there
are zero steps or no vehicles spawn.
