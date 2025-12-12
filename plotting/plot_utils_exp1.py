import os
import math
import numpy as np
import pandas as pd
import matplotlib.pyplot as plt

import plotly.graph_objects as go
from plotly.subplots import make_subplots
from itertools import product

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
        (rep_dir / "converged.time.csv").write_text(
            "".join(f"{ts},{ctime}\n" for ts, ctime in converged_rows),encoding="utf-8")



def aggregated_average(base_path, duration, wa_values, ws_values, injection_rates, repetitions, policy_mode_agg_list, usecase, duration_by_mode, head_drop, tail_drop):
    avg_metrics_pane = ["throughput.rate", "latency.average", "CPU-agg.average", "paneActive.count", "injectionrate.rate", "outrate.rate"]
    avg_metrics_nopane = ["throughput.rate", "latency.average", "CPU-agg.average", "injectionrate.rate", "outrate.rate"]
    # avg_scale_metrics = {"throughput.rate", "latency.average", "paneActive.count", "injectionrate.rate",  "outrate.rate"}
    avg_scale_metrics = {"latency.average"} # convert ms to sec

    passthrough_metrics = ["reconfiguration.time", "converged.time"]
    passthrough_scale_metrics = ["reconfiguration.time", "converged.time"]

    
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
    
    def scale_passthrough_value(metric, value):
        if value is None:
            return None
        if metric in passthrough_scale_metrics:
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
                        # print(f"write to aggregated_average_out_path: {aggregated_average_out_path}")
                    for metric in passthrough_metrics:
                        rows = []
                        for repetition in repetitions:
                            time_csv_path = os.path.join(grouped_dir, f"{rate}/{repetition}/{metric}.csv")
                            if not os.path.exists(time_csv_path):
                                print(f"missing time metirc path: {time_csv_path}")
                                continue
                            df = pd.read_csv(time_csv_path, header=None, names=["ts", "value"])
                            for value in df["value"]:
                                value = scale_passthrough_value(metric, float(value))
                                rows.append({"repetition": repetition, "value": value})
                        aggregated_average_time_out_path = os.path.join(aggregated_average_dir, f"aggregate.average.{metric}.csv")
                        pd.DataFrame(rows, columns=["repetition", "value"]).to_csv(aggregated_average_time_out_path, index=False)
                        # print(f"write to aggregated_average_time_out_path: {aggregated_average_time_out_path}")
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
                        # print(f"write to aggregated_average_out_path: {aggregated_average_out_path}")
    print(f"write the aggregate_average")

def plot_metrics_by_rate(base_path, colors, duration, wa_values, ws_values, injection_rates, interval, policy_mode_list, sorts, aggs, col_index_range, html_path, pdf_path):
    box_metrics = ["throughput.rate", "latency.average", "CPU-agg.average", "paneActive.count"]
    no_sw_mw_metrics = ["paneActive.count"]
    bar_metircs = ["reconfiguration.time", "converged.time"]

    y_labels = {
        "throughput.rate": "Throughput (t/s)",
        "latency.average": "Latency (s)",
        "CPU-agg.average": "CPU",
        "paneActive.count": "Panes",
    }

    columns = []
    for group_idx, (wa_list, ws_list) in enumerate(zip(wa_values, ws_values)):
        pairs = [(wa, ws) for wa, ws in product(wa_list, ws_list)]
        for sort in sorts:
            for agg in aggs:
                for (wa, ws) in pairs:
                    columns.append({"sort": sort, "agg": agg, "wa": wa, "ws": ws, "group_idx": group_idx, "wa_list": wa_list, "ws_list": ws_list})
    cols = len(columns)
    rows = len(box_metrics) + 1
    last_row = rows
    start_idx = 1 if not col_index_range else int(col_index_range[0])
    # last row has two y labels (both right and left)
    specs = []
    for r in range(1, rows + 1):
        row_spec = []
        for _ in range(cols):
            row_spec.append({"secondary_y": True} if r == last_row else {})
        specs.append(row_spec)
    
    #row_heights = [0.15, 0.15, 0.15, 0.15, 0.15]
    legend_shown = {"sw": False, "mw": False, "restart_sorted": False, "strict_sorted": False, "restart_unsorted": False, "strict_unsorted": False}

    # make subplots
    fig = make_subplots(
        rows=rows,
        cols=cols,
        shared_xaxes=False,
        shared_yaxes=False,
        horizontal_spacing=0.05/cols, 
        vertical_spacing=0.05/rows,
        subplot_titles=[] * (rows * cols),
        specs=specs,
        #row_heights=row_heights
    )

    mode_color = {
        "sw": colors[0] if len(colors) > 0 else None,
        "mw": colors[3] if len(colors) > 1 else None,
        "restart_sorted": colors[1] if len(colors) > 2 else None,
        "strict_sorted": colors[2] if len(colors) > 3 else None,
        "restart_unsorted": colors[4] if len(colors) > 4 else None,
        "strict_unsorted": colors[5] if len(colors) > 5 else None,
    }

    label_map = {
        "sw": r"$A \text{(SW-TB, Liebre)}$",
        "mw": r'$A \text{(MW-WB, Flink)}$',
        "restart_sorted": r'$A^{\ast} \text{(AMO-TB)}$',
        "strict_sorted": r"$A^\ast \text{(EO-TB)}$",
        "restart_unsorted": r'$A^{\ast} \text{(AMO-WB)}$',
        "strict_unsorted": r"$A^\ast \text{(EO-WB)}$",
    }

    def collect_boxplot_values(metric, col_info):
        wa_dir = ",".join(map(str, col_info["wa_list"]))
        ws_dir = ",".join(map(str, col_info["ws_list"]))

        sort_type = col_info["sort"]
        modes_to_plot = []
        if metric not in no_sw_mw_metrics:
            if sort_type == "sorted":
                modes_to_plot.append(("_", "sw", "sw"))
            else:
                modes_to_plot.append(("_", "mw", "mw"))
        modes_to_plot += [("restart", "pane", f"restart_{sort_type}"), ("strict", "pane", f"strict_{sort_type}")]
        samples_by_mode = {k: [] for _, _, k in modes_to_plot}

        for policy, mode, key in modes_to_plot:
            if mode in ("sw", "mw"):
                for rate in injection_rates:
                    box_metric_path = os.path.join(base_path, f"{col_info['sort']}/{policy}/{mode}/{interval}/{col_info['wa']}/{col_info['ws']}/{col_info['agg']}/{rate}/aggregated_average/aggregate.average.{metric}.csv")
                    df = pd.read_csv(box_metric_path)
                    if not os.path.exists(box_metric_path) or "average" not in df.columns:
                        print(f"missing or empty average value at box_metric_path for sw or mw: {box_metric_path}")
                        continue
                    values = df["average"].tolist()
                    samples_by_mode[key].extend(values)
            else:
                for rate in injection_rates:
                    box_metric_path = os.path.join(base_path, f"{col_info['sort']}/{policy}/{mode}/{duration}/{wa_dir}/{ws_dir}/{col_info['agg']}/{rate}/aggregated_average/aggregate.average.{metric}.csv")
                    df = pd.read_csv(box_metric_path)
                    if not os.path.exists(box_metric_path):
                        print(f"missing file at box_metric_path for pane: {box_metric_path}")
                        continue
                    # get the average values with same (wa,ws) but in different repetitions
                    if all(col in df.columns for col in ["wa", "ws", "average"]):
                        average_val = df[(df["wa"] == col_info["wa"]) & (df["ws"] == col_info["ws"])]
                        values = average_val["average"].tolist()
                        samples_by_mode[key].extend(values)
        return samples_by_mode
    
    def collect_bar_time_values(col_info):
        wa_dir = ",".join(map(str, col_info["wa_list"]))
        ws_dir = ",".join(map(str, col_info["ws_list"]))
        results = {"restart": {"rc": None, "cv": None}, "strict":  {"rc": None, "cv": None}}

        for policy in ["restart", "strict"]:
            for rate in injection_rates:
                time_base_path = os.path.join(base_path, f"{col_info['sort']}/{policy}/pane/{duration}/{wa_dir}/{ws_dir}/{col_info['agg']}/{rate}/aggregated_average")
                # reconfiguration time
                rc_path = os.path.join(time_base_path, "aggregate.average.reconfiguration.time.csv")
                df_rc = pd.read_csv(rc_path)
                if df_rc is not None and "value" in df_rc.columns:
                    results[policy]["rc"] = df_rc["value"].mean()
                # converged time
                cv_path = os.path.join(time_base_path, "aggregate.average.converged.time.csv")
                df_cv = pd.read_csv(cv_path)
                if df_cv is not None and "value" in df_cv.columns:
                    results[policy]["cv"] = df_cv["value"].mean()
        return results
    # unite the y label range
    row_extents = {metric: [None, None] for metric in box_metrics}

    # boxplots in the first 5 rows
    for c, col_info in enumerate(columns, start=1):
        for r, metric in enumerate(box_metrics, start=1):
            samples = collect_boxplot_values(metric, col_info)
            # sw/mw
            if metric not in no_sw_mw_metrics:
                sw_vals = samples.get("sw", [])
                if sw_vals:
                    showlegend = not legend_shown["sw"]
                    fig.add_trace(
                        go.Box(
                            y=sw_vals,
                            name=label_map["sw"],
                            boxmean=True, 
                            legendgroup="sw",
                            marker_color=mode_color["sw"],
                            showlegend=showlegend,
                            width=0.8,
                            boxpoints=False,
                            ),
                        row=r,col=c
                    )
                    legend_shown["sw"] = legend_shown["sw"] or showlegend
                    ymin, ymax = min(sw_vals), max(sw_vals)
                    low, high = row_extents[metric]
                    row_extents[metric] = [ymin if low is None else min(low, ymin), ymax if high is None else max(high, ymax)]
                mw_vals = samples.get("mw", [])
                if mw_vals:
                    showlegend = not legend_shown["mw"]
                    fig.add_trace(
                        go.Box(
                            y=mw_vals,
                            name=label_map["mw"],
                            boxmean=True, 
                            legendgroup="mw",
                            marker_color=mode_color["mw"],
                            showlegend=showlegend,
                            width=0.8,
                            boxpoints=False,
                            ),
                        row=r,col=c
                    )
                    legend_shown["mw"] = legend_shown["mw"] or showlegend
                    ymin, ymax = min(mw_vals), max(mw_vals)
                    low, high = row_extents[metric]
                    row_extents[metric] = [ymin if low is None else min(low, ymin), ymax if high is None else max(high, ymax)]
            # restart
            sort_type = col_info["sort"]
            restart_key = f"restart_{sort_type}"
            strict_key = f"strict_{sort_type}"

            restart_vals = samples.get(restart_key, [])
            if restart_vals:
                showlegend = not legend_shown[restart_key]
                fig.add_trace(
                    go.Box(
                        y=restart_vals,
                        name=label_map[restart_key], 
                        boxmean=True, 
                        legendgroup=restart_key,
                        marker_color=mode_color[restart_key], 
                        showlegend=showlegend,
                        width=0.8,
                        boxpoints=False,
                        ),
                    row=r, col=c
                )
                legend_shown[restart_key] = legend_shown[restart_key] or showlegend
                ymin, ymax = min(restart_vals), max(restart_vals)
                low, high = row_extents[metric]
                row_extents[metric] = [
                    ymin if low is None else min(low, ymin), 
                    ymax if high is None else max(high, ymax)]
            # strict
            strict_vals = samples.get(strict_key, [])
            if strict_vals :
                showlegend = not legend_shown[strict_key]
                fig.add_trace(
                    go.Box(
                        y=strict_vals,
                        name=label_map[strict_key], 
                        boxmean=True, 
                        legendgroup=strict_key,
                        marker_color=mode_color[strict_key],
                        showlegend=showlegend,
                        width=0.8,
                        boxpoints=False,
                        ),
                    row=r, col=c
                )
                legend_shown[strict_key] = legend_shown[strict_key] or showlegend
                ymin, ymax = min(strict_vals), max(strict_vals)
                low, high = row_extents[metric]
                row_extents[metric] = [
                    ymin if low is None else min(low, ymin), 
                    ymax if high is None else max(high, ymax)]

    # unit the y axis for each row (log scale for boxplots)
    for r, metric in enumerate(box_metrics, start=1):
        low, high = row_extents[metric]
        # # linear y axis by default
        # use_log = False
        # if (low is not None and high is not None and low > 0 and high > 0):
        #     span_log = math.log(high) - math.log(low)
        #     use_log = (span_log >= 1.0) and (metric != "CPU-agg-average")

        # for c in range(1, cols + 1):
        #     if use_log: # log y axis
        #         fig.update_yaxes(
        #             type="log",
        #             dtick=1,
        #             exponentformat="power",   # ticks show 10^n
        #             showexponent="all",
        #             row=r, col=c
        #         )
        #     else: # linear y axis
        #         if (low is not None and high is not None and low != high):
        #             pad = 0.02 * (high - low)
        #             yrange = [low - pad, high + pad]
        #         else:
        #             yrange = None
        #         fig.update_yaxes(
        #             type="linear",
        #             range=yrange,
        #             tickmode="auto",
        #             row=r, col=c
        #             )
        if low is None or high is None:
            continue
        print("metric", metric, "low", low, "high", high)

        # log_low = math.log10(low / 1.005)
        # log_high = math.log10(high * 1.005)

        # exp_min = math.floor(log_low)
        # exp_max = math.ceil(log_high)

        # main_tickvals = [10 ** e for e in range(exp_min, exp_max + 1)]
        # main_ticktext = [f"$10^{{{e}}}$" for e in range(exp_min, exp_max + 1)]

        # aux_base = [2, 4, 6, 8]
        # aux_tickvals = aux_base 
        # aux_ticktext = [f"${v}$" for v in aux_base]

        # tickvals = main_tickvals + aux_tickvals
        # ticktext = main_ticktext + aux_ticktext

        # for c in range(1, cols + 1):
        #     fig.update_yaxes(
        #         type="log",
        #         range=[log_low, log_high],
        #         tickmode="array",
        #         tickvals=tickvals,
        #         ticktext=ticktext,
        #         exponentformat="power", 
        #         # showexponent="all",
        #         showticklabels=(c == 1),
        #         row=r, col=c,
        #     )


        yrange = [math.log10(low / 1.005), math.log10(high * 1.005)]
        for c in range(1, cols + 1):    
            fig.update_yaxes(
                type="log",
                range=yrange,
                exponentformat="power",   # ticks show 10^n
                showexponent="all",
                row=r, col=c
            )
            fig.update_yaxes(showticklabels=(c==1), row=r, col=c)

        fig.update_yaxes(
            title_text=f"{y_labels.get(metric, metric)}",
            title_standoff=2, automargin=True,
            title_font=dict(size=15), tickfont=dict(size=15),
            row=r, col=1
        )

    # last row: bar plots
    # collect rc/cv to unify the y axis
    rc_all, cv_all = [], []
    bars_cache = {}
    for c, col_info in enumerate(columns, start=1):
        if c % 2 == 0:
            continue
        bars = collect_bar_time_values(col_info)
        bars_cache[c] = bars

        # collect rc values
        for v in [bars["restart"]["rc"], bars.get("strict", {}).get("rc")]:
            if v is not None:
                rc_all.append(v)
        # collect cv values
        for v in [bars["restart"]["cv"], bars.get("strict", {}).get("cv")]:
            if v is not None:
                cv_all.append(v)

    # get the y axis's range for RC
    rc_pos = [v for v in rc_all if v > 0]
    if rc_pos:
        low, high = min(rc_pos), max(rc_pos)
        rc_range = [math.log10(low / 1.1), math.log10(high * 1.1)]
    else:
        rc_range = None
    # for CV
    cv_pos = [v for v in cv_all if v > 0]
    if cv_pos:
        low, high = min(cv_pos), max(cv_pos)
        cv_range = [math.log10(low / 1.1), math.log10(high * 1.1)]
    else:
        cv_range = None

    # plot bar charts
    first_bar_col = 1
    last_bar_col = cols if (cols % 2 == 1) else (cols - 1)
    for c, col_info in enumerate(columns, start=1):
        if c % 2 == 0:
            continue
        bars = bars_cache[c]
        x_label = ["RC", "CV"]

        sort_type = col_info["sort"]
        restart_key = f"restart_{sort_type}"
        strict_key = f"strict_{sort_type}"
        # only shows the legend when this mode appears in the first time
        show_restart_legend = not legend_shown[restart_key]
        show_strict_legend = not legend_shown[strict_key]
        # restrat: RC/CV
        fig.add_trace(
            go.Bar(
                x=[x_label[0]], 
                y=[bars["restart"]["rc"]], 
                name=f"(RC/CV) {label_map[restart_key]}",
                marker_color=mode_color[restart_key],
                showlegend=show_restart_legend,
                width=0.2
                ),
            row=last_row, col=c, 
            secondary_y=False
        )
        fig.add_trace(
            go.Bar(x=[x_label[1]],
                   y=[bars["restart"]["cv"]], 
                   name=label_map[restart_key],
                   marker_color=mode_color[restart_key],
                   showlegend=False,
                   width=0.2
                   ),
            row=last_row, col=c, 
            secondary_y=True
        )
        legend_shown[restart_key] = legend_shown[restart_key] or show_restart_legend

        # strict
        fig.add_trace(
            go.Bar(
                x=[x_label[0]], 
                y=[bars["strict"]["rc"]], 
                name=f"(RC) {label_map[strict_key]}",
                marker_color=mode_color[strict_key],
                showlegend=show_strict_legend,
                width=0.2
                ),
            row=last_row, col=c, 
            secondary_y=False
        )
        legend_shown[strict_key] = legend_shown[strict_key] or show_strict_legend
        # fig.add_trace(
        #     go.Bar(x=[x_label[1]],
        #            y=[bars["strict"]["cv"]], 
        #            name="strict",
        #            marker_color=colors[-2] if len(colors)>4 else None,
        #            showlegend=False
        #            ),
        #     row=last_row, col=c, 
        #     secondary_y=True
        # )
        if c == cols:
            domain_right = 1.0 - 1e-9
        else:
            domain_right = (c + 0.95) * (1 / cols)
        domain_left = (c - 1) * (1 / cols)
        # only show the y label in the first column
        fig.update_yaxes(title_text=("RC (s)" if c==1 else None), 
                         title_standoff=3, automargin=True, 
                         type="log", range=rc_range,
                         exponentformat="power", showexponent="all", 
                         title_font=dict(size=15), showticklabels=(c==1), tickfont=dict(size=15), 
                         row=last_row, col=c, secondary_y=False)
        fig.update_yaxes(title_text=("CV (s)" if c==last_bar_col else None), 
                         title_standoff=0, automargin=True, 
                         type="log", range=cv_range,
                         exponentformat="power", showexponent="all", 
                         title_font=dict(size=15), showticklabels=(c==last_bar_col), tickfont=dict(size=15), 
                         row=last_row, col=c, secondary_y=True)
        fig.update_xaxes(showticklabels=True, tickfont=dict(size=15), title_text=None, 
                         type="category", categoryorder="array", categoryarray=["reconfiguration time", "convergence time"], 
                         row=last_row, col=c, 
                         domain=[domain_left, domain_right])
    
    # add labels for each columns
    for c, col_info in enumerate(columns, start=1):
        num = start_idx + c - 1
        # title_text = f"#{num}:wa={col_info['wa']},ws={col_info['ws']}<br>{col_info['sort']}/{col_info['agg']}"
        title_text = f"#{num}"
        fig.add_annotation(
            text=title_text,
            font=dict(size=15),
            xref=f"x{(c if c>1 else '')} domain", 
            yref=f"y{(1 if 1>1 else '')} domain",
            x=0.5, y=1.13, 
            showarrow=False, 
            align="center",
            row=1, col=c
        )

    # adjust the gap between different columns
    for r in range(1, len(box_metrics) + 1):
        for c in range(1, cols + 1):
            fig.update_xaxes(showticklabels=False, title_text=None, row=r, col=c, domain=[(c - 1) * (1 / cols), (c if c % 2 == 1 else c - 0.05) * (1 / cols)])

    # plot a frame for each subplot
    borders = []
    for i in range(1, rows * cols + 1):
        xax = getattr(fig.layout, f"xaxis{'' if i == 1 else i}", None)
        yax = getattr(fig.layout, f"yaxis{'' if i == 1 else i}", None)
        if not xax or not yax or xax.domain is None or yax.domain is None:
            continue
        x0, x1 = xax.domain[0], xax.domain[1]
        y0, y1 = yax.domain[0], yax.domain[1]
        borders.append(dict(
            type="rect",
            xref="paper", yref="paper",   
            x0=x0, x1=x1, y0=y0, y1=y1,
            line=dict(color="gray", width=1),
            fillcolor="rgba(0,0,0,0)", # transparent fill
            layer="above"
        ))

    H = 210 * rows
    W = 180 * cols  
    fig.update_layout(
        height=H,
        width=W,
        template=None,
        plot_bgcolor="white",
        boxmode="group", boxgap=0.0, boxgroupgap=0.0,
        barmode="group", bargap=0.6, bargroupgap=0.0,
        # title=f" aggregated metrics plot",
        legend=dict(orientation="h", yanchor="bottom", y=1.01, xanchor="center", x=0.5, font=dict(size=20)),
        shapes=borders,
        margin=dict(t=8,b=30,r=20)
    )
    fig.write_html(os.path.join(base_path, html_path))
    fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
    fig.show()