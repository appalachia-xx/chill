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

def read_lines(csv_path):
    with csv_path.open("r", encoding="utf-8") as f:
        return f.readlines()

def write_lines(csv_path, lines):
    csv_path.parent.mkdir(parents=True, exist_ok=True)
    with csv_path.open("w", encoding="utf-8") as f:
        f.writelines(lines)

def slice_lines(lines, slice_type, n):
    if len(lines) < n:
        raise ValueError(f"requested {n} lines, but file only has {len(lines)} lines")
    if slice_type == "head":
        return lines[ : n]
    elif slice_type == "tail":
        return lines[-n : ]
    else:
        raise ValueError(f"unknown slice_type: {slice_type}")

def find_source_exp_dirs(base_folder, usecases, sorts, policies, mode):
    # find dir like: 
    # base/usecase/sort/policy/mode/duration/wa_list/ws_list/agg/injectionrate/repetition
    source_entries = []
    for usecase in usecases:
        for sort_type in sorts:
            for policy in policies:
                pane_root = base_folder/usecase/sort_type/policy/mode
                if not pane_root.exists():
                    continue
                for duration_dir in pane_root.iterdir():
                    if not duration_dir.is_dir():
                        continue
                    for wa_list_dir in duration_dir.iterdir():
                        if not wa_list_dir.is_dir():
                            continue
                        for ws_list_dir in wa_list_dir.iterdir():
                            if not ws_list_dir.is_dir():
                                continue
                            for agg_dir in ws_list_dir.iterdir():
                                if not agg_dir.is_dir():
                                    continue
                                for injection_dir in agg_dir.iterdir():
                                    if not injection_dir.is_dir():
                                        continue
                                    for repetition_dir in injection_dir.iterdir():
                                        if not repetition_dir.is_dir():
                                            continue
                                        source_entries.append({
                                            "exp_dir": repetition_dir,
                                            "usecase": usecase,
                                            "sort_type": sort_type,
                                            "policy": policy,
                                            "mode": mode,
                                            "duration": duration_dir.name,
                                            "wa_list": wa_list_dir.name,
                                            "ws_list": ws_list_dir.name,
                                            "agg": agg_dir.name,
                                            "injectionrate": injection_dir.name,
                                            "repetition": repetition_dir.name,
                                        })
    return source_entries

def process_one_exp_dir(entry, base_folder, target_configs, lines_per_config, output_duration):
    exp_dir = entry["exp_dir"]
    usecase = entry["usecase"]
    sort_type = entry["sort_type"]
    policy = entry["policy"]
    mode = entry["mode"]
    wa_list = entry["wa_list"]
    ws_list = entry["ws_list"]
    agg = entry["agg"]
    injectionrate = entry["injectionrate"]
    repetition = entry["repetition"]

    # csv_files = list(exp_dir.glob("*.csv"))
    # if not csv_files:
    #     print(f"no csv files found in {exp_dir}, skipped")
    #     return
    wanted_metric_files = [
        "CPU-agg.average.csv",
        "throughput.rate.csv",
        "latency.average.csv",
    ]
    csv_files = [exp_dir/name for name in wanted_metric_files if (exp_dir/name).exists()]
    if not csv_files:
        print(f"no target metric csv files found in {exp_dir}, skipped")
        return
    
    wa_values = set(wa_list.split(","))
    ws_values = set(ws_list.split(","))
    required_was = {"1", "20"}
    required_wss = {"90", "150"}
    if not required_was.issubset(wa_values) or not required_wss.issubset(ws_values):
        # print(f"skip {exp_dir} because required wa/ws not present")
        return
    print(f"processing: {exp_dir}")

    for cfg in target_configs:
        target_wa = cfg["wa"]
        target_ws = cfg["ws"]
        slice_type = cfg["slice_type"]

        target_dir = (base_folder/usecase/sort_type/policy/mode/output_duration
                      /target_wa/target_ws/agg/injectionrate/repetition)
        print(f"extract ({target_wa},{target_ws}) to {target_dir}")
        for csv_file in csv_files:
            lines = read_lines(csv_file)
            extracted = slice_lines(lines, slice_type, lines_per_config)
            target_csv = target_dir/csv_file.name
            write_lines(target_csv, extracted)

def extract_pane_metrics(base_folder, usecases, sorts, policies, mode, target_configs, lines_per_config, output_duration):
    source_entrise = find_source_exp_dirs(
        base_folder=base_folder,
        usecases=usecases,
        sorts=sorts,
        policies=policies,
        mode=mode,
    )
    print(f"found {len(source_entrise)} source exps dirs")

    for entry in source_entrise:
        try:
            process_one_exp_dir(
                entry=entry,
                base_folder=base_folder,
                target_configs=target_configs,
                lines_per_config=lines_per_config,
                output_duration=output_duration,
            )
        except Exception as e:
            print(f"error processing {entry['exp_dir']}: {e}")


def aggregated_average(base_path, duration, wa_values, ws_values, injection_rates, repetitions, policy_mode_agg_list, usecase, duration_by_mode, head_drop, tail_drop):
    avg_metrics_pane = ["throughput.rate", "latency.average", "CPU-agg.average"]
    avg_metrics_nopane = ["throughput.rate", "latency.average", "CPU-agg.average"]
    avg_scale_metrics = {"latency.average"} # convert ms to sec

    def read_metric_csv(csv_path):
        if not os.path.exists(csv_path):
            print(f"missing metric path: {csv_path}")
            return None
        df = pd.read_csv(csv_path, header=None, names=["ts", "value"])
        df["ts"] = pd.to_numeric(df["ts"], errors="coerce")
        df["value"] = pd.to_numeric(df["value"], errors="coerce")
        return df
    
    def trimmed_mean(df, start, end):
        valid_start = start + head_drop
        valid_end = end - tail_drop
        if valid_end <= valid_start:
            return None
        trimmed_value = df.iloc[valid_start: valid_end]
        trimmed_value = trimmed_value[trimmed_value["value"] != -1]
        if metric == "CPU-agg.average":
            trimmed_value = trimmed_value[trimmed_value["value"] > 0]
        if trimmed_value.empty:
            return None
        return float(trimmed_value["value"].mean())
    
    def split_segments_seconds(pane_total_ms, seg_count):
        seg_length = (pane_total_ms // 1000) // seg_count
        boundaries = []
        for i in range(seg_count):
            start = i * seg_length
            end = (i + 1) * seg_length
            boundaries.append((start, end))
        return boundaries
    
    def product_pairs(wa_list, ws_list):
        return [(wa, ws) for wa, ws in product(wa_list, ws_list)]
    
    def scale_value(metric, value):
        if value is None:
            return None
        if metric == "paneLength.average":
            return value / 1000.0 if usecase == "synthetic" else value
        if metric in avg_scale_metrics:
            return value / 1000.0
        return value

    for (policy, mode, agg) in policy_mode_agg_list:
        if mode == "pane":
            pane_total_ms = duration
            print(f"pane_total_ms: {pane_total_ms}")
            for wa_list, ws_list in zip(wa_values, ws_values):
                pairs = product_pairs(wa_list, ws_list)
                segs = split_segments_seconds(pane_total_ms, len(pairs))
                wa_dir = ",".join(map(str, wa_list))
                ws_dir = ",".join(map(str, ws_list))

                grouped_dir = os.path.join(base_path, f"{policy}/{mode}/{pane_total_ms}/{wa_dir}/{ws_dir}/{agg}")
                for rate in injection_rates:
                    aggregated_average_dir = os.path.join(grouped_dir, f"{rate}/aggregated_average")
                    os.makedirs(aggregated_average_dir, exist_ok=True)
                    # don't have to ger average for reconfiguratio/converged time
                    for metric in avg_metrics_pane:
                        rows = []
                        for repetition in repetitions:
                            csv_path = os.path.join(grouped_dir, f"{rate}/{repetition}/{metric}.csv")
                            df = read_metric_csv(csv_path)
                            if df is None:
                                continue
                            for phase, ((start, end), (wa, ws)) in enumerate(zip(segs, pairs), start=1):
                                avg = trimmed_mean(df, start, end)
                                if avg is not None:
                                    avg = scale_value(metric, avg)
                                    rows.append({"repetition": repetition, "phase": phase, "wa": wa, "ws": ws, "average": avg})
                                else:
                                    print(f"empty after trim (phase {phase}): {csv_path}")
                        aggregated_average_out_path = os.path.join(aggregated_average_dir, f"aggregate.average.{metric}.csv")
                        pd.DataFrame(rows, columns=["repetition","phase","wa","ws","average"]).to_csv(aggregated_average_out_path, index=False)
        else:
            # sw/mw
            nopane_total_ms = duration_by_mode.get(mode)
            print(f"nopane_total_ms: {nopane_total_ms}")
            if nopane_total_ms is None:
                print(f"missing nopane_total_ms: {nopane_total_ms}")
            
            waws_pairs = []
            for wa_list, ws_list in zip(wa_values, ws_values):
                waws_pairs.extend(product_pairs(wa_list, ws_list))

            for (wa, ws) in waws_pairs:
                metric_dir = os.path.join(base_path, f"{policy}/{mode}/{nopane_total_ms}/{wa}/{ws}/{agg}")
                for rate in injection_rates:
                    aggregated_average_dir = os.path.join(metric_dir, f"{rate}/aggregated_average")
                    os.makedirs(aggregated_average_dir, exist_ok=True)
                    # don't have to get average for reconfiguratio/converged time
                    for metric in avg_metrics_nopane:
                        rows = []
                        for repetition in repetitions:
                            csv_path = os.path.join(metric_dir, f"{rate}/{repetition}/{metric}.csv")
                            df = read_metric_csv(csv_path)
                            if df is None:
                                continue
                            avg = trimmed_mean(df, 0, nopane_total_ms // 1000)
                            if avg is not None:
                                avg = scale_value(metric, avg)
                                rows.append({"repetition": repetition, "wa": wa, "ws": ws, "average": avg})
                            else:
                                print(f"empty after trim: {csv_path}")
                        aggregated_average_out_path = os.path.join(aggregated_average_dir, f"aggregate.average.{metric}.csv")
                        pd.DataFrame(rows, columns=["repetition","wa","ws","average"]).to_csv(aggregated_average_out_path, index=False)

                    
def read_metrics_values(csv_path):
    df = pd.read_csv(csv_path)
    if "average" not in df.columns:
        raise ValueError(f"'average' column not found in {csv_path}, columns={list(df.columns)}")
    values = pd.to_numeric(df["average"], errors="coerce").dropna().tolist()
    return values

def collect_metric_values(base_folder, usecase, sort_type, policy, mode,
                          duration, wa, ws, metric_filename):
    root = base_folder/usecase/sort_type/policy/mode/duration/wa/ws
    values = []
    if not root.exists():
        print(f"path not found: {root}")
        return values
    for agg_dir in root.iterdir():
        if not agg_dir.is_dir():
            continue
        for injection_dir in agg_dir.iterdir():
            if not injection_dir.is_dir():
                continue
            agg_avg_dir = injection_dir/"aggregated_average"
            metric_path = agg_avg_dir/metric_filename
            if metric_path.exists():
                values.extend(read_metrics_values(metric_path))
    return values

def plot_boxplots_baseline_pane(base_folder, usecase, duration, colors, html_path, pdf_path):
    base_folder = Path(base_folder)
    source_map = {
        "SW/TB": ("sorted", "_", "sw"),
        "AMO/TB": ("sorted", "restart", "pane"),
        "EO/TB": ("sorted", "strict", "pane"),
        "MW/WB": ("unsorted", "_", "mw"),
        "AMO/WB": ("unsorted", "restart", "pane"),
        "EO/WB": ("unsorted", "strict", "pane"),
    }
    metric_map = {
        "throughput": "aggregate.average.throughput.rate.csv",
        "latency": "aggregate.average.latency.average.csv",
        "CPU": "aggregate.average.CPU-agg.average.csv",
    }
    legend_name_map = {
        "SW/TB": r"$A \text{(SW-TB, Liebre)}$",
        "AMO/TB": r'$A^{\ast} \text{(AMO-TB)}$',
        "EO/TB": r"$A^\ast \text{(EO-TB)}$",
        "MW/WB": r'$A \text{(MW-WB, Flink)}$',
        "AMO/WB": r'$A^{\ast} \text{(AMO-WB)}$',
        "EO/WB": r"$A^\ast \text{(EO-WB)}$",
    }
    wa_ws_list = [("1", "90"), ("20", "150")]
    metric_order = ["throughput", "latency", "CPU"]
    category_order = ["SW/TB", "AMO/TB", "EO/TB", "MW/WB", "AMO/WB", "EO/WB"]
    # color_map = {label: colors[i % len(colors)] for i, label in enumerate(category_order)}
    color_map = {
        "AMO/TB": colors[0],
        "EO/TB": colors[1],
        "AMO/WB": colors[2],
        "EO/WB": colors[3],
        "SW/TB": colors[4],
        "MW/WB": colors[5],
    }
    subplot_titles = [
        r"$(wa,ws)=(1,90)$", r"$(wa,ws)=(20,150)$",
        "", "",
        "", "",
    ]
    
    n_rows = 3
    n_cols = 2

    fig = make_subplots(
        rows=n_rows,
        cols=n_cols,
        subplot_titles=subplot_titles,
        vertical_spacing=0.005,
        horizontal_spacing=0.12,
    )

    row_max = {metric: 0 for metric in metric_order}
    for row_idx, metric_name in enumerate(metric_order, start=1):
        metric_filename = metric_map[metric_name]
        for col_idx, (wa,ws) in enumerate(wa_ws_list, start=1):
            for label in category_order:
                sort_type, policy, mode = source_map[label]
                values = collect_metric_values(
                    base_folder=base_folder,
                    usecase=usecase,
                    sort_type=sort_type,
                    policy=policy,
                    mode=mode,
                    duration=duration,
                    wa=wa,
                    ws=ws,
                    metric_filename=metric_filename,
                )
                if values:
                    row_max[metric_name] = max(row_max[metric_name], max(values))
                fig.add_trace(
                    go.Box(
                        y=values,
                        name=legend_name_map[label],
                        legendgroup=label,
                        boxpoints=False,
                        width=0.6,
                        marker_color=color_map[label],
                        line=dict(color=color_map[label]),
                        fillcolor=color_map[label],
                        showlegend=(row_idx==1 and col_idx==1),
                    ),
                    row=row_idx,
                    col=col_idx,
                )
            fig.update_xaxes(
                categoryorder="array",
                categoryarray=[legend_name_map[x] for x in category_order],
                showticklabels=False,
                row=row_idx,
                col=col_idx,
            )
            y_title_map = {
                "throughput": "Throughput (t/s)",
                "latency": "Latency (s)",
                "CPU": "CPU (%)",
            }
            if col_idx == 1:
                fig.update_yaxes(
                    title_text=y_title_map[metric_name],
                    title_font=dict(size=9),
                    tickfont=dict(size=9),
                    exponentformat="power",
                    showexponent="all",
                    row=row_idx, col=col_idx,
                    )
            else:
                fig.update_yaxes(
                    title_text="",
                    tickfont=dict(size=9),
                    exponentformat="power",
                    showexponent="all",
                    row=row_idx,
                    col=col_idx,
                )
    # for row_idx, metric_name in enumerate(metric_order, start=1):
    #     ymax = row_max[metric_name]
    #     if ymax == 0:
    #         yrange = [0, 1]
    #     else:
    #         yrange = [0, ymax * 1.1]
    #     for col_idx in range(1, n_cols + 1):
    #         fig.update_yaxes(range=yrange, row=row_idx, col=col_idx)
    # subtitle font
    for ann in fig.layout.annotations:
        ann.font.size = 9
    
    # make axes visible on white background
    for r in range(1, n_rows + 1):
        for c in range(1, n_cols + 1):
            fig.update_xaxes(
                showline=True, linecolor="black", linewidth=1, mirror=True,
                ticks="", tickfont=dict(color="black", size=9),
                showgrid=False, zeroline=False, row=r, col=c
            )
            fig.update_yaxes(
                showline=True, linecolor="black", linewidth=1, mirror=True,
                ticks="inside", tickcolor="black", tickfont=dict(color="black", size=9),
                showgrid=False, zeroline=False, row=r, col=c
            )
    H = 500
    W = 450
    fig.update_layout(
        height=H,
        width=W,
        plot_bgcolor="white",
        boxmode="group",
        boxgap=0.25,
        boxgroupgap=0.1,
        legend=dict(
            orientation="h",
            y=1.005, yanchor="bottom",
            x=0.5, xanchor="center",
            font=dict(size=9)
        ),
        margin=dict(t=50, l=30, r=30, b=20),
    )
    out_dir = os.path.join(base_folder, usecase)
    os.makedirs(out_dir, exist_ok=True)
    fig.write_html(os.path.join(out_dir, html_path))
    fig.write_image(os.path.join(out_dir, pdf_path), format="pdf", width=W, height=H, scale=1)
    fig.show()


# code to plot violin plots
def read_metric_values(csv_path, metric_name=None, head_drop=0, tail_drop=0):
    df = pd.read_csv(csv_path, header=None)
    if df.shape[1] < 2:
        raise ValueError(f"expected at least 2 columns in {csv_path}, got shape={df.shape}")
    n = len(df)
    start = max(0, int(head_drop))
    end = n - max(0, int(tail_drop))
    if start >= end:
        print(f"start({start({end})}) >= end, illegal")
        return []
    df = df.iloc[start:end].copy()
    values = pd.to_numeric(df.iloc[:, 1], errors="coerce").dropna()
    values = values[values != -1]
    if metric_name in {"CPU", "throughput"}:
        values = values[values != 0]
    if metric_name == "latency":
        values = values / 1000.0
    return values.tolist()

def collect_metric_values_from_repetitions(base_folder, usecase, sort_type, policy, mode,
                                        duration, wa, ws, metric_filename, metric_name=None,
                                        head_drop=0, tail_drop=0):
    root = base_folder/usecase/sort_type/policy/mode/duration/wa/ws
    values = []
    if not root.exists():
        print(f"path not found: {root}")
        return values
    for agg_dir in root.iterdir():
        if not agg_dir.is_dir():
            continue
        for injection_dir in agg_dir.iterdir():
            if not injection_dir.is_dir():
                continue
            for rep_dir in injection_dir.iterdir():
                if not rep_dir.is_dir():
                    continue
                metric_path = rep_dir/metric_filename
                if metric_path.exists():
                    try:
                        values.extend(
                            read_metric_values(
                                metric_path, 
                                metric_name=metric_name, 
                                head_drop=head_drop,
                                tail_drop=tail_drop,
                                )
                            )
                    except Exception as e:
                        print(f"failed reading {metric_path}: {e}")
    return values

def sci_html(x, decimals=2):
    if x == 0:
        return "0"
    exp = int(math.floor(math.log10(abs(x))))
    mant = x / (10 ** exp)
    return f"{mant:.{decimals}f}×10<sup>{exp}</sup>"

def plot_violin_baseline_pane(base_folder, usecase, duration, colors, 
                              html_path, pdf_path,
                              head_drop, tail_drop):
    base_folder = Path(base_folder)
    usecase_root = usecase.split("/")[0]

    source_map = {
        "SW/TB": ("sorted", "_", "sw"),
        "AMO/TB": ("sorted", "restart", "pane"),
        "EO/TB": ("sorted", "strict", "pane"),
        "MW/WB": ("unsorted", "_", "mw"),
        "AMO/WB": ("unsorted", "restart", "pane"),
        "EO/WB": ("unsorted", "strict", "pane"),
    }
    metric_map = {
        "throughput": "throughput.rate.csv",
        "latency": "latency.average.csv",
        "CPU": "CPU-agg.average.csv",
    }
    legend_name_map = {
        "SW/TB": r"$A \text{(SW-TB, Liebre)}$",
        "AMO/TB": r"$A^{\ast} \text{(AMO-TB)}$",
        "EO/TB": r"$A^\ast \text{(EO-TB)}$",
        "MW/WB": r"$A \text{(MW-WB, Flink)}$",
        "AMO/WB": r"$A^{\ast} \text{(AMO-WB)}$",
        "EO/WB": r"$A^\ast \text{(EO-WB)}$",
    }
    wa_ws_list = [("1", "90"), ("20", "150")]
    metric_order = ["throughput", "latency", "CPU"]
    category_order = ["SW/TB", "AMO/TB", "EO/TB", "MW/WB", "AMO/WB", "EO/WB"]
    pos_map = {label: i for i, label in enumerate(category_order)}
    color_map = {
        "AMO/TB": colors[0],
        "EO/TB": colors[1],
        "AMO/WB": colors[2],
        "EO/WB": colors[3],
        "SW/TB": colors[4],
        "MW/WB": colors[5],
    }
    subplot_titles = [
        r"$(wa,ws)=(1,90)$", r"$(wa,ws)=(20,150)$",
        "", "",
        "", "",
    ]

    n_rows = 3
    n_cols = 2
    fig = make_subplots(
        rows=n_rows,
        cols=n_cols,
        subplot_titles=subplot_titles,
        vertical_spacing=0.005,
        horizontal_spacing=0.08,
    )

    row_max = {metric: 0 for metric in metric_order}
    for row_idx, metric_name in enumerate(metric_order, start=1):
        metric_filename = metric_map[metric_name]
        for col_idx, (wa,ws) in enumerate(wa_ws_list, start=1):
            subplot_values = []
            for label in category_order:
                sort_type, policy, mode = source_map[label]
                values = collect_metric_values_from_repetitions(
                    base_folder=base_folder,
                    usecase=usecase,
                    sort_type=sort_type,
                    policy=policy,
                    mode=mode,
                    duration=duration,
                    wa=wa,
                    ws=ws,
                    metric_filename=metric_filename,
                    metric_name=metric_name,
                    head_drop=head_drop,
                    tail_drop=tail_drop,
                )
                if values:
                    row_max[metric_name] = max(row_max[metric_name], max(values))
                    subplot_values.extend(values)
                xpos = pos_map[label]
                fig.add_trace(
                    go.Violin(
                        x=[xpos] * len(values) if values else [xpos],
                        y=values,
                        name=legend_name_map[label],
                        legendgroup=label,
                        showlegend=(row_idx == 1 and col_idx == 1),
                        line_color=color_map[label],
                        fillcolor=color_map[label],
                        opacity=0.9,
                        box_visible=False,
                        meanline_visible=False,
                        points=False,
                        spanmode="hard",
                        width=0.85,
                    ),
                    row=row_idx,
                    col=col_idx,
                )
                # fig.add_trace(
                #     go.Box(
                #         y=values,
                #         name=legend_name_map[label],
                #         legendgroup=label,
                #         showlegend=False,
                #         boxpoints=False, # no outliers/original points
                #         boxmean=True,
                #         width=0.18,
                #         line=dict(color="black", width=1),
                #         fillcolor="rgba(255,255,255,0.6)",
                #         marker_color=color_map[label],
                #     ),
                #     row=row_idx,
                #     col=col_idx,
                # )
                # if values:
                #     vmin = min(values)
                #     vmax = max(values)
                #     if metric_name == "throughput":
                #         text_vals = [sci_html(vmin, 2), sci_html(vmax, 2)]
                #     else:
                #         text_vals = [f"{vmin}", f"{vmax}"]
                #     fig.add_trace(
                #         go.Scatter(
                #             x=[legend_name_map[label], legend_name_map[label]],
                #             y=[vmin, vmax],
                #             mode="markers+text",
                #             text=text_vals,
                #             textfont=dict(size=5, color="gray"),
                #             textposition=["bottom center", "top center"],
                #             marker=dict(size=3, color="black"),
                #             showlegend=False,
                #             hoverinfo="skip",
                #         ),
                #         row=row_idx,
                #         col=col_idx,
                #     )
                if values:
                    q1, q2, q3 = np.percentile(values, [25, 50, 75])
                    half_len = 0.22
                    for q in q1, q2, q3:
                        fig.add_trace(
                            go.Scatter(
                                x=[xpos - half_len, xpos + half_len],
                                y = [q, q],
                                mode="lines",
                                line=dict(color="black", width=0.8, dash="dot"),
                                showlegend=False,
                                hoverinfo="skip",
                            ),
                            row=row_idx,
                            col=col_idx,
                        )
            fig.update_xaxes(
                categoryorder="array",
                categoryarray=[legend_name_map[x] for x in category_order],
                showticklabels=False,
                row=row_idx,
                col=col_idx,
            )
            y_title_map = {
                "throughput": "Throughput (t/s)",
                "latency": "Latency (s)",
                "CPU": "CPU (%)",
            }
            if col_idx == 1:
                fig.update_yaxes(
                    title_text=y_title_map[metric_name],
                    title_font=dict(size=9),
                    tickfont=dict(size=9),
                    title_standoff=2,
                    exponentformat="power",
                    showexponent="all",
                    type="log",
                    row=row_idx,
                    col=col_idx,
                )
            else:
                fig.update_yaxes(
                    title_text="",
                    tickfont=dict(size=9),
                    exponentformat="power",
                    showexponent="all",
                    type="log",
                    row=row_idx,
                    col=col_idx,
                )
            if subplot_values:
                positive_values = [v for v in subplot_values if v > 0]
                if positive_values:
                    ymin = min(positive_values)
                    ymax = max(positive_values)
                    if usecase_root == "linearroad":
                        if metric_name == "throughput":
                            lower = ymin / 1.1
                            upper = ymax * 1.1
                        elif metric_name == "latency":
                            lower = ymin / 1.2
                            upper = ymax * 1.2
                        elif metric_name == "CPU":
                            lower = ymin / 1.01
                            upper = ymax * 1.03
                    elif usecase_root == "synthetic":
                        if metric_name == "throughput":
                            lower = ymin / 1.3
                            upper = ymax * 1.3
                        elif metric_name == "latency":
                            lower = ymin / 1.1
                            upper = ymax * 1.1
                        elif metric_name == "CPU":
                            lower = ymin / 1.01
                            upper = ymax * 1.01
                    fig.update_yaxes(
                        range=[np.log10(lower), np.log10(upper)],
                        row=row_idx,
                        col=col_idx,
                    )
    # # optional: unify y range in each row and start from 0
    # for row_idx, metric_name in enumerate(metric_order, start=1):
    #     ymax = row_max[metric_name]
    #     if ymax == 0:
    #         yrange = [0, 1]
    #     else:
    #         yrange = [0, ymax * 1.1]

    #     for col_idx in range(1, n_cols + 1):
    #         fig.update_yaxes(range=yrange, row=row_idx, col=col_idx)
            
    for ann in fig.layout.annotations:
        ann.font.size = 9
    
    for r in range(1, n_rows + 1):
        for c in range(1, n_cols + 1):
            fig.update_xaxes(
                showline=True,
                linecolor="black",
                linewidth=1,
                mirror=True,
                ticks="",
                ticklen=2,
                tickfont=dict(color="black", size=9),
                showgrid=False,
                zeroline=False,
                row=r,
                col=c,
            )
            fig.update_yaxes(
                showline=True,
                linecolor="black",
                linewidth=1,
                mirror=True,
                ticks="inside",
                ticklen=2,
                tickcolor="black",
                tickfont=dict(color="black", size=9),
                showgrid=False,
                zeroline=False,
                row=r,
                col=c,
            )
    H = 500
    W = 450
    fig.update_layout(
        height=H,
        width=W,
        plot_bgcolor="white",
        violinmode="group",
        legend=dict(
            orientation="h",
            y=1.005,
            yanchor="bottom",
            x=0.5,
            xanchor="center",
            font=dict(size=9),
        ),
        margin=dict(t=20, l=20, r=10, b=10),
    )

    out_dir = os.path.join(base_folder, usecase)
    os.makedirs(out_dir, exist_ok=True)

    # fig.write_html(os.path.join(out_dir, html_path))
    fig.write_image(os.path.join(out_dir, pdf_path), format="pdf", width=W, height=H, scale=1)
    fig.show()
