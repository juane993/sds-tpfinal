#!/usr/bin/env python3
"""Plot completed vehicles by timestep and their total travel distances."""

import argparse
import csv
from collections import Counter
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
from matplotlib.ticker import MaxNLocator

from sweep_plot_support import create_sweep_subplots, is_sweep_csv, load_sweep_vehicle_data


REQUIRED_COLUMNS = {"step", "vehicleId", "segment", "position", "velocity", "completed"}


def load_completed_vehicle_data(csv_path):
    if is_sweep_csv(csv_path):
        return load_sweep_vehicle_data(csv_path)

    completed_by_step = Counter()
    completed_distances = []
    completed_vehicle_ids = set()
    distance_by_vehicle = Counter()
    maximum_step = -1

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        missing_columns = REQUIRED_COLUMNS.difference(reader.fieldnames or [])
        if missing_columns:
            raise ValueError(f"CSV is missing required columns: {', '.join(sorted(missing_columns))}")

        for line_number, row in enumerate(reader, start=2):
            try:
                step = int(row["step"])
                vehicle_id = int(row["vehicleId"])
                position = int(row["position"])
                velocity = int(row["velocity"])
                completed_value = row["completed"].strip().lower()
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid vehicle record on CSV line {line_number}.") from error

            if completed_value not in {"true", "false"}:
                raise ValueError(f"Invalid completion value on CSV line {line_number}.")
            if step < 0 or vehicle_id < 0 or position < 0 or velocity < 0:
                raise ValueError(f"Negative timestep, vehicle ID, position, or velocity on CSV line {line_number}.")
            maximum_step = max(maximum_step, step)
            distance_by_vehicle[vehicle_id] += velocity

            if completed_value == "true":
                if row["segment"].strip().lower() != "exit":
                    raise ValueError(f"Completed vehicle is not on an exit on CSV line {line_number}.")
                if vehicle_id in completed_vehicle_ids:
                    raise ValueError(f"Duplicate completed vehicle on CSV line {line_number}.")
                completed_vehicle_ids.add(vehicle_id)
                completed_by_step[step] += 1
                completed_distances.append(distance_by_vehicle[vehicle_id])

    if maximum_step < 0:
        raise ValueError("CSV contains no vehicle records; cannot determine the simulation timeline.")

    timeline_counts = [completed_by_step[step] for step in range(maximum_step + 1)]
    return timeline_counts, completed_distances


def plot_completed_vehicles(completed_by_step, output_path):
    output_path.parent.mkdir(parents=True, exist_ok=True)
    steps = range(len(completed_by_step))

    figure, axes = plt.subplots(figsize=(9, 5))
    axes.bar(steps, completed_by_step, color="#2ca02c", width=0.85)
    axes.set_title("Vehicles reaching their destination by timestep")
    axes.set_xlabel("Simulation step")
    axes.set_ylabel("Vehicles completed")
    axes.xaxis.set_major_locator(MaxNLocator(integer=True))
    axes.yaxis.set_major_locator(MaxNLocator(integer=True))
    axes.grid(axis="y", alpha=0.3)
    figure.tight_layout()
    figure.savefig(output_path, dpi=150)
    plt.close(figure)


def plot_exit_distances(distances, output_path):
    output_path.parent.mkdir(parents=True, exist_ok=True)
    distance_counts = Counter(distances)
    cells = sorted(distance_counts)
    counts = [distance_counts[cell] for cell in cells]

    figure, axes = plt.subplots(figsize=(9, 5))
    if distances:
        axes.bar(cells, counts, color="#ff7f0e", width=0.85)
    else:
        axes.text(0.5, 0.5, "No vehicles completed", ha="center", va="center", transform=axes.transAxes)
    axes.set_title("Travel distance of vehicles reaching their destination")
    axes.set_xlabel("Distance travelled (cells)")
    axes.set_ylabel("Vehicles exited")
    axes.xaxis.set_major_locator(MaxNLocator(integer=True))
    axes.yaxis.set_major_locator(MaxNLocator(integer=True))
    axes.grid(axis="y", alpha=0.3)
    figure.tight_layout()
    figure.savefig(output_path, dpi=150)
    plt.close(figure)


def plot_sweep_exit_statistics(sweep_data, timeline_output, distance_output):
    maximum_speeds = sweep_data["maximum_speeds"]
    anticipations = sweep_data["anticipations"]

    timeline_output.parent.mkdir(parents=True, exist_ok=True)
    figure, axes = create_sweep_subplots(sweep_data, "Vehicles reaching their destination by timestep")
    for row_index, speed in enumerate(maximum_speeds):
        for column_index, anticipation in enumerate(anticipations):
            run = sweep_data["runs"][(speed, anticipation)]
            steps = range(run["steps"] + 1)
            counts = [run["completed_by_step"][step] for step in steps]
            axes[row_index, column_index].bar(steps, counts, color="#2ca02c", width=0.85)
            axes[row_index, column_index].xaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            axes[row_index, column_index].yaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            axes[row_index, column_index].grid(axis="y", alpha=0.3)
            if row_index == len(maximum_speeds) - 1:
                axes[row_index, column_index].set_xlabel("Step")
            if column_index == 0:
                axes[row_index, column_index].set_ylabel("Vehicles completed")
    figure.savefig(timeline_output, dpi=160)
    plt.close(figure)

    distance_output.parent.mkdir(parents=True, exist_ok=True)
    figure, axes = create_sweep_subplots(sweep_data, "Travel distance of completed vehicles")
    for row_index, speed in enumerate(maximum_speeds):
        for column_index, anticipation in enumerate(anticipations):
            run = sweep_data["runs"][(speed, anticipation)]
            distance_counts = Counter(run["completed_distances"])
            cells = sorted(distance_counts)
            counts = [distance_counts[cell] for cell in cells]
            axes[row_index, column_index].bar(cells, counts, color="#ff7f0e", width=0.85)
            axes[row_index, column_index].xaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            axes[row_index, column_index].yaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            axes[row_index, column_index].grid(axis="y", alpha=0.3)
            if not counts:
                axes[row_index, column_index].text(
                    0.5,
                    0.5,
                    "No vehicles completed",
                    ha="center",
                    va="center",
                    transform=axes[row_index, column_index].transAxes,
                )
            if row_index == len(maximum_speeds) - 1:
                axes[row_index, column_index].set_xlabel("Distance (cells)")
            if column_index == 0:
                axes[row_index, column_index].set_ylabel("Vehicles exited")
    figure.savefig(distance_output, dpi=160)
    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory or sweep CSV produced by the simulator.")
    parser.add_argument(
        "--timeline-output",
        type=Path,
    )
    parser.add_argument(
        "--distance-output",
        type=Path,
    )
    args = parser.parse_args()

    try:
        data = load_completed_vehicle_data(args.csv)
        if isinstance(data, dict):
            timeline_output = args.timeline_output or Path("output", "sweep-completed-vehicles-by-step.png")
            distance_output = args.distance_output or Path("output", "sweep-exited-vehicle-distances.png")
            plot_sweep_exit_statistics(data, timeline_output, distance_output)
        else:
            timeline_output = args.timeline_output or Path("output", "completed-vehicles-by-step.png")
            distance_output = args.distance_output or Path("output", "exited-vehicle-distances.png")
            plot_completed_vehicles(data[0], timeline_output)
            plot_exit_distances(data[1], distance_output)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Completed-vehicle timeline saved to {timeline_output.resolve()}")
    print(f"Exit-distance histogram saved to {distance_output.resolve()}")


if __name__ == "__main__":
    main()
