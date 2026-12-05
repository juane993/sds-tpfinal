#!/usr/bin/env python3
"""Animate a CSV produced by the isolated ihateu simulation.

The simulation stores one row per car and step:

    step,carId,x,y,speed,phase,origin,destination,completed

Cars on the ring use ``x`` as the ring cell (0..99) and ``y = 1``. Cars on an
approach or exit lane keep the arm column in ``x`` and use ``y`` as the
distance from the ring. This script maps that grid to polar coordinates so the
result looks like a roundabout with radial entry/exit lanes.
"""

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
from matplotlib.patches import Circle, Wedge

matplotlib.rcParams["animation.ffmpeg_path"] = imageio_ffmpeg.get_ffmpeg_exe()
# The HTML writer embeds every frame; allow longer simulations before dropping frames.
matplotlib.rcParams["animation.embed_limit"] = 200.0


REQUIRED_COLUMNS = {
    "step",
    "carId",
    "x",
    "y",
    "speed",
    "phase",
    "origin",
    "destination",
    "completed",
}
PHASES = ("APPROACH", "RING", "EXIT")
PHASE_MARKERS = {"APPROACH": "^", "RING": "o", "EXIT": "v"}
DESTINATION_COLORS = ("#1f77b4", "#d62728", "#2ca02c", "#9467bd")
MARKER_AREA = 34
RING_BAND_WIDTH = 1.0
ARM_COUNT = 4


def load_records(csv_path, ring_cells):
    """Read and validate the ihateu CSV, grouped by step."""
    records_by_step = defaultdict(list)
    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        missing = REQUIRED_COLUMNS.difference(reader.fieldnames or [])
        if missing:
            raise ValueError(
                f"CSV is missing required columns: {', '.join(sorted(missing))}"
            )

        for line_number, row in enumerate(reader, start=2):
            try:
                record = {
                    "step": int(row["step"]),
                    "car_id": int(row["carId"]),
                    "x": int(row["x"]),
                    "y": int(row["y"]),
                    "speed": int(row["speed"]),
                    "phase": row["phase"].upper(),
                    "origin": int(row["origin"]),
                    "destination": int(row["destination"]),
                    "completed": row["completed"].lower() == "true",
                }
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(
                    f"Invalid simulation record on CSV line {line_number}."
                ) from error

            if record["phase"] not in PHASES:
                raise ValueError(
                    f"Unknown phase on CSV line {line_number}: {record['phase']}"
                )
            if not 0 <= record["x"] < ring_cells:
                raise ValueError(
                    f"x out of range on CSV line {line_number}: {record['x']}"
                )
            if not 0 <= record["y"]:
                raise ValueError(
                    f"Negative y on CSV line {line_number}: {record['y']}"
                )
            if not 0 <= record["origin"] < ARM_COUNT:
                raise ValueError(
                    f"Invalid origin on CSV line {line_number}: {record['origin']}"
                )
            if not 0 <= record["destination"] < ARM_COUNT:
                raise ValueError(
                    f"Invalid destination on CSV line {line_number}: "
                    f"{record['destination']}"
                )

            records_by_step[record["step"]].append(record)

    if not records_by_step:
        raise ValueError("CSV contains no simulation records to animate.")
    return dict(records_by_step)


def radius_for(record, base_radius, cell_size):
    if record["phase"] == "RING":
        return base_radius
    return base_radius + (record["y"] - 1) * cell_size


def position_to_xy(record, ring_cells, base_radius, cell_size):
    angle = 2 * math.pi * record["x"] / ring_cells
    radius = radius_for(record, base_radius, cell_size)
    return radius * math.cos(angle), radius * math.sin(angle)


def interpolate_xy(previous, current, fraction, ring_cells, base_radius, cell_size):
    """Interpolate two snapshots of the same car."""
    if previous["phase"] == "RING" and current["phase"] == "RING":
        start_angle = 2 * math.pi * previous["x"] / ring_cells
        end_angle = 2 * math.pi * current["x"] / ring_cells
        delta = (end_angle - start_angle + math.pi) % (2 * math.pi) - math.pi
        angle = start_angle + delta * fraction
        return base_radius * math.cos(angle), base_radius * math.sin(angle)

    if previous["phase"] == current["phase"] and previous["x"] == current["x"]:
        angle = 2 * math.pi * previous["x"] / ring_cells
        start_radius = radius_for(previous, base_radius, cell_size)
        end_radius = radius_for(current, base_radius, cell_size)
        radius = start_radius + (end_radius - start_radius) * fraction
        return radius * math.cos(angle), radius * math.sin(angle)

    start = position_to_xy(previous, ring_cells, base_radius, cell_size)
    end = position_to_xy(current, ring_cells, base_radius, cell_size)
    return (
        start[0] + (end[0] - start[0]) * fraction,
        start[1] + (end[1] - start[1]) * fraction,
    )


def build_frame_specs(steps, frames_per_step):
    """Return (step, fraction) pairs, interpolating towards the next step."""
    specs = []
    last_index = len(steps) - 1
    for index, step in enumerate(steps):
        subframes = 1 if index == last_index else frames_per_step
        for subframe in range(subframes):
            fraction = subframe / frames_per_step if subframe else 0.0
            specs.append((step, fraction))
    return specs


def frame_vehicles(step, fraction, records_by_step, ring_cells, base_radius, cell_size):
    if fraction == 0:
        vehicles = []
        for record in records_by_step.get(step, []):
            x, y = position_to_xy(record, ring_cells, base_radius, cell_size)
            vehicles.append(
                {
                    "phase": record["phase"],
                    "destination": record["destination"],
                    "completed": record["completed"],
                    "x": x,
                    "y": y,
                }
            )
        return vehicles

    previous_records = {
        record["car_id"]: record for record in records_by_step.get(step, [])
    }
    next_records = {
        record["car_id"]: record for record in records_by_step.get(step + 1, [])
    }

    vehicles = []
    for car_id, previous in previous_records.items():
        current = next_records.get(car_id)
        if current is None:
            x, y = position_to_xy(previous, ring_cells, base_radius, cell_size)
            vehicles.append(
                {
                    "phase": previous["phase"],
                    "destination": previous["destination"],
                    "completed": previous["completed"],
                    "x": x,
                    "y": y,
                }
            )
            continue

        x, y = interpolate_xy(
            previous, current, fraction, ring_cells, base_radius, cell_size
        )
        vehicles.append(
            {
                "phase": current["phase"],
                "destination": current["destination"],
                "completed": bool(current["completed"]) and fraction >= 0.5,
                "x": x,
                "y": y,
            }
        )
    return vehicles


def create_animation(
    records_by_step,
    output_path,
    mp4_output_path,
    ring_cells,
    interval_ms,
    frames_per_step,
    slowdown,
    write_html=True,
):
    steps = sorted(records_by_step)
    base_radius = ring_cells / (2 * math.pi)
    cell_size = 1.0
    max_y = max(record["y"] for records in records_by_step.values() for record in records)
    arm_outer_radius = base_radius + max(1, max_y - 1) * cell_size + 0.7
    extent = arm_outer_radius + 1.4

    figure, axes = plt.subplots(figsize=(8, 8))
    axes.set_aspect("equal")
    axes.set_xlim(-extent, extent)
    axes.set_ylim(-extent, extent)
    axes.axis("off")
    axes.set_title("ihateu roundabout traffic")

    # Ring carriageway.
    axes.add_patch(
        Wedge(
            (0, 0),
            base_radius + RING_BAND_WIDTH / 2,
            0,
            360,
            width=RING_BAND_WIDTH,
            facecolor="#4d5158",
            edgecolor="#e6e6e6",
            linewidth=0.8,
            zorder=0,
        )
    )

    # Radial arms. Each arm covers the exit column and the approach column.
    arm_step = ring_cells / ARM_COUNT
    half_angle = 2 * math.pi * 1.05 / ring_cells
    for arm in range(ARM_COUNT):
        center_angle = 2 * math.pi * (arm * arm_step + 0.5) / ring_cells
        axes.add_patch(
            Wedge(
                (0, 0),
                arm_outer_radius,
                math.degrees(center_angle - half_angle),
                math.degrees(center_angle + half_angle),
                width=arm_outer_radius - (base_radius - RING_BAND_WIDTH / 2),
                facecolor="#4d5158",
                edgecolor="none",
                zorder=0,
            )
        )
        for column in (arm * arm_step, arm * arm_step + 1):
            angle = 2 * math.pi * column / ring_cells
            axes.plot(
                [base_radius * math.cos(angle), arm_outer_radius * math.cos(angle)],
                [base_radius * math.sin(angle), arm_outer_radius * math.sin(angle)],
                color="#eeeeee",
                linewidth=0.6,
                linestyle=(0, (4, 3)),
                zorder=1,
            )

    axes.add_patch(
        Circle((0, 0), base_radius - RING_BAND_WIDTH / 2, facecolor="white", zorder=1)
    )

    phase_scatters = {
        phase: axes.scatter(
            [],
            [],
            marker=PHASE_MARKERS[phase],
            s=MARKER_AREA,
            edgecolors="black",
            linewidths=0.5,
            zorder=3,
        )
        for phase in PHASES
    }
    completed_scatter = axes.scatter(
        [], [], marker="x", s=MARKER_AREA + 10, color="#111111", zorder=4
    )

    legend = [
        Line2D(
            [0],
            [0],
            marker="o",
            linestyle="",
            markerfacecolor=color,
            markeredgecolor="black",
            label=f"Destination {destination}",
        )
        for destination, color in enumerate(DESTINATION_COLORS)
    ]
    legend.extend(
        Line2D([0], [0], marker=PHASE_MARKERS[phase], linestyle="", color="black",
               label=phase.title())
        for phase in PHASES
    )
    legend.append(
        Line2D([0], [0], marker="x", linestyle="", color="black", label="Completed")
    )
    axes.legend(handles=legend, loc="upper right", fontsize="small")

    def update(frame_spec):
        step, fraction = frame_spec
        vehicles = frame_vehicles(
            step, fraction, records_by_step, ring_cells, base_radius, cell_size
        )

        for phase, scatter in phase_scatters.items():
            phase_vehicles = [
                vehicle
                for vehicle in vehicles
                if vehicle["phase"] == phase and not vehicle["completed"]
            ]
            coordinates = np.asarray(
                [(vehicle["x"], vehicle["y"]) for vehicle in phase_vehicles],
                dtype=float,
            ).reshape((-1, 2))
            scatter.set_offsets(coordinates)
            scatter.set_facecolors(
                [
                    DESTINATION_COLORS[vehicle["destination"]]
                    for vehicle in phase_vehicles
                ]
            )
            scatter.set_sizes([MARKER_AREA] * len(phase_vehicles))

        completed = [vehicle for vehicle in vehicles if vehicle["completed"]]
        completed_scatter.set_offsets(
            np.asarray(
                [(vehicle["x"], vehicle["y"]) for vehicle in completed], dtype=float
            ).reshape((-1, 2))
        )

        if fraction == 0:
            step_label = str(step)
        else:
            subframe = round(fraction * frames_per_step)
            step_label = f"{step} ({subframe}/{frames_per_step})"
        axes.set_title(
            f"ihateu roundabout - step {step_label} - active cars {len(vehicles) - len(completed)}"
        )
        return (*phase_scatters.values(), completed_scatter)

    frame_specs = build_frame_specs(steps, frames_per_step)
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
    if mp4_output_path is not None:
        mp4_output_path.parent.mkdir(parents=True, exist_ok=True)
        animation.save(mp4_output_path, writer="ffmpeg", fps=fps)

    if write_html:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        animation_html = animation.to_jshtml(fps=fps, default_mode="once")
        page = (
            "<!doctype html><html><head><meta charset=\"utf-8\">"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            "<title>ihateu roundabout animation</title></head><body>"
            "<p>Cars are colored by destination. Marker shape shows the phase "
            "(approach, ring, exit) and an X marks a completed trip.</p>"
            f"{animation_html}</body></html>"
        )
        output_path.write_text(page, encoding="utf-8")

    plt.close(figure)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path, help="CSV produced by ihateu.Main.")
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("output", "ihateu-animation.html"),
        help="HTML output path (ignored with --no-html).",
    )
    parser.add_argument(
        "--mp4-output",
        type=Path,
        default=None,
        help="Optional MP4 output path. Requires ffmpeg (via imageio-ffmpeg).",
    )
    parser.add_argument(
        "--ring-cells",
        type=int,
        default=100,
        help="Number of cells on the ring (must match the simulation).",
    )
    parser.add_argument(
        "--interval-ms",
        type=int,
        default=100,
        help="Delay between rendered frames in milliseconds.",
    )
    parser.add_argument(
        "--frames-per-step",
        type=int,
        default=2,
        help="Frames rendered per CSV step; values above 1 interpolate snapshots.",
    )
    parser.add_argument(
        "--slowdown",
        type=int,
        default=1,
        help="Repeat every rendered frame this many times.",
    )
    parser.add_argument(
        "--no-html",
        action="store_true",
        help="Skip HTML generation.",
    )
    args = parser.parse_args()

    if args.ring_cells < ARM_COUNT:
        parser.error("--ring-cells must be at least 4")
    if args.interval_ms < 1:
        parser.error("--interval-ms must be positive")
    if args.frames_per_step < 1:
        parser.error("--frames-per-step must be at least 1")
    if args.slowdown < 1:
        parser.error("--slowdown must be at least 1")
    if args.no_html and args.mp4_output is None:
        parser.error("--no-html requires --mp4-output, otherwise nothing would be written")

    try:
        records_by_step = load_records(args.csv, args.ring_cells)
        create_animation(
            records_by_step,
            args.output,
            args.mp4_output,
            args.ring_cells,
            args.interval_ms,
            args.frames_per_step,
            args.slowdown,
            not args.no_html,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))

    if not args.no_html:
        print(f"HTML animation saved to {args.output.resolve()}")
    if args.mp4_output is not None:
        print(f"MP4 animation saved to {args.mp4_output.resolve()}")


if __name__ == "__main__":
    main()
