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


REQUIRED_COLUMNS = {"step", "vehicleId", "segment", "distanceTravelledCells", "completed"}


def load_completed_vehicle_data(csv_path):
    completed_by_step = Counter()
    completed_distances = []
    completed_vehicle_ids = set()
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
                distance = int(row["distanceTravelledCells"])
                completed_value = row["completed"].strip().lower()
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid vehicle record on CSV line {line_number}.") from error

            if completed_value not in {"true", "false"}:
                raise ValueError(f"Invalid completion value on CSV line {line_number}.")
            if step < 0 or vehicle_id < 0 or distance < 0:
                raise ValueError(f"Negative timestep, vehicle ID, or distance on CSV line {line_number}.")
            maximum_step = max(maximum_step, step)

            if completed_value == "true":
                if row["segment"].strip().lower() != "exit":
                    raise ValueError(f"Completed vehicle is not on an exit on CSV line {line_number}.")
                if vehicle_id in completed_vehicle_ids:
                    raise ValueError(f"Duplicate completed vehicle on CSV line {line_number}.")
                completed_vehicle_ids.add(vehicle_id)
                completed_by_step[step] += 1
                completed_distances.append(distance)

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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory CSV produced by the simulator.")
    parser.add_argument(
        "--timeline-output",
        type=Path,
        default=Path("output", "completed-vehicles-by-step.png"),
    )
    parser.add_argument(
        "--distance-output",
        type=Path,
        default=Path("output", "exited-vehicle-distances.png"),
    )
    args = parser.parse_args()

    try:
        completed_by_step, distances = load_completed_vehicle_data(args.csv)
        plot_completed_vehicles(completed_by_step, args.timeline_output)
        plot_exit_distances(distances, args.distance_output)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Completed-vehicle timeline saved to {args.timeline_output.resolve()}")
    print(f"Exit-distance histogram saved to {args.distance_output.resolve()}")


if __name__ == "__main__":
    main()
