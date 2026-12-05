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
ROAD_CENTER_OFFSETS = {
    "approach": 1.25,
    "exit": -1.25,
}
ARM_SEGMENT_CELLS = 8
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
    if record["segment"] == "ring":
        lane_radius = radii[record["lane"]]
        # Ring positions increase counterclockwise (N -> W -> S -> E).
        angle = math.pi / 2 + 2 * math.pi * record["position"] / ring_cells[record["lane"]]
        radius = lane_radius
        lateral_offset = 0
    else:
        angle = ARM_ANGLES[record["arm"]]
        road_radius = (radii["inner"] + radii["outer"]) / 2
        if record["segment"] == "approach":
            distance_to_ring = lane_cells_total - 1 - record["position"]
            radius = road_radius + distance_to_ring
        else:
            radius = road_radius + record["position"]
        lateral_offset = ROAD_CENTER_OFFSETS[record["segment"]]

    radial_x = math.cos(angle)
    radial_y = math.sin(angle)
    tangent_x = -radial_y
    tangent_y = radial_x
    return (
        radius * radial_x + lateral_offset * tangent_x,
        radius * radial_y + lateral_offset * tangent_y,
    )


def build_frame_specs(max_step, frames_per_step):
    """Return (step, fraction) pairs, interpolating towards the next CSV step."""
    specs = []
    for step in range(max_step + 1):
        subframes = 1 if step == max_step else frames_per_step
        for subframe in range(subframes):
            fraction = subframe / frames_per_step if subframe else 0.0
            specs.append((step, fraction))
    return specs


def interpolate_xy(previous, current, fraction, radii, lane_cells_total, ring_cells):
    """Interpolate between two records, including ring wrap-around and lane changes."""
    if previous["segment"] == "ring" and current["segment"] == "ring":
        start_angle = (
            math.pi / 2
            + 2 * math.pi * previous["position"] / ring_cells[previous["lane"]]
        )
        end_angle = (
            math.pi / 2
            + 2 * math.pi * current["position"] / ring_cells[current["lane"]]
        )
        angle_delta = (end_angle - start_angle + math.pi) % (2 * math.pi) - math.pi
        angle = start_angle + angle_delta * fraction
        start_radius = radii[previous["lane"]]
        end_radius = radii[current["lane"]]
        radius = start_radius + (end_radius - start_radius) * fraction
        return radius * math.cos(angle), radius * math.sin(angle)

    if previous["segment"] == current["segment"] and previous["arm"] == current["arm"]:
        interpolated = dict(previous)
        interpolated["position"] = (
            previous["position"] + (current["position"] - previous["position"]) * fraction
        )
        return position_to_xy(interpolated, radii, lane_cells_total, ring_cells)

    start = position_to_xy(previous, radii, lane_cells_total, ring_cells)
    end = position_to_xy(current, radii, lane_cells_total, ring_cells)
    return (
        start[0] + (end[0] - start[0]) * fraction,
        start[1] + (end[1] - start[1]) * fraction,
    )


def frame_vehicles(
    step,
    fraction,
    records_by_step,
    radii,
    lane_cells_total,
    ring_cells,
):
    """Build drawable vehicles for one rendered frame."""
    if fraction == 0:
        vehicles = []
        for record in records_by_step.get(step, []):
            x, y = position_to_xy(record, radii, lane_cells_total, ring_cells)
            vehicles.append(
                {
                    "lane": record["lane"],
                    "destination": record["destination"],
                    "completed": record["completed"],
                    "x": x,
                    "y": y,
                }
            )
        return vehicles

    previous_records = {
        record["vehicle_id"]: record for record in records_by_step.get(step, [])
    }
    next_records = {
        record["vehicle_id"]: record for record in records_by_step.get(step + 1, [])
    }
    vehicles = []
    for vehicle_id in previous_records.keys() | next_records.keys():
        previous = previous_records.get(vehicle_id)
        current = next_records.get(vehicle_id)
        if previous is None:
            # Vehicles that spawn in the next CSV step appear on that exact step.
            continue

        x, y = interpolate_xy(
            previous,
            current if current is not None else previous,
            fraction,
            radii,
            lane_cells_total,
            ring_cells,
        )
        target = current if current is not None else previous
        lane = target["lane"]
        if (
            current is not None
            and previous["segment"] == "ring"
            and current["segment"] == "ring"
            and previous["lane"] != current["lane"]
        ):
            lane = previous["lane"] if fraction < 0.5 else current["lane"]
        vehicles.append(
            {
                "lane": lane,
                "destination": target["destination"],
                "completed": False if current is not None else previous["completed"],
                "x": x,
                "y": y,
            }
        )
    return vehicles


def create_animation(
    records_by_step,
    output_path,
    mp4_output_path,
    lane_cells_total,
    inner_cells,
    outer_cells,
    interval_ms,
    frames_per_step,
    slowdown,
    write_html=True,
):
    if write_html:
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
        for offset in ROAD_CENTER_OFFSETS.values():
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

    def update(frame_spec):
        step, fraction = frame_spec
        vehicles = frame_vehicles(
            step,
            fraction,
            records_by_step,
            radii,
            lane_cells_total,
            ring_cells,
        )
        for lane, scatter in lane_scatters.items():
            lane_vehicles = [vehicle for vehicle in vehicles if vehicle["lane"] == lane and not vehicle["completed"]]
            coordinates = [(vehicle["x"], vehicle["y"]) for vehicle in lane_vehicles]
            scatter.set_offsets(np.asarray(coordinates, dtype=float).reshape((-1, 2)))
            scatter.set_facecolors([DESTINATION_COLORS[vehicle["destination"]] for vehicle in lane_vehicles])
            scatter.set_sizes([VEHICLE_MARKER_AREA] * len(lane_vehicles))

        completed = [vehicle for vehicle in vehicles if vehicle["completed"]]
        completed_coordinates = [(vehicle["x"], vehicle["y"]) for vehicle in completed]
        completed_scatter.set_offsets(np.asarray(completed_coordinates, dtype=float).reshape((-1, 2)))
        if fraction == 0:
            step_label = str(step)
        else:
            subframe = round(fraction * frames_per_step)
            step_label = f"{step} ({subframe}/{frames_per_step})"
        axes.set_title(f"Roundabout traffic - step {step_label} - vehicles {len(vehicles)}")
        return (*lane_scatters.values(), completed_scatter)

    frame_specs = build_frame_specs(max(records_by_step), frames_per_step)
    playback_frames = [
        frame_spec for frame_spec in frame_specs for _ in range(slowdown)
    ]
    animation = FuncAnimation(
        figure,
        update,
        frames=playback_frames,
        interval=interval_ms,
        blit=False,
        repeat=False,
    )
    fps = max(1, round(1000 / interval_ms))
    animation.save(mp4_output_path, writer="ffmpeg", fps=fps)
    if write_html:
        animation_html = animation.to_jshtml(fps=fps, default_mode="once")
        page = (
            "<!doctype html><html><head><meta charset=\"utf-8\">"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            "<title>Roundabout traffic animation</title></head><body>"
            "<p>Each arm shows one inbound and one outbound lane. "
            "Color shows destination, marker shape shows assigned ring lane, "
            "and an X marks a completed trip.</p>"
            f"{animation_html}</body></html>"
        )
        output_path.write_text(page, encoding="utf-8")
    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="Vehicle trajectory CSV produced by the simulator.")
    parser.add_argument("--output", type=Path, default=Path("output", "roundabout-animation.html"))
    parser.add_argument("--mp4-output", type=Path, default=Path("output", "roundabout-animation.mp4"))
    parser.add_argument("--outer-ring-cells", type=int, default=100)
    parser.add_argument("--outer-radius-ratio", type=float, default=1.2)
    parser.add_argument(
        "--interval-ms",
        type=int,
        default=150,
        help="Delay between rendered frames in milliseconds.",
    )
    parser.add_argument(
        "--frames-per-step",
        type=int,
        default=1,
        help="Frames rendered per CSV step; values above 1 interpolate between snapshots.",
    )
    parser.add_argument(
        "--slowdown",
        type=int,
        default=1,
        help="Repeat every rendered frame this many times to slow playback.",
    )
    parser.add_argument(
        "--no-html",
        action="store_true",
        help="Skip HTML generation and write only the MP4 animation.",
    )
    args = parser.parse_args()

    if args.outer_ring_cells < 4:
        parser.error("--outer-ring-cells must be at least 4")
    if not math.isfinite(args.outer_radius_ratio) or args.outer_radius_ratio <= 1:
        parser.error("--outer-radius-ratio must be greater than 1")
    if args.interval_ms < 1:
        parser.error("--interval-ms must be positive")
    if args.frames_per_step < 1:
        parser.error("--frames-per-step must be at least 1")
    if args.slowdown < 1:
        parser.error("--slowdown must be at least 1")

    outer_cells = args.outer_ring_cells
    inner_cells = math.floor(outer_cells / args.outer_radius_ratio + 0.5)
    if min(inner_cells, outer_cells) < 4:
        parser.error("The ring configuration must leave at least 4 cells in each lane")

    try:
        records_by_step = load_vehicle_records(args.csv)
        create_animation(
            records_by_step,
            args.output,
            args.mp4_output,
            ARM_SEGMENT_CELLS,
            inner_cells,
            outer_cells,
            args.interval_ms,
            args.frames_per_step,
            args.slowdown,
            not args.no_html,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    if not args.no_html:
        print(f"HTML animation saved to {args.output.resolve()}")
    print(f"MP4 animation saved to {args.mp4_output.resolve()}")


if __name__ == "__main__":
    main()
