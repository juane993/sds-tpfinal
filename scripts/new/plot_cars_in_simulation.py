#!/usr/bin/env python3
"""Plot active vehicles (N) over time, one curve per run in a sweep CSV."""

import argparse
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
from matplotlib.ticker import MaxNLocator

from sweep_curve_support import (
    curve_label,
    display_name,
    is_sweep_csv,
    load_sweep_runs,
)


def plot_cars_in_simulation(data, output_path, title=None):
    runs = data["runs"]
    parameter = display_name(data["parameter"])
    output_path.parent.mkdir(parents=True, exist_ok=True)

    figure, axes = plt.subplots(figsize=(10, 5.5), constrained_layout=True)
    color_map = plt.get_cmap("viridis")
    denominator = max(len(runs) - 1, 1)
    for index, run in enumerate(runs):
        steps = range(run["steps"] + 1)
        counts = [run["active_by_step"].get(step, 0) for step in steps]
        axes.plot(
            steps,
            counts,
            color=color_map(index / denominator),
            linewidth=1.5,
            label=curve_label(run, data),
        )

    axes.set_title(title or f"Active vehicles over time by {parameter}")
    axes.set_xlabel("Simulation step")
    axes.set_ylabel("Active vehicles (N)")
    axes.xaxis.set_major_locator(MaxNLocator(integer=True))
    axes.yaxis.set_major_locator(MaxNLocator(integer=True))
    axes.grid(True, alpha=0.3)
    axes.legend(title=parameter, fontsize="small", ncol=2 if len(runs) > 8 else 1)
    figure.savefig(output_path, dpi=160)
    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Sweep CSV produced by the simulator.")
    parser.add_argument(
        "--parameter",
        required=True,
        help=(
            "Simulation parameter that defines the curves (for example spawnProbability/pgen, "
            "maximumSpeed/vmax, laneChangeThresholdCells/n_ant, minimumAnticipationSpeed/vmin)."
        ),
    )
    parser.add_argument("--output", type=Path)
    parser.add_argument("--title")
    args = parser.parse_args()

    try:
        if not is_sweep_csv(args.csv):
            raise ValueError("This script expects a sweep CSV with recordType and runId columns.")
        data = load_sweep_runs(args.csv, args.parameter)
        output_path = args.output or Path(
            "output", f"sweep-cars-in-simulation-{data['parameter']}.png"
        )
        plot_cars_in_simulation(data, output_path, args.title)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Active-vehicle graph saved to {output_path.resolve()}")


if __name__ == "__main__":
    main()
