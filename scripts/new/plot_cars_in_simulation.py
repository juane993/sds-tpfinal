#!/usr/bin/env python3
"""Plot active vehicles (N) over time from a sweep CSV.

Use ``--parameter`` for one graph with one curve per run, or ``--curves`` to
create one graph per combination of the remaining varying parameters.
"""

import argparse
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
from matplotlib.ticker import MaxNLocator

from sweep_curve_support import (
    curve_label,
    curve_label_for,
    display_name,
    group_runs_by_parameters,
    is_sweep_csv,
    load_sweep_runs,
    parameters_label,
    parameters_slug,
    resolve_parameter,
)


def _smooth(values, radius):
    if radius <= 0 or len(values) < 2:
        return list(values)
    smoothed = []
    last = len(values) - 1
    for index in range(len(values)):
        start = max(0, index - radius)
        end = min(last, index + radius)
        window = values[start:end + 1]
        smoothed.append(sum(window) / len(window))
    return smoothed


def _series(run, smooth_radius):
    steps = range(run["steps"] + 1)
    counts = [run["active_by_step"].get(step, 0) for step in steps]
    return steps, _smooth(counts, smooth_radius)


def _draw_graph(runs, labels, curve_parameter, output_path, title, x_max=None, y_max=None, smooth_radius=2):
    output_path.parent.mkdir(parents=True, exist_ok=True)

    figure, axes = plt.subplots(figsize=(10, 5.5), constrained_layout=True)
    color_map = plt.get_cmap("viridis")
    denominator = max(len(runs) - 1, 1)
    for index, (run, label) in enumerate(zip(runs, labels)):
        steps, counts = _series(run, smooth_radius)
        axes.plot(
            steps,
            counts,
            color=color_map(index / denominator),
            linewidth=1.5,
            label=label,
        )

    axes.set_title(title or f"Active vehicles over time by {display_name(curve_parameter)}")
    axes.set_xlabel("Simulation step")
    axes.set_ylabel("Active vehicles (N)")
    axes.xaxis.set_major_locator(MaxNLocator(integer=True))
    axes.yaxis.set_major_locator(MaxNLocator(integer=True))
    if x_max is not None:
        axes.set_xlim(0, max(1, x_max))
    if y_max is not None:
        axes.set_ylim(0, max(1, y_max) * 1.05)
    axes.grid(True, alpha=0.3)
    axes.legend(title=display_name(curve_parameter), fontsize="small", ncol=2 if len(runs) > 8 else 1)
    figure.savefig(output_path, dpi=160)
    plt.close(figure)


def plot_cars_in_simulation(data, output_path, title=None, smooth_radius=2):
    runs = data["runs"]
    labels = [curve_label(run, data) for run in runs]
    _draw_graph(
        runs,
        labels,
        data["parameter"],
        output_path,
        title or f"Active vehicles over time by {display_name(data['parameter'])}",
        smooth_radius=smooth_radius,
    )


def plot_cars_in_simulation_facets(data, facet_parameters, output_dir, title=None, share_y=False, smooth_radius=2):
    curve_parameter = data["parameter"]
    groups = group_runs_by_parameters(data["runs"], facet_parameters)
    extra_parameters = [
        parameter for parameter in data["varying_parameters"]
        if parameter != curve_parameter and parameter not in facet_parameters
    ]
    x_max = max(run["steps"] for run in data["runs"])
    y_max = None
    if share_y:
        y_max = max(
            (max(_series(run, smooth_radius)[1], default=0) for run in data["runs"]),
            default=0,
        )

    saved_paths = []
    for facet_values, group_runs in groups:
        ordered_runs = sorted(
            group_runs,
            key=lambda run: (
                run["params"][curve_parameter],
                *(run["params"][parameter] for parameter in extra_parameters),
                run["run_id"],
            ),
        )
        labels = [
            curve_label_for(run, curve_parameter, extra_parameters)
            for run in ordered_runs
        ]
        facet_text = parameters_label(facet_values, facet_parameters)
        graph_title = title or "Active vehicles over time"
        if facet_text:
            graph_title = f"{graph_title} - {facet_text}"
        output_path = output_dir / f"{parameters_slug(facet_values, facet_parameters)}.png"
        _draw_graph(
            ordered_runs,
            labels,
            curve_parameter,
            output_path,
            graph_title,
            x_max=x_max,
            y_max=y_max,
            smooth_radius=smooth_radius,
        )
        saved_paths.append(output_path)
    return saved_paths


def _resolve_facet_parameters(requested, data):
    curve_parameter = data["parameter"]
    if not requested:
        return [
            parameter for parameter in data["varying_parameters"]
            if parameter != curve_parameter
        ]

    resolved = []
    for name in requested:
        parameter = resolve_parameter(name, data["parameter_columns"])
        if parameter not in data["varying_parameters"]:
            raise ValueError(f"Facet parameter {parameter!r} is constant across all runs.")
        if parameter == curve_parameter:
            raise ValueError(f"Facet parameter {parameter!r} is already used by --curves.")
        if parameter not in resolved:
            resolved.append(parameter)
    return [parameter for parameter in data["varying_parameters"] if parameter in resolved]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Sweep CSV produced by the simulator.")

    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument(
        "--parameter",
        help=(
            "Single-graph mode: parameter that defines the curves, with one curve per run. "
            "Accepts column names or aliases such as pgen, vmax, n_ant, vmin."
        ),
    )
    mode.add_argument(
        "--curves",
        help=(
            "Faceted mode: parameter drawn as the curves inside each graph. "
            "Every other varying parameter creates a separate graph by default."
        ),
    )

    parser.add_argument("--output", type=Path, help="Output path for --parameter mode.")
    parser.add_argument(
        "--output-dir",
        type=Path,
        help="Output folder for --curves mode; defaults to output/cars-in-simulation.",
    )
    parser.add_argument(
        "--facet-by",
        nargs="+",
        help=(
            "Restrict which varying parameters create separate graphs in --curves mode. "
            "Parameters omitted here stay as extra curve labels."
        ),
    )
    parser.add_argument(
        "--share-y",
        action="store_true",
        help="Use the same Y range in every --curves graph.",
    )
    parser.add_argument(
        "--smooth-radius",
        type=int,
        default=2,
        help="Centered moving-average radius in steps (default: 2 => 5-point window). Use 0 to disable.",
    )
    parser.add_argument("--title")
    args = parser.parse_args()

    if args.smooth_radius < 0:
        parser.error("--smooth-radius must be non-negative.")

    try:
        if not is_sweep_csv(args.csv):
            raise ValueError("This script expects a sweep CSV with recordType and runId columns.")

        if args.parameter:
            if args.output_dir is not None or args.facet_by or args.share_y:
                raise ValueError("--output-dir, --facet-by, and --share-y require --curves.")
            data = load_sweep_runs(args.csv, args.parameter)
            output_path = args.output or Path(
                "output", f"sweep-cars-in-simulation-{data['parameter']}.png"
            )
            plot_cars_in_simulation(data, output_path, args.title, args.smooth_radius)
            print(f"Active-vehicle graph saved to {output_path.resolve()}")
            return

        if args.output is not None:
            raise ValueError("--output is only valid with --parameter; use --output-dir with --curves.")

        data = load_sweep_runs(args.csv, args.curves)
        facet_parameters = _resolve_facet_parameters(args.facet_by, data)
        output_dir = args.output_dir or Path("output", "cars-in-simulation")
        saved_paths = plot_cars_in_simulation_facets(
            data,
            facet_parameters,
            output_dir,
            args.title,
            args.share_y,
            args.smooth_radius,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Saved {len(saved_paths)} graph(s) to {output_dir.resolve()}")


if __name__ == "__main__":
    main()
