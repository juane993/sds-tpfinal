"""Shared CSV loading and subplot helpers for sweep plotting scripts."""

import csv
import math
from collections import Counter


SWEEP_COLUMNS = {
    "recordType",
    "runId",
    "spawnProbability",
    "maximumSpeed",
    "laneChangeThresholdCells",
    "step",
    "vehicleId",
    "segment",
    "position",
    "velocity",
    "completed",
    "totalSpawned",
    "totalCompleted",
}


def is_sweep_csv(csv_path):
    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        return {"recordType", "runId"}.issubset(reader.fieldnames or [])


def load_sweep_vehicle_data(csv_path):
    runs = {}

    def get_run(run_id):
        if run_id not in runs:
            runs[run_id] = {
                "has_summary": False,
                "maximum_snapshot_step": -1,
                "active_by_step": Counter(),
                "completed_by_step": Counter(),
                "completed_distances": [],
                "seen_active": set(),
                "completed_vehicle_ids": set(),
                "distance_by_vehicle": Counter(),
            }
        return runs[run_id]

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        missing_columns = SWEEP_COLUMNS.difference(reader.fieldnames or [])
        if missing_columns:
            raise ValueError(f"CSV is missing required columns: {', '.join(sorted(missing_columns))}")

        for line_number, row in enumerate(reader, start=2):
            try:
                record_type = row["recordType"].strip().lower()
                run_id = int(row["runId"])
                if run_id < 1:
                    raise ValueError("run ID must be positive")

                if record_type == "summary":
                    spawn_probability = float(row["spawnProbability"])
                    maximum_speed = int(row["maximumSpeed"])
                    anticipation = int(row["laneChangeThresholdCells"])
                    steps = int(row["step"])
                    total_spawned = int(row["totalSpawned"])
                    total_completed = int(row["totalCompleted"])
                    if (
                        not math.isfinite(spawn_probability)
                        or not 0 <= spawn_probability <= 1
                        or maximum_speed < 0
                        or anticipation < 1
                        or steps < 0
                        or total_spawned < 0
                        or total_completed < 0
                        or total_completed > total_spawned
                    ):
                        raise ValueError("summary values are outside valid ranges")

                    run = get_run(run_id)
                    if run["has_summary"]:
                        raise ValueError("duplicate summary row")
                    run.update(
                        {
                            "has_summary": True,
                            "spawn_probability": spawn_probability,
                            "maximum_speed": maximum_speed,
                            "anticipation": anticipation,
                            "steps": steps,
                        }
                    )
                    continue

                if record_type != "snapshot":
                    raise ValueError(f"unknown record type {record_type!r}")

                step = int(row["step"])
                vehicle_id = int(row["vehicleId"])
                position = int(row["position"])
                velocity = int(row["velocity"])
                completed_value = row["completed"].strip().lower()
                if completed_value not in {"true", "false"}:
                    raise ValueError("completed must be true or false")
                if step < 0 or vehicle_id < 0 or position < 0 or velocity < 0:
                    raise ValueError("step, vehicle ID, position, and velocity must be non-negative")
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid experiment record on CSV line {line_number}: {error}.") from error

            run = get_run(run_id)
            run["maximum_snapshot_step"] = max(run["maximum_snapshot_step"], step)
            run["distance_by_vehicle"][vehicle_id] += velocity
            if completed_value == "true":
                if row["segment"].strip().lower() != "exit":
                    raise ValueError(f"Completed vehicle is not on an exit on CSV line {line_number}.")
                if vehicle_id in run["completed_vehicle_ids"]:
                    raise ValueError(f"Duplicate completed vehicle on CSV line {line_number}.")
                run["completed_vehicle_ids"].add(vehicle_id)
                run["completed_by_step"][step] += 1
                run["completed_distances"].append(run["distance_by_vehicle"][vehicle_id])
            else:
                vehicle_key = (step, vehicle_id)
                if vehicle_key in run["seen_active"]:
                    raise ValueError(f"Duplicate active vehicle on CSV line {line_number}.")
                run["seen_active"].add(vehicle_key)
                run["active_by_step"][step] += 1

    if not runs:
        raise ValueError("CSV contains no experiment records.")
    if any(not run["has_summary"] for run in runs.values()):
        raise ValueError("Every experiment run must have a summary row.")
    if any(run["maximum_snapshot_step"] > run["steps"] for run in runs.values()):
        raise ValueError("A vehicle snapshot occurs after its run's summary timestep.")

    spawn_probabilities = {run["spawn_probability"] for run in runs.values()}
    step_counts = {run["steps"] for run in runs.values()}
    if len(spawn_probabilities) != 1:
        raise ValueError("Plot one spawn probability per CSV; this file contains multiple values.")
    if len(step_counts) != 1:
        raise ValueError("All experiment summaries must have the same number of steps.")

    combinations = {
        (run["maximum_speed"], run["anticipation"]) for run in runs.values()
    }
    maximum_speeds = sorted({speed for speed, _ in combinations})
    anticipations = sorted({threshold for _, threshold in combinations})
    expected_combinations = {
        (speed, threshold) for speed in maximum_speeds for threshold in anticipations
    }
    if len(combinations) != len(runs) or combinations != expected_combinations:
        raise ValueError("Sweep runs must form a unique, complete maximum-speed/anticipation grid.")

    by_parameters = {
        (run["maximum_speed"], run["anticipation"]): run for run in runs.values()
    }
    return {
        "runs": by_parameters,
        "maximum_speeds": maximum_speeds,
        "anticipations": anticipations,
        "steps": next(iter(step_counts)),
        "spawn_probability": next(iter(spawn_probabilities)),
    }


def create_sweep_subplots(sweep_data, title):
    import matplotlib.pyplot as plt

    maximum_speeds = sweep_data["maximum_speeds"]
    anticipations = sweep_data["anticipations"]
    figure, axes = plt.subplots(
        len(maximum_speeds),
        len(anticipations),
        figsize=(3.2 * len(anticipations), 2.45 * len(maximum_speeds)),
        sharex=True,
        sharey=True,
        squeeze=False,
        constrained_layout=True,
    )
    figure.suptitle(
        f"{title} ({sweep_data['steps']} steps; one panel per run)",
        fontsize=15,
    )

    for row_index, speed in enumerate(maximum_speeds):
        for column_index, anticipation in enumerate(anticipations):
            axes[row_index, column_index].set_title(
                f"vmax={speed}, N={anticipation}", fontsize=9
            )

    return figure, axes
