"""Generic CSV loading and curve-labelling helpers for sweep plots."""

import csv
import math
from collections import Counter


SWEEP_REQUIRED_COLUMNS = {"recordType", "runId", "step", "vehicleId", "completed"}
PARAMETER_COLUMNS = (
    "spawnProbability",
    "maximumSpeed",
    "laneChangeThresholdCells",
    "minimumAnticipationSpeed",
)
PARAMETER_ALIASES = {
    "pgen": "spawnProbability",
    "spawn": "spawnProbability",
    "spawnprobability": "spawnProbability",
    "spawn_probability": "spawnProbability",
    "probability": "spawnProbability",
    "vmax": "maximumSpeed",
    "maxspeed": "maximumSpeed",
    "max_speed": "maximumSpeed",
    "speed": "maximumSpeed",
    "n_ant": "laneChangeThresholdCells",
    "nant": "laneChangeThresholdCells",
    "threshold": "laneChangeThresholdCells",
    "lane_change_threshold": "laneChangeThresholdCells",
    "anticipation": "laneChangeThresholdCells",
    "vmin": "minimumAnticipationSpeed",
    "minanticipation": "minimumAnticipationSpeed",
    "minimum_anticipation_speed": "minimumAnticipationSpeed",
    "min_anticipation_speed": "minimumAnticipationSpeed",
}
DISPLAY_NAMES = {
    "spawnProbability": "pgen",
    "maximumSpeed": "vmax",
    "laneChangeThresholdCells": "n_ant",
    "minimumAnticipationSpeed": "vmin",
}


def is_sweep_csv(csv_path):
    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        return {"recordType", "runId"}.issubset(reader.fieldnames or [])


def resolve_parameter(parameter, fieldnames):
    if parameter is None or not parameter.strip():
        raise ValueError("A simulation parameter must be provided.")

    requested = parameter.strip()
    for field in fieldnames:
        if field == requested:
            return field
    lowered = requested.lower()
    for field in fieldnames:
        if field.lower() == lowered:
            return field

    canonical = PARAMETER_ALIASES.get(lowered)
    if canonical is not None:
        for field in fieldnames:
            if field.lower() == canonical.lower():
                return field

    available = [field for field in fieldnames if field in PARAMETER_COLUMNS]
    raise ValueError(
        f"Unknown simulation parameter {parameter!r}. "
        f"Available parameters: {', '.join(available) if available else 'none'}."
    )


def display_name(parameter):
    return DISPLAY_NAMES.get(parameter, parameter)


def format_parameter_value(value):
    if isinstance(value, float):
        if value.is_integer():
            return str(int(value))
        return f"{value:g}"
    return str(value)


def curve_label(run, data):
    selected = data["parameter"]
    parts = [f"{display_name(selected)}={format_parameter_value(run['params'][selected])}"]
    for parameter in data["varying_parameters"]:
        if parameter == selected:
            continue
        parts.append(f"{display_name(parameter)}={format_parameter_value(run['params'][parameter])}")
    return ", ".join(parts)


def load_sweep_runs(csv_path, parameter):
    runs = {}

    def get_run(run_id):
        if run_id not in runs:
            runs[run_id] = {
                "run_id": run_id,
                "has_summary": False,
                "steps": -1,
                "params": {},
                "active_by_step": Counter(),
                "active_vehicle_keys": set(),
                "maximum_snapshot_step": -1,
            }
        return runs[run_id]

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        fieldnames = reader.fieldnames or []
        missing_columns = SWEEP_REQUIRED_COLUMNS.difference(fieldnames)
        if missing_columns:
            raise ValueError(f"CSV is missing required columns: {', '.join(sorted(missing_columns))}")

        selected = resolve_parameter(parameter, fieldnames)
        available_parameters = [field for field in fieldnames if field in PARAMETER_COLUMNS]
        if selected not in available_parameters:
            raise ValueError(
                f"Column {selected!r} is not a supported simulation parameter column. "
                f"Available parameters: {', '.join(available_parameters) if available_parameters else 'none'}."
            )

        for line_number, row in enumerate(reader, start=2):
            try:
                record_type = row["recordType"].strip().lower()
                run_id = int(row["runId"])
                if run_id < 1:
                    raise ValueError("run ID must be positive")

                if record_type == "summary":
                    run = get_run(run_id)
                    if run["has_summary"]:
                        raise ValueError("duplicate summary row")
                    steps = int(row["step"])
                    if steps < 0:
                        raise ValueError("summary step must be non-negative")

                    params = {}
                    for name in available_parameters:
                        raw_value = row.get(name)
                        if raw_value is None or not raw_value.strip():
                            raise ValueError(f"summary is missing {name}")
                        params[name] = _parse_number(raw_value)

                    run["has_summary"] = True
                    run["steps"] = steps
                    run["params"] = params
                    continue

                if record_type != "snapshot":
                    raise ValueError(f"unknown record type {record_type!r}")

                step = int(row["step"])
                vehicle_id = int(row["vehicleId"])
                completed_value = row["completed"].strip().lower()
                if step < 0 or vehicle_id < 0:
                    raise ValueError("step and vehicle ID must be non-negative")
                if completed_value not in {"true", "false"}:
                    raise ValueError("completed must be true or false")

                run = get_run(run_id)
                run["maximum_snapshot_step"] = max(run["maximum_snapshot_step"], step)
                if completed_value == "true":
                    if row["segment"].strip().lower() != "exit":
                        raise ValueError("completed vehicle is not on an exit")
                    continue

                vehicle_key = (step, vehicle_id)
                if vehicle_key in run["active_vehicle_keys"]:
                    raise ValueError("duplicate active vehicle for this run and step")
                run["active_vehicle_keys"].add(vehicle_key)
                run["active_by_step"][step] += 1
            except (AttributeError, TypeError, ValueError) as error:
                raise ValueError(f"Invalid experiment record on CSV line {line_number}: {error}.") from error

    if not runs:
        raise ValueError("CSV contains no experiment records.")
    for run in runs.values():
        if not run["has_summary"]:
            raise ValueError(f"Run {run['run_id']} has snapshots but no summary row.")
        if run["maximum_snapshot_step"] > run["steps"]:
            raise ValueError(
                f"Run {run['run_id']} has a snapshot after its summary timestep."
            )
        if selected not in run["params"]:
            raise ValueError(f"Run {run['run_id']} does not define {selected}.")

    selected_values = {run["params"][selected] for run in runs.values()}
    if len(runs) > 1 and len(selected_values) == 1:
        varying = [
            name for name in available_parameters
            if len({run["params"][name] for run in runs.values()}) > 1
        ]
        varying_text = ", ".join(varying) if varying else "none"
        raise ValueError(
            f"Parameter {selected!r} is constant across all runs, so it cannot define separate curves. "
            f"Varying parameters: {varying_text}."
        )

    varying_parameters = [
        name for name in available_parameters
        if len({run["params"][name] for run in runs.values()}) > 1
    ]
    ordered_runs = sorted(
        runs.values(),
        key=lambda run: (
            run["params"][selected],
            *(run["params"][name] for name in varying_parameters if name != selected),
            run["run_id"],
        ),
    )
    return {
        "parameter": selected,
        "parameter_columns": available_parameters,
        "varying_parameters": varying_parameters,
        "runs": ordered_runs,
    }


def _parse_number(raw_value):
    text = raw_value.strip()
    value = float(text)
    if not math.isfinite(value):
        raise ValueError(f"non-finite numeric value {raw_value!r}")
    if value.is_integer() and "." not in text and "e" not in text.lower():
        return int(value)
    return value
