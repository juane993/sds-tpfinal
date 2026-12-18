"""Generic CSV loading and curve-labelling helpers for sweep plots."""

import csv
import math
from collections import Counter


SWEEP_REQUIRED_COLUMNS = {"recordType", "runId", "step", "vehicleId", "completed"}
LR_REQUIRED_COLUMNS = {
    "recordType", "runId", "step", "vehicleId", "completed",
    "position", "velocity", "segment", "totalSpawned", "totalCompleted",
}
T_REQUIRED_COLUMNS = {
    "recordType", "runId", "step", "vehicleId", "completed",
    "segment", "totalSpawned", "totalCompleted",
}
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


def parameter_value_label(parameter, value):
    return f"{display_name(parameter)}={format_parameter_value(value)}"


def curve_label(run, data):
    return curve_label_for(run, data["parameter"], data["varying_parameters"])


def curve_label_for(run, parameter, extra_parameters=()):
    parts = [parameter_value_label(parameter, run["params"][parameter])]
    for extra_parameter in extra_parameters:
        if extra_parameter == parameter:
            continue
        parts.append(parameter_value_label(extra_parameter, run["params"][extra_parameter]))
    return ", ".join(parts)


def parameters_label(params, parameters):
    return ", ".join(parameter_value_label(parameter, params[parameter]) for parameter in parameters)


def parameters_slug(params, parameters):
    if not parameters:
        return "all-runs"
    return "_".join(
        f"{display_name(parameter)}-{_slug_value(format_parameter_value(params[parameter]))}"
        for parameter in parameters
    )


def group_runs_by_parameters(runs, parameters):
    groups = {}
    for run in runs:
        key = tuple(run["params"][parameter] for parameter in parameters)
        groups.setdefault(key, []).append(run)
    return [
        (dict(zip(parameters, key)), groups[key])
        for key in sorted(groups)
    ]


def _slug_value(value):
    return "".join(character if character.isalnum() or character in "._-" else "_" for character in value)


def load_completed_distances(csv_path, curve_parameter, minimum_step=0):
    """Load per-run completed-vehicle distances (LR) from a sweep CSV.

    Only completed snapshot rows with ``step > minimum_step`` are counted.
    Each run also records ``unfinished_count`` from the summary row as
    ``totalSpawned - totalCompleted`` (vehicles still active at run end).
    Returns a dict with ``parameter`` (resolved curve parameter), metadata,
    ``simulation_end`` and ``runs``.
    """
    runs = {}

    def get_run(run_id):
        if run_id not in runs:
            runs[run_id] = {
                "run_id": run_id,
                "has_summary": False,
                "steps": -1,
                "params": {},
                "configuration_id": None,
                "repetition": None,
                "seed": None,
                "configuration_key": None,
                "completed_distances": [],
                "distance_by_vehicle": {},
                "unfinished_count": 0,
            }
        return runs[run_id]

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        fieldnames = reader.fieldnames or []
        missing_columns = LR_REQUIRED_COLUMNS.difference(fieldnames)
        if missing_columns:
            raise ValueError(
                f"CSV is missing required columns: {', '.join(sorted(missing_columns))}"
            )

        available_parameters = [
            column for column in PARAMETER_COLUMNS
            if column in fieldnames and fieldnames.index(column) < fieldnames.index("step")
        ]
        if not available_parameters:
            raise ValueError("CSV does not contain sweep parameter columns before 'step'.")
        selected = resolve_parameter(curve_parameter, available_parameters)

        for line_number, row in enumerate(reader, start=2):
            record_type = (row.get("recordType") or "").strip().lower()
            if not record_type:
                raise ValueError("recordType must not be empty")

            run_id = int(row["runId"])
            if run_id <= 0:
                raise ValueError("runId must be positive")

            if record_type == "summary":
                steps = int(row["step"])
                if steps < 0:
                    raise ValueError("summary step count must be non-negative")
                run = get_run(run_id)
                if run["has_summary"]:
                    raise ValueError("duplicate summary row for run")

                params = {}
                for name in available_parameters:
                    raw_value = row.get(name)
                    if raw_value is None or not raw_value.strip():
                        raise ValueError(f"summary is missing {name}")
                    params[name] = _parse_number(raw_value)

                total_spawned = _parse_optional_int(row.get("totalSpawned"), "totalSpawned")
                total_completed = _parse_optional_int(row.get("totalCompleted"), "totalCompleted")
                if total_spawned is None or total_completed is None:
                    raise ValueError("summary must define totalSpawned and totalCompleted")
                if total_spawned < 0 or total_completed < 0:
                    raise ValueError("totalSpawned and totalCompleted must be non-negative")
                if total_completed > total_spawned:
                    raise ValueError("totalCompleted cannot exceed totalSpawned")

                run["has_summary"] = True
                run["steps"] = steps
                run["params"] = params
                run["unfinished_count"] = total_spawned - total_completed
                run["configuration_id"] = _parse_optional_int(
                    row.get("configurationId"), "configurationId")
                run["repetition"] = _parse_optional_int(row.get("repetition"), "repetition")
                run["seed"] = _parse_optional_int(row.get("seed"), "seed")
                if run["configuration_id"] is not None and run["configuration_id"] < 1:
                    raise ValueError("configurationId must be positive")
                if run["repetition"] is not None and run["repetition"] < 1:
                    raise ValueError("repetition must be positive")
                if run["configuration_id"] is not None:
                    run["configuration_key"] = ("id", run["configuration_id"])
                else:
                    run["configuration_key"] = (
                        "params",
                        tuple((name, params[name]) for name in available_parameters),
                    )
                continue

            if record_type != "snapshot":
                raise ValueError("recordType must be summary or snapshot")

            step = int(row["step"])
            vehicle_id = int(row["vehicleId"])
            if step < 0 or vehicle_id < 0:
                raise ValueError("step and vehicle ID must be non-negative")

            completed_value = (row.get("completed") or "").strip().lower()
            if completed_value not in {"true", "false"}:
                raise ValueError("completed must be true or false")
            position = int(row["position"])
            velocity = int(row["velocity"])
            if position < 0 or velocity < 0:
                raise ValueError("position and velocity must be non-negative")
            run = get_run(run_id)
            run["distance_by_vehicle"][vehicle_id] = (
                run["distance_by_vehicle"].get(vehicle_id, 0) + velocity
            )
            if completed_value != "true":
                continue
            if (row.get("segment") or "").strip().lower() != "exit":
                raise ValueError("completed vehicle is not on an exit")

            if step <= minimum_step:
                continue

            run["completed_distances"].append(run["distance_by_vehicle"][vehicle_id])

    if not runs:
        raise ValueError("CSV contains no sweep runs.")
    for run_id, run in runs.items():
        if not run["has_summary"]:
            raise ValueError(f"Run {run_id} is missing a summary row.")
        if not run["params"]:
            raise ValueError(f"Run {run_id} is missing parameter values.")

    varying_parameters = [
        column for column in available_parameters
        if len({run["params"][column] for run in runs.values()}) > 1
    ]
    if selected not in varying_parameters:
        raise ValueError(f"Parameter {selected!r} does not vary across runs.")

    ordered_runs = sorted(runs.values(), key=lambda run: run["run_id"])
    simulation_end = max(run["steps"] for run in runs.values())
    if minimum_step > 0 and simulation_end <= minimum_step:
        raise ValueError(
            f"No run ends after warmup step {minimum_step} "
            f"(maximum run end is step {simulation_end})."
        )

    return {
        "parameter": selected,
        "parameter_columns": available_parameters,
        "varying_parameters": varying_parameters,
        "simulation_end": simulation_end,
        "runs": ordered_runs,
    }


def load_travel_times(csv_path, curve_parameter, minimum_step=0):
    """Load per-run travel times (T) from a sweep CSV.

    ``T`` is the number of steps between a vehicle's first snapshot (its spawn
    step) and its completion snapshot. Only completed rows with
    ``step > minimum_step`` are counted. Each run also records
    ``unfinished_count`` from the summary row as
    ``totalSpawned - totalCompleted``.
    """
    runs = {}

    def get_run(run_id):
        if run_id not in runs:
            runs[run_id] = {
                "run_id": run_id,
                "has_summary": False,
                "steps": -1,
                "params": {},
                "configuration_id": None,
                "repetition": None,
                "seed": None,
                "configuration_key": None,
                "first_step_by_vehicle": {},
                "travel_times": [],
                "unfinished_count": 0,
            }
        return runs[run_id]

    with csv_path.open("r", newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.DictReader(csv_file)
        fieldnames = reader.fieldnames or []
        missing_columns = T_REQUIRED_COLUMNS.difference(fieldnames)
        if missing_columns:
            raise ValueError(
                f"CSV is missing required columns: {', '.join(sorted(missing_columns))}"
            )

        available_parameters = [
            column for column in PARAMETER_COLUMNS
            if column in fieldnames and fieldnames.index(column) < fieldnames.index("step")
        ]
        if not available_parameters:
            raise ValueError("CSV does not contain sweep parameter columns before 'step'.")
        selected = resolve_parameter(curve_parameter, available_parameters)

        for row in reader:
            record_type = (row.get("recordType") or "").strip().lower()
            if not record_type:
                raise ValueError("recordType must not be empty")

            run_id = int(row["runId"])
            if run_id <= 0:
                raise ValueError("runId must be positive")

            if record_type == "summary":
                steps = int(row["step"])
                if steps < 0:
                    raise ValueError("summary step count must be non-negative")
                run = get_run(run_id)
                if run["has_summary"]:
                    raise ValueError("duplicate summary row for run")

                params = {}
                for name in available_parameters:
                    raw_value = row.get(name)
                    if raw_value is None or not raw_value.strip():
                        raise ValueError(f"summary is missing {name}")
                    params[name] = _parse_number(raw_value)

                total_spawned = _parse_optional_int(row.get("totalSpawned"), "totalSpawned")
                total_completed = _parse_optional_int(row.get("totalCompleted"), "totalCompleted")
                if total_spawned is None or total_completed is None:
                    raise ValueError("summary must define totalSpawned and totalCompleted")
                if total_spawned < 0 or total_completed < 0:
                    raise ValueError("totalSpawned and totalCompleted must be non-negative")
                if total_completed > total_spawned:
                    raise ValueError("totalCompleted cannot exceed totalSpawned")

                run["has_summary"] = True
                run["steps"] = steps
                run["params"] = params
                run["unfinished_count"] = total_spawned - total_completed
                run["configuration_id"] = _parse_optional_int(
                    row.get("configurationId"), "configurationId")
                run["repetition"] = _parse_optional_int(row.get("repetition"), "repetition")
                run["seed"] = _parse_optional_int(row.get("seed"), "seed")
                if run["configuration_id"] is not None and run["configuration_id"] < 1:
                    raise ValueError("configurationId must be positive")
                if run["repetition"] is not None and run["repetition"] < 1:
                    raise ValueError("repetition must be positive")
                if run["configuration_id"] is not None:
                    run["configuration_key"] = ("id", run["configuration_id"])
                else:
                    run["configuration_key"] = (
                        "params",
                        tuple((name, params[name]) for name in available_parameters),
                    )
                continue

            if record_type != "snapshot":
                raise ValueError("recordType must be summary or snapshot")

            step = int(row["step"])
            if step < 0:
                raise ValueError("step must be non-negative")

            completed_value = (row.get("completed") or "").strip().lower()
            if completed_value not in {"true", "false"}:
                raise ValueError("completed must be true or false")
            if completed_value == "true" and (row.get("segment") or "").strip().lower() != "exit":
                raise ValueError("completed vehicle is not on an exit")

            run = get_run(run_id)
            vehicle_id = int(row["vehicleId"])
            first_step = run["first_step_by_vehicle"].get(vehicle_id)
            if first_step is None or step < first_step:
                run["first_step_by_vehicle"][vehicle_id] = step

            if completed_value != "true" or step <= minimum_step:
                continue

            spawn_step = run["first_step_by_vehicle"].pop(vehicle_id, step)
            travel_time = step - spawn_step
            if travel_time < 0:
                raise ValueError("travel time must be non-negative")
            run["travel_times"].append(travel_time)

    if not runs:
        raise ValueError("CSV contains no sweep runs.")
    for run_id, run in runs.items():
        if not run["has_summary"]:
            raise ValueError(f"Run {run_id} is missing a summary row.")
        if not run["params"]:
            raise ValueError(f"Run {run_id} is missing parameter values.")

    varying_parameters = [
        column for column in available_parameters
        if len({run["params"][column] for run in runs.values()}) > 1
    ]
    if selected not in varying_parameters:
        raise ValueError(f"Parameter {selected!r} does not vary across runs.")

    ordered_runs = sorted(runs.values(), key=lambda run: run["run_id"])
    simulation_end = max(run["steps"] for run in runs.values())
    if minimum_step > 0 and simulation_end <= minimum_step:
        raise ValueError(
            f"No run ends after warmup step {minimum_step} "
            f"(maximum run end is step {simulation_end})."
        )

    return {
        "parameter": selected,
        "parameter_columns": available_parameters,
        "varying_parameters": varying_parameters,
        "simulation_end": simulation_end,
        "runs": ordered_runs,
    }


def load_sweep_runs(csv_path, parameter, minimum_step=0):
    """Load a sweep CSV into per-run N(t) curves.

    All snapshot rows are counted into ``active_by_step`` so runs that freeze at
    or before ``minimum_step`` can use their last active count. ``minimum_step``
    is still accepted for API compatibility.
    """
    runs = {}

    def get_run(run_id):
        if run_id not in runs:
            runs[run_id] = {
                "run_id": run_id,
                "has_summary": False,
                "steps": -1,
                "params": {},
                "active_by_step": Counter(),
                "last_active_step": -1,
                "active_vehicle_ids_for_step": set(),
                "maximum_snapshot_step": -1,
                "configuration_id": None,
                "repetition": None,
                "seed": None,
                "configuration_key": None,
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
                    run["configuration_id"] = _parse_optional_int(
                        row.get("configurationId"), "configurationId")
                    run["repetition"] = _parse_optional_int(row.get("repetition"), "repetition")
                    run["seed"] = _parse_optional_int(row.get("seed"), "seed")
                    if run["configuration_id"] is not None and run["configuration_id"] < 1:
                        raise ValueError("configurationId must be positive")
                    if run["repetition"] is not None and run["repetition"] < 1:
                        raise ValueError("repetition must be positive")
                    continue

                if record_type != "snapshot":
                    raise ValueError(f"unknown record type {record_type!r}")

                step = int(row["step"])
                if step < 0:
                    raise ValueError("step must be non-negative")

                run = get_run(run_id)
                run["maximum_snapshot_step"] = max(run["maximum_snapshot_step"], step)

                vehicle_id = int(row["vehicleId"])
                completed_value = row["completed"].strip().lower()
                if vehicle_id < 0:
                    raise ValueError("vehicle ID must be non-negative")
                if completed_value not in {"true", "false"}:
                    raise ValueError("completed must be true or false")

                if completed_value == "true":
                    if row["segment"].strip().lower() != "exit":
                        raise ValueError("completed vehicle is not on an exit")
                    continue

                if run["last_active_step"] != step:
                    run["last_active_step"] = step
                    run["active_vehicle_ids_for_step"] = set()
                if vehicle_id in run["active_vehicle_ids_for_step"]:
                    raise ValueError("duplicate active vehicle for this run and step")
                run["active_vehicle_ids_for_step"].add(vehicle_id)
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

    configurations = {}
    for run in runs.values():
        if run["configuration_id"] is not None:
            run["configuration_key"] = ("id", run["configuration_id"])
        else:
            run["configuration_key"] = (
                "params",
                tuple((name, run["params"][name]) for name in available_parameters),
            )
        configurations.setdefault(run["configuration_key"], []).append(run)

    for runs_in_configuration in configurations.values():
        reference = runs_in_configuration[0]
        for run in runs_in_configuration[1:]:
            if run["params"] != reference["params"]:
                raise ValueError(
                    f"Runs {reference['run_id']} and {run['run_id']} belong to the same "
                    "configuration but define different parameters."
                )
        repetitions = [
            run["repetition"] for run in runs_in_configuration
            if run["repetition"] is not None
        ]
        if len(repetitions) != len(set(repetitions)):
            raise ValueError(
                f"Configuration {reference['configuration_id']} has duplicate repetitions."
            )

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
    simulation_end = max(run["steps"] for run in runs.values())
    if minimum_step > 0 and simulation_end <= minimum_step:
        raise ValueError(
            f"No run ends after warmup step {minimum_step} "
            f"(maximum run end is step {simulation_end})."
        )

    return {
        "parameter": selected,
        "parameter_columns": available_parameters,
        "varying_parameters": varying_parameters,
        "simulation_end": simulation_end,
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


def _parse_optional_int(raw_value, field):
    if raw_value is None:
        return None
    text = raw_value.strip()
    if not text:
        return None
    try:
        return int(text)
    except ValueError as error:
        raise ValueError(f"{field} must be an integer") from error


def stationary_mean(run, minimum_step, simulation_end):
    """Time-average N(t) over the post-warmup window.

    If the run ends after ``minimum_step``, average its real ``N(t)`` over
    ``minimum_step < t <= run_end`` (existing behavior).

    If the run froze at or before ``minimum_step``, carry its final active
    count forward to ``simulation_end`` so the run is not excluded. The mean is
    that constant count.
    """
    if simulation_end <= minimum_step:
        raise ValueError("Simulation end must be greater than the warmup step.")

    run_end = run["steps"]
    if run_end <= minimum_step:
        return float(run["active_by_step"].get(run_end, 0))

    span = run_end - minimum_step
    total = sum(
        count
        for step, count in run["active_by_step"].items()
        if minimum_step < step <= run_end
    )
    return total / span


def aggregate_stationary_means(runs, minimum_step, simulation_end):
    """Average per-run stationary means inside each configuration.

    Returns ``(points, extended_runs)``. Each point is a dict with ``params``,
    ``value``, ``std`` (sample SD, ``None`` when only one sample is usable),
    and ``samples``. Runs that froze at or before ``minimum_step`` are extended
    to ``simulation_end`` using their last active count.
    """
    groups = {}
    for run in runs:
        groups.setdefault(run["configuration_key"], []).append(run)

    points = []
    extended_runs = 0
    for grouped_runs in groups.values():
        reference = grouped_runs[0]["params"]
        means = []
        for run in grouped_runs:
            if run["params"] != reference:
                raise ValueError("Runs in one configuration define different parameters.")
            if run["steps"] <= minimum_step:
                extended_runs += 1
            means.append(stationary_mean(run, minimum_step, simulation_end))
        if not means:
            continue

        value = sum(means) / len(means)
        if len(means) > 1:
            variance = sum((mean - value) ** 2 for mean in means) / (len(means) - 1)
            std = math.sqrt(variance)
        else:
            std = None

        points.append(
            {
                "params": dict(reference),
                "value": value,
                "std": std,
                "samples": len(means),
            }
        )
    return points, extended_runs
