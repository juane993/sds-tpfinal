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


REQUIRED_COLUMNS = {"step", "vehicleId", "completed"}


def load_active_vehicle_counts(csv_path):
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory CSV produced by the simulator.")
    parser.add_argument("--output", type=Path, default=Path("output", "active-vehicles-by-step.png"))
    args = parser.parse_args()

    try:
        active_counts = load_active_vehicle_counts(args.csv)
        plot_active_vehicles(active_counts, args.output)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Active-vehicle graph saved to {args.output.resolve()}")


if __name__ == "__main__":
    main()
