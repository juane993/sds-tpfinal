#!/usr/bin/env python3
"""Plot the stationary mean active vehicles (<N>) against a swept parameter.

Each configuration in a repeated sweep is reduced to one point: the mean over
repetitions of the per-run time average of N(t), counting only steps strictly
greater than ``--warmup`` (800 by default). Use ``--curves`` for parameters
drawn as separate curves and ``--facet-by`` for parameters that create separate
graphs.
"""

import argparse
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt

from sweep_curve_support import (
    aggregate_stationary_means,
    display_name,
    is_sweep_csv,
    load_sweep_runs,
    parameters_label,
    parameters_slug,
    resolve_parameter,
)


def _resolve_parameters(requested, data, role):
    if not requested:
        return []
    resolved = []
    for name in requested:
        parameter = resolve_parameter(name, data["parameter_columns"])
        if parameter == data["parameter"]:
            raise ValueError(
                f"{role} parameter {parameter!r} is also the x-axis parameter."
            )
        if parameter not in data["varying_parameters"]:
            raise ValueError(f"{role} parameter {parameter!r} is constant across all runs.")
        if parameter not in resolved:
            resolved.append(parameter)
    return [parameter for parameter in data["varying_parameters"] if parameter in resolved]


def _assign_roles(requested_curves, requested_facets, data):
    """Return ``(curve_parameters, facet_parameters)`` for the requested layout."""
    x_parameter = data["parameter"]
    curves = _resolve_parameters(requested_curves, data, "Curve")
    if requested_facets:
        facets = _resolve_parameters(requested_facets, data, "Facet")
        assigned = {x_parameter, *curves, *facets}
        # Keep any unassigned parameter inside the curve key so configurations
        # never collapse onto the same x value.
        curves.extend(
            parameter for parameter in data["varying_parameters"]
            if parameter not in assigned
        )
    else:
        facets = [
            parameter for parameter in data["varying_parameters"]
            if parameter != x_parameter and parameter not in curves
        ]
    return curves, facets


def _params_dict(parameters, key):
    return dict(zip(parameters, key))


def _group_points(points, group_parameters):
    if not group_parameters:
        return [({}, points)]
    groups = {}
    for point in points:
        key = tuple(point["params"][parameter] for parameter in group_parameters)
        groups.setdefault(key, []).append(point)
    return [
        (_params_dict(group_parameters, key), groups[key])
        for key in sorted(groups)
    ]


def _curve_groups(points, curve_parameters, x_parameter):
    groups = {}
    for point in points:
        key = tuple(point["params"][parameter] for parameter in curve_parameters)
        groups.setdefault(key, []).append(point)

    curves = []
    for key in sorted(groups):
        ordered = sorted(
            groups[key],
            key=lambda point: point["params"][x_parameter],
        )
        x_values = [point["params"][x_parameter] for point in ordered]
        if len(set(x_values)) != len(x_values):
            raise ValueError(
                f"Duplicate {display_name(x_parameter)} points for one curve."
            )
        curves.append((_params_dict(curve_parameters, key), ordered))
    return curves


def _curve_label(curve_values, curve_parameters):
    if not curve_parameters:
        return "all runs"
    return parameters_label(curve_values, curve_parameters)


def _draw_graph(
    curves,
    x_parameter,
    curve_parameters,
    output_path,
    title,
    warmup,
    y_max=None,
):
    output_path.parent.mkdir(parents=True, exist_ok=True)

    figure, axes = plt.subplots(figsize=(10, 5.5), constrained_layout=True)
    color_map = plt.get_cmap("viridis")
    denominator = max(len(curves) - 1, 1)
    for index, (curve_values, points) in enumerate(curves):
        color = color_map(index / denominator)
        x_values = [point["params"][x_parameter] for point in points]
        y_values = [point["value"] for point in points]
        axes.plot(
            x_values,
            y_values,
            marker="o",
            color=color,
            linewidth=1.5,
            label=_curve_label(curve_values, curve_parameters),
        )

        error_x = []
        error_y = []
        error_std = []
        for point in points:
            if point["std"] is not None:
                error_x.append(point["params"][x_parameter])
                error_y.append(point["value"])
                error_std.append(point["std"])
        if error_x:
            axes.errorbar(
                error_x,
                error_y,
                yerr=error_std,
                fmt="none",
                ecolor=color,
                elinewidth=1,
                capsize=3,
                alpha=0.8,
            )

    axes.set_title(title)
    axes.set_xlabel(display_name(x_parameter))
    axes.set_ylabel(f"Mean active vehicles (<N>), t > {warmup}")
    if y_max is not None:
        axes.set_ylim(0, max(1.0, y_max) * 1.05)
    else:
        axes.set_ylim(bottom=0)
    axes.grid(True, alpha=0.3)
    if curve_parameters:
        axes.legend(
            title=", ".join(display_name(parameter) for parameter in curve_parameters),
            fontsize="small",
        )
    axes.text(
        0.99,
        0.02,
        "Error bars: ±1 sample SD across repetitions",
        transform=axes.transAxes,
        ha="right",
        va="bottom",
        fontsize="small",
        color="0.35",
    )
    figure.savefig(output_path, dpi=160)
    plt.close(figure)


def plot_mean_cars(
    data,
    points,
    curve_parameters,
    facet_parameters,
    output,
    output_dir,
    title,
    share_y,
    warmup,
):
    x_parameter = data["parameter"]
    y_max = None
    if share_y:
        y_max = max(
            point["value"] + (point["std"] or 0.0)
            for point in points
        )

    if not facet_parameters:
        if output_dir is not None:
            raise ValueError("--output-dir requires at least one facet parameter.")
        output_path = output or Path(
            "output", f"mean-cars-vs-{display_name(x_parameter)}.png"
        )
        curves = _curve_groups(points, curve_parameters, x_parameter)
        _draw_graph(
            curves,
            x_parameter,
            curve_parameters,
            output_path,
            title or f"Mean active vehicles vs {display_name(x_parameter)}",
            warmup,
            y_max,
        )
        return [output_path]

    if output is not None:
        raise ValueError("--output is only valid when no parameter creates facets.")

    output_dir = output_dir or Path(
        "output", f"mean-cars-vs-{display_name(x_parameter)}"
    )
    saved_paths = []
    for facet_values, facet_points in _group_points(points, facet_parameters):
        graph_title = title or f"Mean active vehicles vs {display_name(x_parameter)}"
        facet_text = parameters_label(facet_values, facet_parameters)
        if facet_text:
            graph_title = f"{graph_title} - {facet_text}"
        output_path = output_dir / f"{parameters_slug(facet_values, facet_parameters)}.png"
        curves = _curve_groups(facet_points, curve_parameters, x_parameter)
        _draw_graph(
            curves,
            x_parameter,
            curve_parameters,
            output_path,
            graph_title,
            warmup,
            y_max,
        )
        saved_paths.append(output_path)
    return saved_paths


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Sweep CSV produced by the simulator.")
    parser.add_argument(
        "--parameter",
        required=True,
        help=(
            "Parameter drawn on the x-axis. Accepts column names or aliases "
            "such as pgen, vmax, n_ant, vmin."
        ),
    )
    parser.add_argument(
        "--warmup",
        type=int,
        default=800,
        help="Only count steps strictly greater than this value (default: 800).",
    )
    parser.add_argument(
        "--curves",
        nargs="+",
        help="Parameters whose combinations become separate curves.",
    )
    parser.add_argument(
        "--facet-by",
        nargs="+",
        help="Parameters whose combinations become separate graphs.",
    )
    parser.add_argument("--output", type=Path, help="Output path for a single graph.")
    parser.add_argument(
        "--output-dir",
        type=Path,
        help="Output folder for faceted graphs; defaults to output/mean-cars-vs-<parameter>.",
    )
    parser.add_argument(
        "--share-y",
        action="store_true",
        help="Use the same Y range in every faceted graph.",
    )
    parser.add_argument("--title")
    args = parser.parse_args()

    if args.warmup < 0:
        parser.error("--warmup must be non-negative.")

    try:
        if not is_sweep_csv(args.csv):
            raise ValueError("This script expects a sweep CSV with recordType and runId columns.")

        data = load_sweep_runs(args.csv, args.parameter, minimum_step=args.warmup)
        curve_parameters, facet_parameters = _assign_roles(
            args.curves, args.facet_by, data
        )
        points, extended_runs = aggregate_stationary_means(
            data["runs"], args.warmup, data["simulation_end"]
        )
        if not points:
            print("No configurations to plot.")
            return
        saved_paths = plot_mean_cars(
            data,
            points,
            curve_parameters,
            facet_parameters,
            args.output,
            args.output_dir,
            args.title,
            args.share_y,
            args.warmup,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    if extended_runs:
        print(
            f"Note: extended {extended_runs} run(s) that froze at or before step "
            f"{args.warmup} by carrying their last active count to step "
            f"{data['simulation_end']}."
        )
    if len(saved_paths) == 1:
        print(f"Graph saved to {saved_paths[0].resolve()}")
    else:
        print(
            f"Saved {len(saved_paths)} graph(s) to "
            f"{saved_paths[0].parent.resolve()}"
        )


if __name__ == "__main__":
    main()
