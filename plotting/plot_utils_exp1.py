import os
import math
import numpy as np
import pandas as pd
import matplotlib.pyplot as plt

import plotly.graph_objects as go
from plotly.subplots import make_subplots
from itertools import product
from collections import Counter

from pathlib import Path
import re

def parse_trace_file(base_folder):
    root = Path(base_folder)
    if not root.exists():
        raise FileNotFoundError(f"missing path: {root}")

    for rep_dir in sorted([p for p in root.iterdir() if p.is_dir()]):
        trace_file = rep_dir / "changeThread.trace.csv"
        if not trace_file.exists():
            continue

        reconfig_rows, converged_rows = extract_time_from_trace(trace_file)
        # write reconfiguration time csv
        (rep_dir / "reconfiguration.time.csv").write_text(
            "".join(f"{r2},{rtime}\n" for r2, rtime in reconfig_rows),encoding="utf-8")
        # write converged time csv
        (rep_dir / "convergence.time.csv").write_text(
            "".join(f"{ts},{ctime}\n" for ts, ctime in converged_rows),encoding="utf-8")

TS = re.compile(r'^(\d+),')
SWITCH_APPLIED = re.compile(r'switchApplied.*?reconfigurationt2:\s*(\d+)\s*,\s*reconfiguration time:\s*(\d+)', re.IGNORECASE)
CONVERGED = re.compile(r'converged.*?convergedTime:\s*(\d+)', re.IGNORECASE)
def extract_time_from_trace(trace_path: Path):
    """
    check each changeThread.trace.csv
    return:
      reconfig_rows: list[(reconfigurationt2, reconfiguration_time_ms)]
      converged_rows: list[(ts, convergedTime_ms)]
    """
    reconfig_rows = []
    converged_rows = []

    with trace_path.open('r', encoding='utf-8', errors='ignore') as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            ts_match = TS.match(line)
            ts = ts_match.group(1) if ts_match else ""

            switchApplied = SWITCH_APPLIED.search(line)
            if switchApplied:
                reconfigurationt2 = switchApplied.group(1)
                reconfiguration_time = switchApplied.group(2)
                reconfig_rows.append((reconfigurationt2, reconfiguration_time))

            convergedTime = CONVERGED.search(line)
            if convergedTime and ts:
                converged_time = convergedTime.group(1)
                converged_rows.append((ts, converged_time))
    return reconfig_rows, converged_rows

def plot_metrics(base_folder, usecase, agg, injectionrate, duration, wa, ws,
                 pane_win, duration_s, seg, n_seg, colors,
                 html_path, pdf_path, ms_to_s, repetitions,
                 head_drop, tail_drop, pad_ratio):
    def parse_list(x):
        if isinstance(x, str):
            return [int(v.strip()) for v in x.split(",") if v.strip() != ""]
        return [int(v) for v in x]

    wa_list = parse_list(wa)
    ws_list = parse_list(ws)

    cases = {
        f"{s}/{p}": f"{base_folder}/{usecase}/{s}/{p}/{pane_win}/{duration}/{wa}/{ws}/{agg}/{injectionrate}"
        for s in ["sorted", "unsorted"]
        for p in ["restart", "strict"]
    }
    case_order = list(cases.keys())  # sorted/restart, sorted/strict, unsorted/restart, unsorted/strict

    alpha_map = {case: 0.9 - 0.1 * i for i, case in enumerate(case_order)}
    legend_name = {
        "sorted/restart": r"$A^{\ast} \text{(AMO-TB)}$",
        "sorted/strict": r"$A^{\ast} \text{(EO-TB)}$",
        "unsorted/restart": r"$A^{\ast} \text{(AMO-WB)}$",
        "unsorted/strict": r"$A^{\ast} \text{(EO-WB)}$",
    }
    color_map = {name: colors[i % len(colors)] for i, name in enumerate(case_order)}
    marker_map = {
        "sorted/restart": "circle",
        "sorted/strict": "square",
        "unsorted/restart": "diamond",
        "unsorted/strict": "triangle-up",
    }

    def read_csv(path, filename):
        df = pd.read_csv(os.path.join(path, filename), header=None, names=["ts", "value"])
        return df

    def segment_means(df, n_seg=n_seg, seg_len=seg):
        means = []
        if head_drop < 0 or tail_drop < 0:
            raise ValueError(f"head_drop ({head_drop}) and tail_drop ({tail_drop}) must be >= 0")
        if head_drop + tail_drop >= seg_len:
            raise ValueError(f"head_drop ({head_drop}) + tail_drop ({tail_drop}) must be < seg_len ({seg_len})")

        for i in range(n_seg):
            chunk = df.iloc[i * seg_len: (i + 1) * seg_len]
            start_idx = head_drop
            end_idx = seg_len - tail_drop if tail_drop > 0 else seg_len
            trimmed = chunk.iloc[start_idx:end_idx]
            valid = trimmed[trimmed["value"] != -1]["value"]
            means.append(valid.mean() if len(valid) > 0 else np.nan)

        return np.array(means, dtype=float)

    def save_average_csv(out_dir, filename, xs, ys):
        os.makedirs(out_dir, exist_ok=True)
        out_fp = os.path.join(out_dir, filename)
        out_df = pd.DataFrame({
            "x": xs,
            "value": ys
        })
        out_df.to_csv(out_fp, index=False)

    def compute_y_range(value_list, pad_ratio, log_scale=False, nonnegative=False):
        vals = []
        for arr in value_list:
            if arr is None:
                continue
            arr = np.asarray(arr, dtype=float)
            arr = arr[~np.isnan(arr)]
            if arr.size > 0:
                vals.append(arr)

        if len(vals) == 0:
            return None

        merged = np.concatenate(vals)
        ymin = np.min(merged)
        ymax = np.max(merged)
        span = ymax - ymin

        if span == 0:
            span = max(abs(ymin) * 0.05, 1e-6)

        pad = span * pad_ratio
        low = ymin - pad
        high = ymax + pad

        if log_scale:
            if low <= 0:
                low = ymin * 0.9
            if low <= 0:
                low = max(ymin * 0.1, 1e-12)
            return [np.log10(low), np.log10(high)]
        if nonnegative:
            low = max(0.0, low)
        return [low, high]

    def average_across_repetitions(case_root, case_name):
        if not os.path.isdir(case_root):
            print(f"case root not found: {case_root}")

        rep_dirs = [str(r) for r in repetitions]
        if len(rep_dirs) == 0:
            raise FileNotFoundError(f"no repetition folders found under: {case_root}")

        rep_metrics = {
            "rc": [],
            "cv": [],
            "injectionrate": [],
            "throughput": [],
            "latency": [],
            "panes": [],
            "cpu": [],
        }

        for rep in rep_dirs:
            rep_path = os.path.join(case_root, rep)
            if not os.path.isdir(rep_path):
                continue

            rc = read_csv(rep_path, "reconfiguration.time.csv")["value"].to_numpy(dtype=float)

            cv_fp = os.path.join(rep_path, "convergence.time.csv")
            if "restart" in case_name and os.path.exists(cv_fp):
                cv = read_csv(rep_path, "convergence.time.csv")["value"].to_numpy(dtype=float)
            else:
                cv = np.array([np.nan] * (n_seg - 1), dtype=float)

            inj = segment_means(read_csv(rep_path, "injectionrate.rate.csv"))
            throughput = segment_means(read_csv(rep_path, "throughput.rate.csv"))
            latency = segment_means(read_csv(rep_path, "latency.average.csv"))
            panes = segment_means(read_csv(rep_path, "paneActive.count.csv"))
            cpu = segment_means(read_csv(rep_path, "CPU-agg.average.csv"))

            if ms_to_s:
                rc = np.array([v / 1000.0 if pd.notna(v) else np.nan for v in rc], dtype=float)
                cv = np.array([v / 1000.0 if pd.notna(v) else np.nan for v in cv], dtype=float)
                latency = np.array([v / 1000.0 if pd.notna(v) else np.nan for v in latency], dtype=float)

            rep_metrics["rc"].append(rc)
            rep_metrics["cv"].append(cv)
            rep_metrics["injectionrate"].append(inj)
            rep_metrics["throughput"].append(throughput)
            rep_metrics["latency"].append(latency)
            rep_metrics["panes"].append(panes)
            rep_metrics["cpu"].append(cpu)

        avg_metrics = {}
        for key, arr_list in rep_metrics.items():
            if len(arr_list) == 0:
                avg_metrics[key] = None
            else:
                stacked = np.vstack(arr_list)
                if np.all(np.isnan(stacked)):
                    print(f"{case_name}-{key}: all values are NaN")
                elif np.any(np.all(np.isnan(stacked), axis=0)):
                    print(f"{case_name}-{key}: some positions are all NaN")
                avg_metrics[key] = np.nanmean(stacked, axis=0)

        transition_x_np = np.array([seg * (i + 1) for i in range(n_seg - 1)], dtype=float)
        segment_mid_x_np = np.array([seg * i + seg / 2 for i in range(n_seg)], dtype=float)

        avg_dir = os.path.join(case_root, "average_metrics")
        suffix = f".hd{head_drop}.td{tail_drop}.average.csv"
        save_average_csv(avg_dir, f"reconfiguration.time{suffix}", transition_x_np, avg_metrics["rc"])
        save_average_csv(avg_dir, f"convergence.time{suffix}", transition_x_np, avg_metrics["cv"])
        save_average_csv(avg_dir, f"injectionrate.rate{suffix}", segment_mid_x_np, avg_metrics["injectionrate"])
        save_average_csv(avg_dir, f"throughput.rate{suffix}", segment_mid_x_np, avg_metrics["throughput"])
        save_average_csv(avg_dir, f"latency.average{suffix}", segment_mid_x_np, avg_metrics["latency"])
        save_average_csv(avg_dir, f"paneActive.count{suffix}", segment_mid_x_np, avg_metrics["panes"])
        save_average_csv(avg_dir, f"CPU-agg.average{suffix}", segment_mid_x_np, avg_metrics["cpu"])

        return avg_metrics

    # x positions
    transition_x = [seg * (i + 1) for i in range(n_seg - 1)]
    segment_mid_x = [seg * i + seg / 2 for i in range(n_seg)]

    # read and average all cases
    data = {}
    for case_name, case_root in cases.items():
        data[case_name] = average_across_repetitions(case_root, case_name)

    metric_specs = [
        {
            "key": "throughput",
            "title": "Throughput (t/s)",
            "x": segment_mid_x,
            "cases": case_order,
            "log": True,
            "nonnegative": True,
            "showlegend": False,
        },
        {
            "key": "latency",
            "title": "Latency (s)" if ms_to_s else "Latency (ms)",
            "x": segment_mid_x,
            "cases": case_order,
            "log": True,
            "nonnegative": True,
            "showlegend": False,
        },
        {
            "key": "rc",
            "title": "RC (s)" if ms_to_s else "RC (ms)",
            "x": transition_x,
            "cases": case_order,
            "log": False,
            "nonnegative": True,
            "showlegend": True,
        },
        {
            "key": "cv",
            "title": "CV (s)" if ms_to_s else "CV (ms)",
            "x": transition_x,
            "cases": ["sorted/restart", "unsorted/restart"],
            "log": False,
            "nonnegative": True,
            "showlegend": False,
        },
        # {
        #     "key": "injectionrate",
        #     "title": "Injection rate (t/s)",
        #     "x": segment_mid_x,
        #     "cases": case_order,
        #     "log": True,
        #     "showlegend": False,
        # },
        {
            "key": "panes",
            "title": "Panes",
            "x": segment_mid_x,
            "cases": case_order,
            "log": True,
            "nonnegative": True,
            "showlegend": False,
        },
        {
            "key": "cpu",
            "title": "CPU (%)",
            "x": segment_mid_x,
            "cases": case_order,
            "log": False,
            "nonnegative": True,
            "showlegend": False,
        },
    ]

    # automatically compute y-ranges and attach to specs
    for spec in metric_specs:
        spec["range"] = compute_y_range(
            [data[case][spec["key"]] for case in spec["cases"]],
            pad_ratio=pad_ratio,
            log_scale=spec["log"],
            nonnegative=spec.get("nonnegative", False)
        )
    n_rows = len(metric_specs)

    # plot
    fig = make_subplots(
        rows=n_rows,
        cols=1,
        shared_xaxes=True,
        vertical_spacing=0.012,
    )

    for row_idx, spec in enumerate(metric_specs, start=1):
        for case_name in spec["cases"]:
            d = data[case_name]
            fig.add_trace(
                go.Scatter(
                    x=spec["x"],
                    y=d[spec["key"]],
                    mode="lines+markers",
                    opacity=alpha_map[case_name],
                    marker=dict(
                        symbol=marker_map[case_name],
                        size=6,
                        color=color_map[case_name]
                    ),
                    line=dict(color=color_map[case_name]),
                    name=legend_name[case_name],
                    legendgroup=legend_name[case_name],
                    showlegend=spec["showlegend"],
                ),
                row=row_idx, col=1
            )
        
        log_tick_step = 0.3 if usecase == "synthetic" else 0.2
        if spec["log"]:
            tickvals, ticktext = format_log_ticks(spec["range"], log_tick_step)
            current_arrays = [data[case_name][spec["key"]] for case_name in spec["cases"]]
            tickvals, ticktext = add_min_max_ticks(tickvals, ticktext, current_arrays)

            fig.update_yaxes(
                title_text=spec["title"],
                title_font=dict(size=10),
                type="log",
                range=spec["range"],
                tickmode="array",
                tickvals=tickvals,
                ticktext=ticktext,
                row=row_idx, col=1
            )
        else:
            tickvals, ticktext = format_linear_ticks(spec["range"], n_ticks=4, metric_key=spec["key"])
            current_arrays = [data[case_name][spec["key"]] for case_name in spec["cases"]]
            tickvals, ticktext = add_min_max_ticks_linear(tickvals, ticktext, current_arrays, metric_key=spec["key"])

            fig.update_yaxes(
                title_text=spec["title"],
                title_font=dict(size=10),
                range=spec["range"],
                exponentformat="power",
                showexponent="all",
                tickmode="array",
                tickvals=tickvals,
                ticktext=ticktext,
                row=row_idx, col=1
            )

    # shared x-axis
    combinations = [(a, b) for a in wa_list for b in ws_list]
    tick_vals = list(range(0, duration_s + 1, seg))

    fig.add_annotation(
        x=0.02,
        y=1.005,
        xref="paper", yref="paper",
        xanchor="right", yanchor="bottom",
        text=r"$(wa,ws):$",
        # text="(wa,ws):",
        showarrow=False,
        font=dict(size=9),
    )

    for i, (a, b) in enumerate(combinations):
        mid_x = seg * i + seg / 2
        fig.add_annotation(
            x=mid_x, xanchor="center",
            y=1.005, yanchor="bottom",
            xref="x", yref="paper",
            # text=f"({a},{b})",
            text=rf"$({a},{b})$",
            showarrow=False,
            font=dict(size=9),
            textangle=0,
        )

    fig.update_xaxes(
        tickvals=tick_vals,
        ticktext=[str(v) for v in tick_vals],
        title_text="Time (s)",
        title_font=dict(size=9),
        title_standoff=0,
        row=n_rows, col=1
    )

    # vertical lines at transitions across all subplots
    transition_lines = [seg * (i + 1) for i in range(n_seg - 1)]
    shapes = list(fig.layout.shapes) if fig.layout.shapes else []
    xrefs = [("x" if i == 1 else f"x{i}") for i in range(1, n_rows + 1)]
    for xr in xrefs:
        for x in transition_lines:
            shapes.append(dict(
                type="line",
                xref=xr, yref="paper",
                x0=x, x1=x,
                y0=0, y1=1,
                line=dict(width=0.5, color="grey", dash="dot"),
                layer="above",
            ))

    # make axes visible on white background
    for r in range(1, n_rows + 1):
        fig.update_xaxes(
            showline=True, linecolor="black", linewidth=1, mirror="ticks",
            ticks="", ticklen=2, tickfont=dict(color="black", size=9),
            showgrid=False, zeroline=False, row=r, col=1
        )
        fig.update_yaxes(
            showline=True, linecolor="black", linewidth=1, mirror=True,
            ticks="inside", ticklen=2, tickcolor="black", tickfont=dict(color="black", size=9),
            showgrid=False, zeroline=False, row=r, col=1
        )

    H = 700
    W = 500
    fig.update_layout(
        height=H,
        width=W,
        plot_bgcolor="white",
        legend=dict(
            orientation="h",
            x=0.5, xanchor="center",
            y=1.005, yanchor="bottom",
            font=dict(size=9),
        ),
        margin=dict(l=30, r=10, t=20, b=10),
        shapes=shapes,
    )

    out_dir = os.path.join(base_folder, usecase)
    os.makedirs(out_dir, exist_ok=True)
    fig.write_html(os.path.join(out_dir, html_path))
    fig.write_image(os.path.join(out_dir, pdf_path), format="pdf", width=W, height=H, scale=1)
    # fig.show()

def format_one_log_tick(real_val):
            superscript_map = str.maketrans("0123456789-", "⁰¹²³⁴⁵⁶⁷⁸⁹⁻")
            if real_val <= 0 or np.isnan(real_val):
                return None

            v = math.log10(real_val)
            exp = int(math.floor(v))
            coeff = real_val / (10 ** exp)
            coeff_rounded = round(coeff, 1)

            if np.isclose(coeff_rounded, 10.0, rtol=1e-10, atol=1e-12):
                coeff_rounded = 1.0
                exp += 1
            if np.isclose(coeff_rounded, 1.0, rtol=1e-10, atol=1e-12):
                if exp == 0:
                    return "1"
                return f"10{str(exp).translate(superscript_map)}"
            if exp == 0:
                if float(coeff_rounded).is_integer():
                    return f"{int(coeff_rounded)}"
                return f"{coeff_rounded:.1f}"

            if float(coeff_rounded).is_integer():
                coeff_str = f"{int(coeff_rounded)}"
            else:
                coeff_str = f"{coeff_rounded:.1f}"
            return f"{coeff_str}×10{str(exp).translate(superscript_map)}"

def format_log_ticks(log_range, step):
    """
    log_range: [log10(low), log10(high)]
    returns regular log ticks only
    """
    lo, hi = log_range
    if lo is None or hi is None:
        return [], []

    start = math.ceil(lo / step) * step
    end = math.floor(hi / step) * step
    log_ticks = np.arange(start, end + 1e-9, step)

    tickvals = []
    ticktext = []

    for v in log_ticks:
        real_val = 10 ** v
        tickvals.append(real_val)
        ticktext.append(format_one_log_tick(real_val))

    return tickvals, ticktext

def add_min_max_ticks(base_tickvals, base_ticktext, value_arrays):
    # value_arrays: list of 1D arrays for the current subplot across cases
    vals = []
    for arr in value_arrays:
        if arr is None:
            continue
        arr = np.asarray(arr, dtype=float)
        arr = arr[~np.isnan(arr)]
        arr = arr[arr > 0]
        if arr.size > 0:
            vals.append(arr)

    if len(vals) == 0:
        return base_tickvals, base_ticktext

    merged = np.concatenate(vals)
    ymin = float(np.min(merged))
    ymax = float(np.max(merged))

    def order_of_magnitude(x):
        return int(math.floor(math.log10(x)))
    
    pairs = list(zip(base_tickvals, base_ticktext))
    if len(base_tickvals) > 0:
        base_min_tick = base_tickvals[0]
        base_max_tick = base_tickvals[-1]
        # if ymin and base_min_tick are in the same magnitude, remove base_min_tick to avoid overlap when showing ymin and base_min_tick
        if order_of_magnitude(ymin) == order_of_magnitude(base_min_tick):
            pairs = pairs[1: ]
        if len(pairs) > 0:
            current_base_max_tick = pairs[-1][0]
            if order_of_magnitude(ymax) == order_of_magnitude(current_base_max_tick):
                pairs = pairs[: -1]
    pairs.extend([
        (ymin, format_one_log_tick(ymin)),
        (ymax, format_one_log_tick(ymax)),
    ])
    # sorted by value and approximate dudepulication
    pairs.sort(key=lambda x: x[0])
    dedup_vals = []
    dedup_text = []
    for v, t in pairs:
        if t is None:
            continue
        if not dedup_vals:
            dedup_vals.append(v)
            dedup_text.append(t)
        else:
            # treated as the same tick if theya re very close
            if not np.isclose(v, dedup_vals[-1], rtol=1e-8, atol=1e-12):
                dedup_vals.append(v)
                dedup_text.append(t)

    return dedup_vals, dedup_text

def format_one_linear_tick(val, metric_key):
    if val is None or np.isnan(val):
        return None
    if metric_key in {"cv", "cpu"}:
        return str(int(round(val)))
    if metric_key == "rc":
        rounded = round(val, 1)
        if np.isclose(rounded, 0.0, rtol=1e-8, atol=1e-12):
            return "0"
        # not show .0 for the integer
        if float(rounded).is_integer():
            return str(int(rounded))
        return f"{val:.1f}"
    if np.isclose(val, round(val), rtol=1e-8, atol=1e-12):
        return str(int(round(val)))
    # sci notations for very large/small vals
    abs_val = abs(val)
    if abs_val < 1e-2 or abs_val >= 1e4:
        return f"{val:.1e}"
    if abs_val < 1:
        return f"{val:.3f}"
    if abs_val < 10:
        return f"{val:.2f}"
    if abs_val < 1000:
        return f"{val:.1f}"
    return f"{val:.1e}"

def format_linear_ticks(linear_range, n_ticks, metric_key):
    # linear_range: [low, high]
    # returns regular linear ticks only
    if linear_range is None:
        return [], []
    lo, hi = linear_range
    if lo is None or hi is None or np.isnan(lo) or np.isnan(hi):
        return [], []
    if np.isclose(lo, hi, rtol=1e-8, atol=1e-12):
        tickvals = [lo]
        ticktext = [format_one_linear_tick(lo, metric_key)]
        return tickvals, ticktext
    tickvals = np.linspace(lo, hi, n_ticks)
    ticktext = [format_one_linear_tick(v, metric_key) for v in tickvals]
    return tickvals.tolist(), ticktext

def add_min_max_ticks_linear(base_tickvals, base_ticktext, value_arrays, metric_key):
    vals = []
    for arr in value_arrays:
        if arr is None:
            continue
        arr = np.asarray(arr, dtype=float)
        arr = arr[~np.isnan(arr)]
        if arr.size > 0:
            vals.append(arr)
    if len(vals) == 0:
        return base_tickvals, base_ticktext
    merged = np.concatenate(vals)
    ymin = float(np.min(merged))
    ymax = float(np.max(merged))

    pairs = list(zip(base_tickvals, base_ticktext))
    if len(pairs) > 0:
        if np.isclose(ymin, pairs[0][0], rtol=0.05, atol=1e-12):
            pairs = pairs[1: ]
        if len(pairs) > 0 and np.isclose(ymax, pairs[-1][0], rtol=0.05, atol=1e-12):
            pairs = pairs[: -1]
    pairs.extend([
        (ymin, format_one_linear_tick(ymin, metric_key)),
        (ymax, format_one_linear_tick(ymax, metric_key)),
    ])
    pairs.sort(key=lambda x: x[0])

    dedup_vals = []
    dedup_text = []
    seen_text = set()
    for v, t in pairs:
        if t is None:
            continue
        if t in seen_text:
            continue
        if not dedup_vals or not np.isclose(v, dedup_vals[-1], rtol=1e-8, atol=1e-12):
            dedup_vals.append(v)
            dedup_text.append(t)
            seen_text.add(t)
    return dedup_vals, dedup_text