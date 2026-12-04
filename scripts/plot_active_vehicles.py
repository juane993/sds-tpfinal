#!/usr/bin/env python3
"""Plot the number of active vehicles at each simulation timestep."""

import argparse
import csv
from collections import Counter
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
from matplotlib.ticker import MaxNLocator

from sweep_plot_support import create_sweep_subplots, is_sweep_csv, load_sweep_vehicle_data


REQUIRED_COLUMNS = {"step", "vehicleId", "completed"}


def load_active_vehicle_counts(csv_path):
    if is_sweep_csv(csv_path):
        return load_sweep_vehicle_data(csv_path)

    active_by_step = Counter()
    maximum_step = -1

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        missing_columns = REQUIRED_COLUMNS.difference(reader.fieldnames or [])
        if missing_columns:
            raise ValueError(f"CSV is missing required columns: {', '.join(sorted(missing_columns))}")

        seen_active_vehicles = set()
        for line_number, row in enumerate(reader, start=2):
            try:
                step = int(row["step"])
                vehicle_id = int(row["vehicleId"])
                completed_value = row["completed"].strip().lower()
                if completed_value not in {"true", "false"}:
                    raise ValueError("completed must be true or false")
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid vehicle record on CSV line {line_number}.") from error

            if step < 0 or vehicle_id < 0:
                raise ValueError(f"Negative timestep or vehicle ID on CSV line {line_number}.")
            maximum_step = max(maximum_step, step)
            if completed_value == "false":
                vehicle_key = (step, vehicle_id)
                if vehicle_key in seen_active_vehicles:
                    raise ValueError(f"Duplicate active vehicle on CSV line {line_number}.")
                seen_active_vehicles.add(vehicle_key)
                active_by_step[step] += 1

    if maximum_step < 0:
        raise ValueError("CSV contains no vehicle records; cannot determine the simulation timeline.")

    return [active_by_step[step] for step in range(maximum_step + 1)]


def plot_active_vehicles(active_counts, output_path):
    if isinstance(active_counts, dict):
        plot_sweep_active_vehicles(active_counts, output_path)
        return

    output_path.parent.mkdir(parents=True, exist_ok=True)
    steps = range(len(active_counts))

    figure, axes = plt.subplots(figsize=(9, 5))
    axes.scatter(steps, active_counts, color="#1f77b4", s=28)
    axes.set_title("Active vehicles over time")
    axes.set_xlabel("Simulation step")
    axes.set_ylabel("Active vehicles")
    axes.xaxis.set_major_locator(MaxNLocator(integer=True))
    axes.yaxis.set_major_locator(MaxNLocator(integer=True))
    axes.grid(True, alpha=0.3)
    figure.tight_layout()
    figure.savefig(output_path, dpi=150)
    plt.close(figure)


def plot_sweep_active_vehicles(sweep_data, output_path):
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure, axes = create_sweep_subplots(sweep_data, "Active vehicles over time")
    maximum_speeds = sweep_data["maximum_speeds"]
    anticipations = sweep_data["anticipations"]

    for row_index, speed in enumerate(maximum_speeds):
        for column_index, anticipation in enumerate(anticipations):
            run = sweep_data["runs"][(speed, anticipation)]
            steps = range(run["steps"] + 1)
            counts = [run["active_by_step"][step] for step in steps]
            axes[row_index, column_index].scatter(steps, counts, color="#1f77b4", s=8)
            axes[row_index, column_index].xaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            axes[row_index, column_index].yaxis.set_major_locator(MaxNLocator(integer=True, nbins=4))
            if row_index == len(maximum_speeds) - 1:
                axes[row_index, column_index].set_xlabel("Step")
            if column_index == 0:
                axes[row_index, column_index].set_ylabel("Active vehicles")

    figure.savefig(output_path, dpi=160)
    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory or sweep CSV produced by the simulator.")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()

    try:
        active_counts = load_active_vehicle_counts(args.csv)
        default_output = (
            Path("output", "sweep-active-vehicles-by-step.png")
            if isinstance(active_counts, dict)
            else Path("output", "active-vehicles-by-step.png")
        )
        output_path = args.output or default_output
        plot_active_vehicles(active_counts, output_path)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Active-vehicle graph saved to {output_path.resolve()}")


if __name__ == "__main__":
    main()
