#!/usr/bin/env python3
"""Plot a frequency polygon of travel time (T), including unfinished cars.

For each completed vehicle, ``T`` is the number of steps between its first
snapshot (its spawn step) and its completion snapshot. For each run:

* ``Ne`` = completed vehicles with completion step ``> warmup`` and
  ``T < --t-max``,
* ``Nu`` = vehicles still active at the end of the run
  (``totalSpawned - totalCompleted`` from the summary row),
* ``Ntotal = Ne + Nu``.

T bins are shown only up to ``--t-max`` (300 steps by default, rounded up to a
whole bin). Completions at or above that cap are excluded from the graph and
from the denominator; their count is reported on the console. T bins are
normalized as ``count / Ntotal`` and the rightmost unfinished bin as
``Nu / Ntotal``. Every curve therefore sums to 1, and configurations that get
stuck are shown as a right-hand bin instead of being skipped. Repetitions of
one configuration are averaged bin-by-bin with equal weight; error bars show
±1 sample SD.

Use ``--curves`` for the parameter drawn as separate polygons and ``--facet-by``
for parameters that create separate graphs (same layout style as the N-vs-t
faceted plots).
"""

import argparse
import math
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt

from sweep_curve_support import (
    display_name,
    is_sweep_csv,
    load_travel_times,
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
                f"{role} parameter {parameter!r} is also the curves parameter."
            )
        if parameter not in data["varying_parameters"]:
            raise ValueError(f"{role} parameter {parameter!r} is constant across all runs.")
        if parameter not in resolved:
            resolved.append(parameter)
    return [parameter for parameter in data["varying_parameters"] if parameter in resolved]


def _assign_roles(requested_facets, data):
    curve_parameter = data["parameter"]
    if requested_facets:
        facets = _resolve_parameters(requested_facets, data, "Facet")
    else:
        facets = [
            parameter for parameter in data["varying_parameters"]
            if parameter != curve_parameter
        ]
    assigned = {curve_parameter, *facets}
    extra_curve_parameters = [
        parameter for parameter in data["varying_parameters"]
        if parameter not in assigned
    ]
    return facets, extra_curve_parameters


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


def _curve_groups(points, curve_parameter, extra_curve_parameters):
    groups = {}
    for point in points:
        key = (point["params"][curve_parameter],) + tuple(
            point["params"][parameter] for parameter in extra_curve_parameters
        )
        groups.setdefault(key, []).append(point)
    curves = []
    for key in sorted(groups):
        curve_value = key[0]
        extras = _params_dict(extra_curve_parameters, key[1:])
        curves.append((curve_value, extras, groups[key][0]))
    return curves


def _bin_edges(bin_size, t_max):
    """Return global T edges from zero to ``t_max`` rounded up to a bin."""
    if bin_size <= 0:
        raise ValueError("bin size must be positive")
    if t_max <= 0:
        raise ValueError("T maximum must be positive")
    upper = ((int(t_max) + bin_size - 1) // bin_size) * bin_size
    return list(range(0, upper + bin_size, bin_size))


def _run_distribution(run, edges):
    """Return normalized T bins, unfinished fraction and hidden count.

    Times at or above the last edge are excluded from both the histogram and
    the denominator. The fractions are ``None`` only when the run has no
    displayed completion and no unfinished vehicle.
    """
    counts = [0] * (len(edges) - 1)
    hidden = 0
    bin_width = edges[1] - edges[0]
    for travel_time in run["travel_times"]:
        if travel_time >= edges[-1]:
            hidden += 1
            continue
        index = int(travel_time // bin_width)
        counts[index] += 1

    ne = sum(counts)
    nu = run["unfinished_count"]
    total = ne + nu
    if total <= 0:
        return None, hidden
    return ([count / total for count in counts], nu / total), hidden


def _sample_std(values, mean):
    if len(values) < 2:
        return None
    variance = sum((value - mean) ** 2 for value in values) / (len(values) - 1)
    return math.sqrt(variance)


def aggregate_t_distributions(runs, edges, curve_parameter):
    """Aggregate per-run fractions into configuration points.

    Returns ``(points, skipped_runs, used_runs, hidden_completions)``.
    ``skipped_runs`` counts runs with neither a displayed completion nor an
    unfinished vehicle. Each point stores mean and sample SD for T bins and
    the unfinished bin.
    """
    groups = {}
    for run in runs:
        groups.setdefault(run["configuration_key"], []).append(run)

    points = []
    skipped_runs = 0
    used_runs = 0
    hidden_completions = 0
    for grouped_runs in groups.values():
        reference = grouped_runs[0]["params"]
        t_fractions = []
        unfinished_fractions = []
        total_displayed = 0
        total_unfinished = 0
        for run in grouped_runs:
            if run["params"] != reference:
                raise ValueError("Runs in one configuration define different parameters.")
            fractions, hidden = _run_distribution(run, edges)
            hidden_completions += hidden
            if fractions is None:
                skipped_runs += 1
                continue
            t, unfinished = fractions
            t_fractions.append(t)
            unfinished_fractions.append(unfinished)
            total_displayed += sum(
                travel_time < edges[-1] for travel_time in run["travel_times"]
            )
            total_unfinished += run["unfinished_count"]
        if not t_fractions:
            continue
        used_runs += len(t_fractions)

        bin_count = len(edges) - 1
        means = [
            sum(values[i] for values in t_fractions) / len(t_fractions)
            for i in range(bin_count)
        ]
        stds = [
            _sample_std([values[i] for values in t_fractions], means[i])
            for i in range(bin_count)
        ]
        unfinished_mean = sum(unfinished_fractions) / len(unfinished_fractions)
        points.append(
            {
                "params": dict(reference),
                "mean": means,
                "std": stds,
                "unfinished": unfinished_mean,
                "unfinished_std": _sample_std(unfinished_fractions, unfinished_mean),
                "samples": len(t_fractions),
                "total_displayed": total_displayed,
                "total_unfinished": total_unfinished,
            }
        )
    return points, skipped_runs, used_runs, hidden_completions


def _curve_label(curve_parameter, curve_value, extras):
    rendered = f"{curve_value:g}" if isinstance(curve_value, float) else str(curve_value)
    parts = [f"{display_name(curve_parameter)} = {rendered}"]
    for name, value in extras.items():
        rendered_extra = f"{value:g}" if isinstance(value, float) else str(value)
        parts.append(f"{display_name(name)} = {rendered_extra}")
    return ", ".join(parts)


def _draw_graph(curves, curve_parameter, edges, output_path, title, warmup, bin_size, y_max=None):
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure, axes = plt.subplots(figsize=(10, 5.5), constrained_layout=True)
    color_map = plt.get_cmap("viridis")
    denominator = max(len(curves) - 1, 1)
    bin_width = edges[1] - edges[0]
    midpoints = [(edges[i] + edges[i + 1]) / 2 for i in range(len(edges) - 1)]
    polygon_x = [edges[0] - bin_width / 2, *midpoints, edges[-1] + bin_width / 2]
    unfinished_x = edges[-1] + 1.5 * bin_width
    bar_width = bin_width / max(len(curves), 1) * 0.8

    def draw_bar(x, value, std, color, index):
        bar_x = x + (index - (len(curves) - 1) / 2) * bar_width
        axes.bar(
            bar_x,
            value,
            width=bar_width,
            color=color,
            edgecolor=color,
            hatch="..",
            alpha=0.75,
            zorder=3,
        )
        if std is not None:
            axes.errorbar(
                bar_x,
                value,
                yerr=std,
                fmt="none",
                ecolor=color,
                elinewidth=1,
                capsize=3,
                alpha=0.8,
                zorder=4,
            )

    for index, (curve_value, extras, point) in enumerate(curves):
        color = color_map(index / denominator)
        means = point["mean"]
        axes.plot(
            polygon_x,
            [0.0, *means, 0.0],
            marker="o",
            markevery=slice(1, -1),
            color=color,
            linewidth=1.5,
            label=_curve_label(curve_parameter, curve_value, extras),
        )
        stds = point["std"]
        if any(s is not None for s in stds):
            err = [0.0, *(s if s is not None else 0.0 for s in stds), 0.0]
            axes.errorbar(
                polygon_x,
                [0.0, *means, 0.0],
                yerr=err,
                fmt="none",
                ecolor=color,
                elinewidth=1,
                capsize=3,
                alpha=0.8,
            )

        draw_bar(unfinished_x, point["unfinished"], point["unfinished_std"], color, index)

    axes.axvline(
        edges[-1] + bin_width,
        color="0.65",
        linestyle="--",
        linewidth=0.8,
        zorder=1,
    )
    axes.set_title(title)
    axes.set_xlabel(f"tfi - t0i")
    axes.set_ylabel("Fraction of displayed vehicles (T + unfinished)")
    axes.set_xlim(polygon_x[0], edges[-1] + 2 * bin_width)
    if y_max is not None:
        axes.set_ylim(0, max(0.01, y_max) * 1.05)
    else:
        axes.set_ylim(bottom=0)

    ticks = [tick for tick in axes.get_xticks() if polygon_x[0] <= tick <= edges[-1]]
    ticks.append(unfinished_x)
    axes.set_xticks(ticks)
    axes.set_xticklabels([f"{tick:g}" for tick in ticks[:-1]] + ["unfinished"])

    axes.grid(True, alpha=0.3)
    axes.legend(title=display_name(curve_parameter), fontsize="small")

    figure.savefig(output_path, dpi=160)
    plt.close(figure)


def plot_t_frequency_polygons(
    data,
    curve_parameter,
    facet_parameters,
    extra_curve_parameters,
    edges,
    output_dir,
    title,
    warmup,
    bin_size,
    share_y,
):
    points, skipped_runs, used_runs, hidden_completions = aggregate_t_distributions(
        data["runs"], edges, curve_parameter
    )
    if not points:
        return [], skipped_runs, used_runs, hidden_completions

    y_max = None
    if share_y:
        y_max = 0.0
        for point in points:
            for mean, std in zip(point["mean"], point["std"]):
                y_max = max(y_max, mean + (std or 0.0))
            y_max = max(
                y_max,
                point["unfinished"] + (point["unfinished_std"] or 0.0),
            )

    output_dir.mkdir(parents=True, exist_ok=True)
    saved_paths = []
    for facet_values, facet_points in _group_points(points, facet_parameters):
        curves = _curve_groups(facet_points, curve_parameter, extra_curve_parameters)
        graph_title = title or "T frequency polygon with unfinished"
        facet_text = parameters_label(facet_values, facet_parameters)
        if facet_text:
            graph_title = f"{graph_title} - {facet_text}"
        if facet_parameters:
            output_path = output_dir / f"{parameters_slug(facet_values, facet_parameters)}.png"
        else:
            output_path = output_dir / f"t-frequency-polygon-{display_name(curve_parameter)}.png"
        _draw_graph(
            curves,
            curve_parameter,
            edges,
            output_path,
            graph_title,
            warmup,
            bin_size,
            y_max,
        )
        saved_paths.append(output_path)
    return saved_paths, skipped_runs, used_runs, hidden_completions


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Sweep CSV produced by the simulator.")
    parser.add_argument(
        "--curves",
        required=True,
        help="Parameter drawn as separate polygons (e.g. pgen, vmax, n_ant, vmin).",
    )
    parser.add_argument(
        "--warmup",
        type=int,
        default=800,
        help="Only count completions with step > this value (default: 800).",
    )
    parser.add_argument(
        "--bin-size",
        type=int,
        default=20,
        help="T bin width in steps (default: 20).",
    )
    parser.add_argument(
        "--t-max",
        type=int,
        default=300,
        help="Highest visible T value; rounded up to a bin boundary (default: 300).",
    )
    parser.add_argument(
        "--facet-by",
        nargs="+",
        help="Parameters whose combinations become separate graphs.",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        help="Output folder for graphs; defaults to output/t-frequency-polygon.",
    )
    parser.add_argument("--share-y", action="store_true", help="Use the same Y range in every graph.")
    parser.add_argument("--title")
    args = parser.parse_args()

    if args.warmup < 0:
        parser.error("--warmup must be non-negative.")
    if args.bin_size <= 0:
        parser.error("--bin-size must be a positive integer.")
    if args.t_max <= 0:
        parser.error("--t-max must be a positive integer.")

    try:
        if not is_sweep_csv(args.csv):
            raise ValueError("This script expects a sweep CSV with recordType and runId columns.")

        data = load_travel_times(args.csv, args.curves, minimum_step=args.warmup)
        facet_parameters, extra_curve_parameters = _assign_roles(args.facet_by, data)

        # Fixed global edges keep every graph focused on the same T range.
        edges = _bin_edges(args.bin_size, args.t_max)

        output_dir = args.output_dir or Path("output", "t-frequency-polygon")
        saved_paths, skipped_runs, used_runs, hidden_completions = plot_t_frequency_polygons(
            data,
            data["parameter"],
            facet_parameters,
            extra_curve_parameters,
            edges,
            output_dir,
            args.title,
            args.warmup,
            args.bin_size,
            args.share_y,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    if not saved_paths:
        print("No runs with displayed completions or unfinished vehicles; nothing to plot.")
        return
    if hidden_completions:
        print(
            f"Note: excluded {hidden_completions} completion(s) with "
            f"T >= {edges[-1]} from the plotted distributions."
        )
    if skipped_runs:
        print(
            f"Note: skipped {skipped_runs} run(s) with neither a displayed "
            "completion nor an unfinished vehicle."
        )
    print(f"Used {used_runs} run(s) with displayed completions or unfinished vehicles.")
    print(f"Saved {len(saved_paths)} graph(s) to {saved_paths[0].parent.resolve()}")


if __name__ == "__main__":
    main()
