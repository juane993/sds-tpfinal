#!/usr/bin/env python3
"""Create HTML and MP4 animations from per-vehicle simulation CSV data."""

import argparse
import csv
import math
from collections import defaultdict
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import imageio_ffmpeg
import matplotlib.pyplot as plt
import numpy as np
from matplotlib.animation import FuncAnimation
from matplotlib.lines import Line2D
from matplotlib.patches import Circle, Polygon, Wedge

matplotlib.rcParams["animation.ffmpeg_path"] = imageio_ffmpeg.get_ffmpeg_exe()


ARM_ANGLES = {
    "N": math.pi / 2,
    "E": 0,
    "S": -math.pi / 2,
    "W": math.pi,
}
DESTINATION_COLORS = {
    "N": "#d62728",
    "E": "#1f77b4",
    "S": "#2ca02c",
    "W": "#9467bd",
}
ROAD_LANE_OFFSETS = {
    "approach": {"outer": 0.75, "inner": 1.75},
    "exit": {"outer": -0.75, "inner": -1.75},
}
VEHICLE_MARKER_AREA = 24
REQUIRED_COLUMNS = {
    "step",
    "vehicleId",
    "segment",
    "arm",
    "lane",
    "position",
    "velocity",
    "origin",
    "destination",
    "completed",
}


def load_vehicle_records(csv_path):
    records_by_step = defaultdict(list)
    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        missing_columns = REQUIRED_COLUMNS.difference(reader.fieldnames or [])
        if missing_columns:
            raise ValueError(f"CSV is missing required columns: {', '.join(sorted(missing_columns))}")

        for line_number, row in enumerate(reader, start=2):
            try:
                record = {
                    "step": int(row["step"]),
                    "vehicle_id": int(row["vehicleId"]),
                    "segment": row["segment"].lower(),
                    "arm": row["arm"],
                    "lane": row["lane"].lower(),
                    "position": int(row["position"]),
                    "velocity": int(row["velocity"]),
                    "origin": row["origin"],
                    "destination": row["destination"],
                    "completed": row["completed"].lower() == "true",
                }
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid vehicle record on CSV line {line_number}.") from error

            if record["segment"] not in {"approach", "ring", "exit"}:
                raise ValueError(f"Unknown segment on CSV line {line_number}: {record['segment']}")
            if record["lane"] not in {"outer", "inner"}:
                raise ValueError(f"Unknown lane on CSV line {line_number}: {record['lane']}")
            if record["origin"] not in ARM_ANGLES or record["destination"] not in ARM_ANGLES:
                raise ValueError(f"Invalid origin or destination on CSV line {line_number}.")
            if record["segment"] == "ring":
                if record["arm"]:
                    raise ValueError(f"Ring vehicle must not have an arm on CSV line {line_number}.")
            elif record["arm"] not in ARM_ANGLES:
                raise ValueError(f"Invalid road arm on CSV line {line_number}: {record['arm']}")
            if record["completed"] and record["segment"] != "exit":
                raise ValueError(f"Completed vehicle must be on an exit on CSV line {line_number}.")
            records_by_step[record["step"]].append(record)

    if not records_by_step:
        raise ValueError("CSV contains no vehicle records to animate.")
    return records_by_step


def position_to_xy(record, radii, lane_cells_total, ring_cells):
    lane_radius = radii[record["lane"]]
    if record["segment"] == "ring":
        angle = math.pi / 2 - 2 * math.pi * record["position"] / ring_cells[record["lane"]]
        radius = lane_radius
        lateral_offset = 0
    else:
        angle = ARM_ANGLES[record["arm"]]
        if record["segment"] == "approach":
            distance_to_ring = lane_cells_total - 1 - record["position"]
            radius = lane_radius + distance_to_ring
            taper = min(1, distance_to_ring / 2)
        else:
            radius = lane_radius + record["position"]
            taper = min(1, record["position"] / 2)
        lateral_offset = ROAD_LANE_OFFSETS[record["segment"]][record["lane"]] * taper

    radial_x = math.cos(angle)
    radial_y = math.sin(angle)
    tangent_x = -radial_y
    tangent_y = radial_x
    return (
        radius * radial_x + lateral_offset * tangent_x,
        radius * radial_y + lateral_offset * tangent_y,
    )


def create_animation(
    records_by_step,
    output_path,
    mp4_output_path,
    lane_cells_total,
    inner_cells,
    outer_cells,
    interval_ms,
):
    output_path.parent.mkdir(parents=True, exist_ok=True)
    mp4_output_path.parent.mkdir(parents=True, exist_ok=True)
    ring_cells = {"inner": inner_cells, "outer": outer_cells}
    radii = {lane: count / (2 * math.pi) for lane, count in ring_cells.items()}
    outer_radius = radii["outer"]
    extent = outer_radius + lane_cells_total + 2

    figure, axes = plt.subplots(figsize=(8, 8))
    axes.set_aspect("equal")
    axes.set_xlim(-extent, extent)
    axes.set_ylim(-extent, extent)
    axes.axis("off")
    axes.set_title("Roundabout traffic by timestep")

    carriageway_width = 2.2
    road_start = radii["outer"] - 1.4
    road_end = extent - 0.8
    for arm, angle in ARM_ANGLES.items():
        radial = np.array([math.cos(angle), math.sin(angle)])
        tangent = np.array([-radial[1], radial[0]])
        for direction, offset in (("approach", 1.25), ("exit", -1.25)):
            center_start = road_start * radial + offset * tangent
            center_end = road_end * radial + offset * tangent
            half_width = carriageway_width / 2
            road_polygon = np.array(
                [
                    center_start - half_width * tangent,
                    center_end - half_width * tangent,
                    center_end + half_width * tangent,
                    center_start + half_width * tangent,
                ]
            )
            axes.add_patch(
                Polygon(road_polygon, closed=True, facecolor="#50545a", edgecolor="none", zorder=0)
            )
            axes.plot(
                [center_start[0], center_end[0]],
                [center_start[1], center_end[1]],
                color="#d9d9d9",
                linewidth=0.8,
                linestyle=(0, (5, 5)),
                zorder=1,
            )
            for edge_offset in (-half_width, half_width):
                edge_start = center_start + edge_offset * tangent
                edge_end = center_end + edge_offset * tangent
                axes.plot(
                    [edge_start[0], edge_end[0]],
                    [edge_start[1], edge_end[1]],
                    color="#eeeeee",
                    linewidth=0.8,
                    zorder=1,
                )

        axes.text(
            (road_end + 0.7) * radial[0],
            (road_end + 0.7) * radial[1],
            arm,
            ha="center",
            va="center",
        )

    radial_gap = radii["outer"] - radii["inner"]
    ring_lane_width = min(1.0, radial_gap * 0.9)
    for lane in ("outer", "inner"):
        axes.add_patch(
            Wedge(
                (0, 0),
                radii[lane] + ring_lane_width / 2,
                0,
                360,
                width=ring_lane_width,
                facecolor="#50545a",
                edgecolor="#eeeeee",
                linewidth=1,
                zorder=2,
            )
        )
        axes.add_patch(
            Circle((0, 0), radii[lane], fill=False, color="#d9d9d9", linewidth=0.7, zorder=2)
        )

    lane_scatters = {
        "outer": axes.scatter([], [], marker="o", edgecolors="black", zorder=3),
        "inner": axes.scatter([], [], marker="s", edgecolors="black", zorder=3),
    }
    completed_scatter = axes.scatter([], [], marker="x", color="black", zorder=4)
    legend = [
        Line2D(
            [0],
            [0],
            marker="o",
            linestyle="",
            markerfacecolor=color,
            markeredgecolor="black",
            label=f"Destination {arm}",
        )
        for arm, color in DESTINATION_COLORS.items()
    ]
    axes.legend(handles=legend, loc="upper right", fontsize="small")

    def update(step):
        vehicles = records_by_step.get(step, [])
        for lane, scatter in lane_scatters.items():
            lane_vehicles = [vehicle for vehicle in vehicles if vehicle["lane"] == lane and not vehicle["completed"]]
            coordinates = [
                position_to_xy(vehicle, radii, lane_cells_total, ring_cells)
                for vehicle in lane_vehicles
            ]
            scatter.set_offsets(np.asarray(coordinates, dtype=float).reshape((-1, 2)))
            scatter.set_facecolors([DESTINATION_COLORS[vehicle["destination"]] for vehicle in lane_vehicles])
            scatter.set_sizes([VEHICLE_MARKER_AREA] * len(lane_vehicles))

        completed = [vehicle for vehicle in vehicles if vehicle["completed"]]
        completed_coordinates = [
            position_to_xy(vehicle, radii, lane_cells_total, ring_cells)
            for vehicle in completed
        ]
        completed_scatter.set_offsets(np.asarray(completed_coordinates, dtype=float).reshape((-1, 2)))
        axes.set_title(f"Roundabout traffic - step {step} - vehicles {len(vehicles)}")
        return (*lane_scatters.values(), completed_scatter)

    animation = FuncAnimation(
        figure,
        update,
        frames=range(max(records_by_step) + 1),
        interval=interval_ms,
        blit=False,
        repeat=False,
    )
    fps = max(1, round(1000 / interval_ms))
    animation.save(mp4_output_path, writer="ffmpeg", fps=fps)
    animation_html = animation.to_jshtml(fps=fps, default_mode="once")
    page = (
        "<!doctype html><html><head><meta charset=\"utf-8\">"
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
        "<title>Roundabout traffic animation</title></head><body>"
        "<p>Each arm shows separate two-lane approach and exit carriageways. "
        "Color shows destination, marker shape shows ring lane, and an X marks a completed trip.</p>"
        f"{animation_html}</body></html>"
    )
    output_path.write_text(page, encoding="utf-8")
    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory CSV produced by the simulator.")
    parser.add_argument("--output", type=Path, default=Path("output", "roundabout-animation.html"))
    parser.add_argument("--mp4-output", type=Path, default=Path("output", "roundabout-animation.mp4"))
    parser.add_argument("--lane-cells-total", type=int, default=8)
    parser.add_argument("--ring-cells-total", type=int, default=100)
    parser.add_argument("--outer-radius-ratio", type=float, default=1.2)
    parser.add_argument("--interval-ms", type=int, default=150)
    args = parser.parse_args()

    if args.lane_cells_total < 2:
        parser.error("--lane-cells-total must be at least 2")
    if args.ring_cells_total < 8:
        parser.error("--ring-cells-total must be at least 8")
    if not math.isfinite(args.outer_radius_ratio) or args.outer_radius_ratio <= 1:
        parser.error("--outer-radius-ratio must be greater than 1")
    if args.interval_ms < 1:
        parser.error("--interval-ms must be positive")

    outer_cells = math.floor(
        args.ring_cells_total * args.outer_radius_ratio / (1 + args.outer_radius_ratio) + 0.5
    )
    inner_cells = args.ring_cells_total - outer_cells
    if min(inner_cells, outer_cells) < 4:
        parser.error("The ring configuration must leave at least 4 cells in each lane")

    try:
        records_by_step = load_vehicle_records(args.csv)
        create_animation(
            records_by_step,
            args.output,
            args.mp4_output,
            args.lane_cells_total,
            inner_cells,
            outer_cells,
            args.interval_ms,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"HTML animation saved to {args.output.resolve()}")
    print(f"MP4 animation saved to {args.mp4_output.resolve()}")


if __name__ == "__main__":
    main()
