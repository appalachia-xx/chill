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

# exp5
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
    legend_shown = {"sw": False, "mw": False, "restart": False, "strict": False}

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
        "mw": colors[1] if len(colors) > 1 else None,
        "restart": colors[2] if len(colors) > 2 else None,
        "strict": colors[3] if len(colors) > 3 else None,
    }

    label_map = {
        "sw": "Liebre SW",
        "mw": "Flink MW",
        "restart": "AMO",
        "strict": "EO",
    }

    def collect_boxplot_values(metric, col_info):
        wa_dir = ",".join(map(str, col_info["wa_list"]))
        ws_dir = ",".join(map(str, col_info["ws_list"]))

        modes_to_plot = []
        if metric not in no_sw_mw_metrics:
            if col_info["sort"] == "sorted":
                modes_to_plot.append(("_", "sw", "sw"))
            else:
                modes_to_plot.append(("_", "mw", "mw"))
        modes_to_plot += [("restart", "pane", "restart"), ("strict", "pane", "strict")]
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
            restart_vals = samples.get("restart", [])
            print()
            if restart_vals:
                showlegend = not legend_shown["restart"]
                fig.add_trace(
                    go.Box(
                        y=restart_vals,
                        name=label_map["restart"], 
                        boxmean=True, 
                        legendgroup="restart",
                        marker_color=mode_color["restart"], 
                        showlegend=showlegend,
                        width=0.8,
                        boxpoints=False,
                        ),
                    row=r, col=c
                )
                legend_shown["restart"] = legend_shown["restart"] or showlegend
                ymin, ymax = min(restart_vals), max(restart_vals)
                low, high = row_extents[metric]
                row_extents[metric] = [ymin if low is None else min(low, ymin), ymax if high is None else max(high, ymax)]
            # strict
            strict_vals = samples.get("strict", [])
            if strict_vals :
                showlegend = not legend_shown["strict"]
                fig.add_trace(
                    go.Box(
                        y=strict_vals,
                        name=label_map["strict"], 
                        boxmean=True, 
                        legendgroup="strict",
                        marker_color=mode_color["strict"],
                        showlegend=showlegend,
                        width=0.8,
                        boxpoints=False,
                        ),
                    row=r, col=c
                )
                legend_shown["strict"] = legend_shown["strict"] or showlegend
                ymin, ymax = min(strict_vals), max(strict_vals)
                low, high = row_extents[metric]
                row_extents[metric] = [ymin if low is None else min(low, ymin), ymax if high is None else max(high, ymax)]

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
            title_standoff=10, automargin=True,
            title_font=dict(size=24), tickfont=dict(size=20),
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

        show_restart_legend = (c == 1)
        show_strict_legend = (c == 1)
        # restrat
        fig.add_trace(
            go.Bar(
                x=[x_label[0]], 
                y=[bars["restart"]["rc"]], 
                name=f"(RC/CV) {label_map['restart']}",
                # legendgroup="restart",
                # offsetgroup="restart",
                marker_color=colors[-1] if len(colors)>3 else None,
                showlegend=show_restart_legend
                ),
            row=last_row, col=c, 
            secondary_y=False
        )
        fig.add_trace(
            go.Bar(x=[x_label[1]],
                   y=[bars["restart"]["cv"]], 
                   name="restart",
                #    legendgroup="restart",
                #    offsetgroup="restart",
                   marker_color=colors[-1] if len(colors)>4 else None,
                   showlegend=False
                   ),
            row=last_row, col=c, 
            secondary_y=True
        )
        # strict
        fig.add_trace(
            go.Bar(
                x=[x_label[0]], 
                y=[bars["strict"]["rc"]], 
                name=f"(RC) {label_map['strict']}",
                # legendgroup="strict",
                # offsetgroup="strict",
                marker_color=colors[-2] if len(colors)>3 else None,
                showlegend=show_strict_legend
                ),
            row=last_row, col=c, 
            secondary_y=False
        )
        # fig.add_trace(
        #     go.Bar(x=[x_label[1]],
        #            y=[bars["strict"]["cv"]], 
        #            name="strict",
        #         #    legendgroup="strict",
        #         #    offsetgroup="strict",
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
                         title_font=dict(size=24), showticklabels=(c==1), tickfont=dict(size=20), 
                         row=last_row, col=c, secondary_y=False)
        fig.update_yaxes(title_text=("CV (s)" if c==last_bar_col else None), 
                         title_standoff=0, automargin=True, 
                         type="log", range=cv_range,
                         exponentformat="power", showexponent="all", 
                         title_font=dict(size=24), showticklabels=(c==last_bar_col), tickfont=dict(size=20), 
                         row=last_row, col=c, secondary_y=True)
        fig.update_xaxes(showticklabels=True, tickfont=dict(size=20), title_text=None, 
                         type="category", categoryorder="array", categoryarray=["reconfiguration time", "convergence time"], 
                         row=last_row, col=c, 
                         domain=[domain_left, domain_right])
    
    # fig.add_annotation(
    #     text="0",
    #     xref="x domain", yref="y domain",
    #     x=0.0, y=0.0, # bottom left corner                 
    #     xanchor="left", yanchor="top",
    #     showarrow=False,
    #     font=dict(size=11),
    #     xshift=-12,
    #     yshift=0,                   
    #     row=last_row, col=first_bar_col
    # )

    # fig.add_annotation(
    #     text="0",
    #     xref="x domain", yref="y domain",
    #     x=1.0, y=0.0, # bottom right corner                 
    #     xanchor="left", yanchor="top",
    #     showarrow=False,
    #     font=dict(size=11),
    #     yshift=0,                   
    #     row=last_row, col=last_bar_col
    # )
    
    # add labels for each columns
    for c, col_info in enumerate(columns, start=1):
        num = start_idx + c - 1
        # title_text = f"#{num}:wa={col_info['wa']},ws={col_info['ws']}<br>{col_info['sort']}/{col_info['agg']}"
        title_text = f"#{num}"
        fig.add_annotation(
            text=title_text,
            font=dict(size=24),
            xref=f"x{(c if c>1 else '')} domain", 
            yref=f"y{(1 if 1>1 else '')} domain",
            x=0.5, y=1.15, 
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
        legend=dict(orientation="h", yanchor="bottom", y=1.02, xanchor="center", x=0.5, font=dict(size=24)),
        shapes=borders,
        margin=dict(t=0,b=30,r=10)
    )
    fig.write_html(os.path.join(base_path, html_path))
    fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
    fig.show()




















# exp3/4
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

def generate_aggregated_and_averageFilesForExp3(base_path, duration, wa_values, ws_values, injection_rates, repetitions, policy_mode_agg_list, usecase, duration_by_mode=None):
    metrics = ["throughput.rate", "latency.average", "CPU-agg.average", "windowsChange.count", "paneLength.average", "reconfiguration.time", "converged.time", "injectionrate.rate", "outrate.rate"]

    policy_mode_agg_list = policy_mode_agg_list

    def _join_nums(nums):
        return ",".join(str(x) for x in nums)
    
    def write_aggregated_and_average(metric_path, metric, values, repetitions, usecase):
        if not values:
            return
        df_agg = pd.concat(values, axis=1)
        # write to aggregated folder
        aggregated_dir = os.path.join(metric_path, "aggregated")
        os.makedirs(aggregated_dir, exist_ok=True)
        agg_path = os.path.join(aggregated_dir, f"aggregated.{metric}.csv")
        df_agg.to_csv(agg_path, index=False, header=False)
        # write to average folder
        df = pd.read_csv(agg_path, header=None)
        df.replace(-1, np.nan, inplace=True)
        numer = df.sum(axis=1, skipna=True)
        denom = df.notna().sum(axis=1)
        avg_series = (numer / denom).fillna(0)
        if metric in ["throughput.rate", "latency.average", "windowsChange.count", "reconfiguration.time", "converged.time", "injectionrate.rate", "outrate.rate"]:
            avg_series /= 1000.0
        if usecase == "synthetic" and metric == "paneLength.average":
            avg_series /= 1000.0

        average_dir = os.path.join(metric_path, "average")
        os.makedirs(average_dir, exist_ok=True)
        avg_path = os.path.join(average_dir, f"average.{metric}.csv")
        avg_series.to_csv(avg_path, index=False, header=False)
    
    mode_duration = duration_by_mode or {}
    for policy, mode, agg in policy_mode_agg_list:
        mode_duration = duration_by_mode.get(mode, duration)
        for wa_list, ws_list in zip(wa_values, ws_values):
            wa_dir = _join_nums(wa_list)
            ws_dir = _join_nums(ws_list)
            for rate in injection_rates:
                if mode == "pane":
                    grouped_metric_dir = os.path.join(base_path, f"{policy}/{mode}/{mode_duration}/{wa_dir}/{ws_dir}/{agg}/{rate}")
                    for metric in metrics:
                        value_list = []
                        all_exist = True
                        for repetition in repetitions:
                            metric_path = os.path.join(grouped_metric_dir, f"{repetition}/{metric}.csv")
                            if not os.path.exists(metric_path):
                                # print(f"missing: {metric_path}")
                                all_exist = False
                                break
                            df = pd.read_csv(metric_path, names=["ts", "value"])
                            value_list.append(df["value"].reset_index(drop=True))
                            if not all_exist:
                                continue
                            write_aggregated_and_average(grouped_metric_dir, metric, value_list, repetitions, usecase)
                else:
                    for wa in wa_list:
                        for ws in ws_list:
                            metric_dir = os.path.join(base_path, f"{policy}/{mode}/{mode_duration}/{wa}/{ws}/{agg}/{rate}")
                            for metric in metrics:
                                value_list = []
                                all_exist = True
                                for repetition in repetitions:
                                    metric_path = os.path.join(metric_dir, f"{repetition}/{metric}.csv")
                                    if not os.path.exists(metric_path):
                                        # print(f"missing: {metric_path}")
                                        all_exist = False
                                        break
                                    df = pd.read_csv(metric_path, names=["ts", "value"])
                                    value_list.append(df["value"].reset_index(drop=True))
                                if not all_exist:
                                    continue
                                write_aggregated_and_average(metric_dir, metric, value_list, repetitions, usecase)
    print(f"saved in all at agg_dir and avg_dir")


def plot_metrics_by_rate_plotlyExp3(base_path, colors, duration, wa_values, ws_values, injection_rates, interval, policy_mode_list, sorts, aggs, html_path):
    metrics = ["throughput.rate", "latency.average", "CPU-agg.average", "paneActive.average", "paneLength.average"]
    bar_metrics = ["reconfiguration.time", "converged.time"]

    # column labels
    def join_nums(nums):
        return ",".join(map(str, nums))

    # each (wa,ws) has 4 columns
    cols_per_config = len(sorts) * len(aggs)
    total_cols = len(wa_values) * cols_per_config
    spacer_row = len(metrics) + 1
    total_rows = len(metrics) + 2
    last_row = total_rows

    # last row has two y labels (both right and left)
    specs = []
    for r in range(1, total_rows + 1):
        row_spec = []
        for _ in range(total_cols):
            row_spec.append({"secondary_y": True} if r == last_row else {})
        specs.append(row_spec)
    
    row_heights = [0.15, 0.15, 0.15, 0.15, 0.15, 0.03, 0.15]

    # make subplots
    fig = make_subplots(
        rows=total_rows,
        cols=total_cols,
        shared_xaxes=True,
        shared_yaxes=False,
        horizontal_spacing=0, 
        vertical_spacing=0,
        subplot_titles=[
        ] * (total_rows * total_cols),
        specs=specs,
        row_heights=row_heights
    )

    col_meta = []
    for i, (wa_list, ws_list) in enumerate(zip(wa_values, ws_values)):
        wa_dir = join_nums(wa_list)
        ws_dir = join_nums(ws_list)
        for sort in sorts:
            for agg in aggs:
                col_meta.append((wa_dir, ws_dir, sort, agg, wa_list, ws_list))

    # the first row has the title
    for c, (wa_dir, ws_dir, sort, agg, _, _ ) in enumerate(col_meta, start=1):
        title_txt = f"wa=({wa_dir}), ws=({ws_dir})<br>{sort}/{agg}"
        fig.add_annotation(
            text=title_txt,
            xref=f"x{c if c>1 else ''} domain",
            yref=f"paper",
            x=0.5,
            y=1.03,
            showarrow=False,
            font=dict(size=12)
        )

    y_labels = {
        "throughput.rate": "throughput (10³ t/s)",
        "latency.average": "latency (s)",
        "CPU-agg.average": "average cpu-agg",
        "paneActive.average": "active panes count (10³)",
        "paneLength.average": "average pane length (s)",
    }
    # duration_by_mode_ms = {"sw": 180000, "mw": 180000, "pane": 360000}
    rate = injection_rates[0]
    interval_sec = interval // 1000

    # pick the switch (wa,ws)
    def pick_pairs(wa_list, ws_list):
        wa1 = wa_list[0]
        ws1 = ws_list[0]
        wa2 = wa_list[1] if len(wa_list) > 1 else wa1
        ws2 = ws_list[1] if len(ws_list) > 1 else ws1
        return (wa1, ws1), (wa2, ws2)

    # plot each column
    legend_added = {"sw": False, "mw": False}
    for col_idx, (wa_dir, ws_dir, sort_name, agg, wa_list_col, ws_list_col) in enumerate(col_meta, start=1):
        # the first 5 rows: line chart
        rc_val = 0.0
        for (policy, mode) in policy_mode_list:
            if mode != "pane":
                continue
            rc_path = os.path.join(base_path, f"{sort_name}/{policy}/{mode}/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}/average/average.reconfiguration.time.csv")
            if os.path.exists(rc_path):
                rc_vals = pd.read_csv(rc_path, header=None).iloc[:, 0].to_numpy()
                if rc_vals.size > 0 and np.isfinite(rc_vals[-1]):
                    rc_val = float(rc_vals[-1])
                    break
        # switch position
        switch_x = float(interval_sec) + float(rc_val) if rc_val is not None else interval_sec

        # laebl text
        (wa_start, ws_start), (wa_switch, ws_switch) = pick_pairs(wa_list_col, ws_list_col)
        start_label = f"({wa_start},{ws_start})"
        switch_label = f"({wa_switch},{ws_switch})"

        col_max_len = 1 # max length of first 5 rows
        EPS = 1e-9

        for row_idx, metric in enumerate(metrics, start=1):
            drew_any = False
            row_ymax = None # to set the hight for the switch label
            # plot line for each policy and mode
            for p_i, (policy, mode) in enumerate(policy_mode_list):
                if mode == "pane":
                    avg_path = os.path.join(base_path, f"{sort_name}/{policy}/{mode}/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}/average/average.{metric}.csv")
                    if not os.path.exists(avg_path):
                        continue
                    y = pd.read_csv(avg_path, header=None).iloc[:, 0].to_numpy()
                    if y.size == 0:
                        continue
                    key = (row_idx, col_idx)
                    if metric in metrics:
                        # if np.nanmin(y) <= 0:
                        #     print("negative:", avg_path, "min=", float(np.nanmin(y)))
                        y = np.where(y < 0, EPS, y)
                        # push_pos_vals(key, y) # for log, only get finite and postive values
                    x = np.arange(1, len(y) + 1) # first row is the first second
                    col_max_len = max(col_max_len, len(y))   

                    fig.add_trace(
                        go.Scatter(
                            x=x,
                            y=y,
                            mode="lines",
                            name=f"{policy}/{mode}",
                            line=dict(
                                color=colors[p_i  % len(colors)],
                                width=2
                                ),
                            legendgroup=f"{policy}/{mode}",
                            showlegend=(col_idx == 1 and row_idx == 1) 
                        ),
                        row=row_idx,
                        col=col_idx
                    )
                    drew_any = True
                    ymax = float(np.nanmax(y))
                    row_ymax = ymax if row_ymax is None else max(row_ymax, ymax)
                # sw/mw
                else:
                    if policy == "_" and mode in ("sw", "mw"):
                        color_sw = colors[0] if len(colors) >= 1 else "slateblue"
                        color_mw = colors[1] if len(colors) >= 2 else color_sw
                        line_color = color_sw if mode == "sw" else color_mw
                        pairs = [(wa_seg, ws_seg) for wa_seg in wa_list_col for ws_seg in ws_list_col]
                        for k, (wa_seg, ws_seg) in enumerate(pairs):
                            avg_path = os.path.join(base_path, f"{sort_name}/{policy}/{mode}/{interval}/{wa_seg}/{ws_seg}/{agg}/{rate}/average/average.{metric}.csv")
                            if not os.path.exists(avg_path):
                                continue
                            y_seg = pd.read_csv(avg_path, header=None).iloc[:, 0].to_numpy()
                            if y_seg.size == 0:
                                continue
                            key = (row_idx, col_idx)
                            if metric in metrics:
                                # if np.nanmin(y_seg) <= 0:
                                #     print("negative:", avg_path, "min=", float(np.nanmin(y_seg)))
                                y_seg = np.where(y_seg < 0, EPS, y_seg)
                                # push_pos_vals(key, y_seg)
                            x_seg = np.arange(1, len(y_seg) + 1) + k * interval_sec
                            show = (not legend_added[mode]) and (k == 0)
                            fig.add_trace(
                                go.Scatter(
                                    x=x_seg,
                                    y=y_seg, 
                                    mode="lines",
                                    name=mode,
                                    line=dict(
                                        color=line_color,
                                        width=2
                                        ),
                                    legendgroup=mode,
                                    showlegend=show
                                ),
                                row=row_idx,
                                col=col_idx
                            )
                            if show:
                                legend_added[mode] = True
                            col_max_len = max(col_max_len, k * interval_sec + len(y_seg))
                            ymax = float(np.nanmax(y_seg))
                            row_ymax = ymax if (row_ymax is None) else max(row_ymax, ymax)

            # only show y labels in the first column
            if drew_any and col_idx == 1:
                fig.update_yaxes(title_text=y_labels.get(metric, metric), row=row_idx, col=col_idx)
            
            if drew_any:
                # verticle line：x=0/switch_x
                fig.add_vline(x=0, line_width=1, line_dash="dash", line_color="gray", row=row_idx, col=col_idx) # start
                fig.add_vline(x=switch_x, line_width=1, line_dash="dash", line_color="gray", row=row_idx, col=col_idx)  # switch

                # put the switch label in the 95% of the height
                y_anno = (row_ymax * 0.95) if (row_ymax is not None and np.isfinite(row_ymax)) else 1.0
                fig.add_annotation(x=0, y=y_anno, text=start_label, showarrow=False,
                                   xanchor="left", yanchor="bottom",
                                   font=dict(size=10, color="red"),
                                   row=row_idx, col=col_idx)  # (wa_start,ws_start)

                fig.add_annotation(x=switch_x, y=y_anno, text=switch_label, showarrow=False,
                                   xanchor="left", yanchor="bottom",
                                   font=dict(size=10, color="red"),
                                   row=row_idx, col=col_idx)  # (wa_switch,ws_switch)

        # spacer row to give some blank space between 5th and last row
        fig.update_xaxes(visible=False, row=spacer_row, col=col_idx)
        fig.update_yaxes(visible=False, row=spacer_row, col=col_idx) # make sure the verticle line of x=0 visible

        x_max = max(col_max_len, int(np.ceil(switch_x)))
        fig.update_xaxes(range=[0, x_max + 1], row=5, col=col_idx)

        # last row of bar charts for reconfiguratin time and converged time
        rc_restart = rc_strict = cv_restart = cv_strict = None
        for policy in ("restart", "strict"):
            base_dir = os.path.join(base_path, f"{sort_name}/{policy}/{mode}/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}/average/")
            if not os.path.isdir(base_dir):
                print(f"missing path for reconfiguration/converged time: {base_dir}")
                continue
            reconfigurationtime_path = os.path.join(base_dir, "average.reconfiguration.time.csv")
            converged_path = os.path.join(base_dir, "average.converged.time.csv")

            reconfigurationtime_vals = pd.read_csv(reconfigurationtime_path, header=None).iloc[:, 0].to_numpy() if os.path.exists(reconfigurationtime_path) else None
            converged_vals = pd.read_csv(converged_path, header=None).iloc[:, 0].to_numpy() if os.path.exists(converged_path) else None

            rc_val = reconfigurationtime_vals[-1] if reconfigurationtime_vals is not None and reconfigurationtime_vals.size > 0 else None
            cv_val = converged_vals[-1] if converged_vals is not None and converged_vals.size > 0 else None
            if reconfigurationtime_vals is None and converged_vals is None:
                print(f"missing {reconfigurationtime_path} and {converged_path}")
                continue
            if policy == "restart":
                rc_restart, cv_restart = rc_val, cv_val
                # print(f"(policy : {policy}) rc_restart: {rc_restart}, cv_restart: {cv_restart}")
            else: # strict
                rc_strict, cv_strict = rc_val, cv_val
                # print(f"(policy : {policy}) rc_strict: {rc_strict}, cv_strict: {cv_strict}")

        color_restart = colors[-1] if len(colors) >= 1 else "slateblue"
        color_strict = colors[-2] if len(colors) >= 2 else color_restart
        # only show the legend in the first column
        show_legend_restart = (col_idx == 1)
        show_legend_strict = (col_idx == 1)

        # left y label：reconfiguration (restart, strict)
        if rc_restart is not None:
            fig.add_trace(
                go.Bar(
                    x=["reconfiguration time"],
                    y=[rc_restart],
                    name="restart",
                    marker_color=color_restart,
                    opacity=0.85,
                    legendgroup="restart",
                    showlegend=show_legend_restart
                ),
                row=last_row,
                col=col_idx,
                secondary_y=False
            )
        if rc_strict is not None:
            fig.add_trace(
                go.Bar(
                    x=["reconfiguration time"],
                    y=[rc_strict],
                    name="strict",
                    marker_color=color_strict,
                    opacity=0.85,
                    legendgroup="strict",
                    showlegend=show_legend_strict
                ),
                row=last_row,
                col=col_idx,
                secondary_y=False
            )

        # right y label：converged (restart, strict)
        if cv_restart is not None:
            fig.add_trace(
                go.Bar(
                    x=["converged time"],
                    y=[cv_restart],
                    name="restart",
                    marker_color=color_restart,
                    opacity=0.85,
                    legendgroup="restart",
                    showlegend=False
                ),
                row=last_row,
                col=col_idx,
                secondary_y=True
            )
        if cv_strict is not None:
            fig.add_trace(
                go.Bar(
                    x=["converged time"],
                    y=[cv_strict],
                    name="strict",
                    marker_color=color_strict,
                    opacity=0.85,
                    legendgroup="strict",
                    showlegend=False
                ),
                row=last_row,
                col=col_idx,
                secondary_y=True
            )

        # left y laebl for the last row
        if col_idx == 1:
            fig.update_yaxes(title_text="reconfiguration time (s)", showticklabels=True, row=last_row, col=col_idx, secondary_y=False)
        else:
            fig.update_yaxes(title_text=None, showticklabels=False, row=last_row, col=col_idx, secondary_y=False)
        # right y laebl for the last row
        if col_idx == total_cols:
            fig.update_yaxes(title_text="converged time (s)", showticklabels=True, row=last_row, col=col_idx, secondary_y=True)
        else:
            fig.update_yaxes(title_text=None, showticklabels=False, row=last_row, col=col_idx, secondary_y=True)

    # show timstamp in the 5th row
    for c in range(1, total_cols + 1):
        for r in range(1, 5):
            fig.update_xaxes(showticklabels=False, row=r, col=c)
        fig.update_xaxes(title_text="timestamp (s)", title_font=dict(size=11), showticklabels=True, row=5, col=c)
        fig.update_xaxes(showticklabels=True, zeroline=False, row=last_row, col=c)
    # grid
    for r in range(1, total_rows + 1):
        for c in range(1, total_cols + 1):
            fig.update_xaxes(showgrid=False, zeroline=False, row=r, col=c)
            fig.update_yaxes(showgrid=True, zeroline=False, row=r, col=c)
    for c in range(1, total_cols + 1):
        if r == last_row:
            fig.update_yaxes(type="log", row=r, col=c, secondary_y=True)

    # plots in the same row share the same y label
    for r in range(1, len(metrics) + 1):
        for c in range(2, total_cols + 1):
            fig.update_yaxes(matches=f'y{(r-1) * total_cols + 1}' if (r-1) * total_cols + 1 > 1 else 'y', row=r, col=c)
    # only show the y laebl in the first column
    for r in range(1, len(metrics) + 1):
        for c in range(1, total_cols + 1):
            if c == 1:
                fig.update_yaxes(showticklabels=True, row=r, col=c)
            else:
                fig.update_yaxes(showticklabels=False, row=r, col=c)
    # bar plot
    for c in range(1, total_cols + 1):
        if c == 1:
            fig.update_yaxes(showticklabels=True, row=last_row, col=c, secondary_y=False)
        else:
            fig.update_yaxes(showticklabels=False, row=last_row, col=c, secondary_y=False)
        fig.update_yaxes(showticklabels=(c == total_cols), row=last_row, col=c, secondary_y=True)

    fig.update_layout(
        height=200*total_rows,
        width=600*total_cols,
        barmode="group",
        bargap=0.6,
        legend=dict(orientation="h", yanchor="bottom", y=1.08, xanchor="left", x=0.0)
    )

    fig.write_html(os.path.join(base_path, html_path))
    fig.show()




def generate_aggregatedFilesForExps(base_path, duration, wa_values, ws_values, injection_rates, repetitions):
    metrics = ["latency.average", "injectionrate.rate", "outrate.rate", "throughput.rate", "CPU-agg.average"]

    policy_mode_list = [("restart", "pane"), ("strict", "pane")]

    def _join_nums(nums):
        return ",".join(str(x) for x in nums)
    
    for policy, mode in policy_mode_list:
        for wa_list, ws_list in zip(wa_values, ws_values):
            wa_dir = _join_nums(wa_list)
            ws_dir = _join_nums(ws_list)
            for rate in injection_rates:
                grouped_metric_dir = os.path.join(base_path, f"{policy}/{mode}/{duration}/{wa_dir}/{ws_dir}/{rate}")

                waws_grouped = os.path.isdir(grouped_metric_dir)

                for metric in metrics:
                    value_list = []
                    all_exist = True
                    if waws_grouped:
                        for repetition in repetitions:
                            metric_path = os.path.join(grouped_metric_dir, f"{repetition}/{metric}.csv")
                            aggregated_dir = os.path.join(grouped_metric_dir, "aggregated")
                            os.makedirs(aggregated_dir, exist_ok=True)
                            if not os.path.exists(metric_path):
                                print(f"missing: {metric_path}")
                                all_exist = False
                                break
                            df = pd.read_csv(metric_path, names=["ts", "value"])
                            value_list.append(df["value"].reset_index(drop=True))
                            if not all_exist:
                                continue
                            df_agg = pd.concat(value_list, axis=1)
                            grouped_agg_output_path = os.path.join(aggregated_dir, f"aggregated.{metric}.csv")
                            df_agg.to_csv(grouped_agg_output_path, index=False, header=False)
                    else:
                        for wa in wa_list:
                            for ws in ws_list:
                                for repetition in repetitions:
                                    metric_dir = os.path.join(base_path, f"{policy}/{mode}/{duration}/{wa}/{ws}/{rate}")
                                    aggregated_dir = os.path.join(metric_dir, "aggregated")
                                    os.makedirs(aggregated_dir, exist_ok=True)

                                    value_list = []
                                    all_exist = True
                                    for repetition in repetitions:
                                        metric_path = os.path.join(metric_dir, f"{repetition}/{metric}.csv")
                                        if not os.path.exists(metric_path):
                                            print(f"missing: {metric_path}")
                                            all_exist = False
                                            break
                                        df = pd.read_csv(metric_path, names=["ts", "value"])
                                        value_list.append(df["value"].reset_index(drop=True))
                                    if not all_exist:
                                        continue

                                    df_agg = pd.concat(value_list, axis=1)
                                    agg_output_path = os.path.join(aggregated_dir, f"aggregated.{metric}.csv")
                                    df_agg.to_csv(agg_output_path, index=False, header=False)
    print(f"saved in all at agg_dir")

def generate_average_metrics(base_path, duration, wa_values, ws_values, injection_rates, repetitions):
    metrics = [
        "latency.average", "injectionrate.rate", "outrate.rate",
        "throughput.rate", "CPU-agg.average"
    ]
    policy_mode_list = [("_", "sw"), ("restart", "pane"), ("strict", "pane")]

    for policy, mode in policy_mode_list:
        for wa_list, ws_list in zip(wa_values, ws_values):
            wa_label = ",".join(map(str, wa_list))
            ws_label = ",".join(map(str, ws_list))
            for rate in injection_rates:
                for metric in metrics:
                    agg_path = os.path.join(
                        base_path, f"{policy}/{mode}/{duration}/{wa_label}/{ws_label}/{rate}/aggregated",
                        f"aggregated.{metric}.csv"
                    )
                    if not os.path.exists(agg_path):
                        print(f"[MISSING] {agg_path}")
                        continue
                    df = pd.read_csv(agg_path, header=None)
                    df.replace(-1, np.nan, inplace=True)
                    numer = df.sum(axis=1, skipna=True)
                    avg_series = numer / len(repetitions)
                    avg_series = avg_series.fillna(0)
                    # avg_series = df.mean(axis=1)
                    if metric == "memory.size":
                        avg_series /= (1024 * 1024)
                    elif metric in ["latency.average", "injectionrate.rate", "outrate.rate", "throughput.rate"]:
                        avg_series /= 1000
                    avg_dir = os.path.join(
                        base_path, f"{policy}/{mode}/{duration}/{wa_label}/{ws_label}/{rate}/average"
                    )
                    os.makedirs(avg_dir, exist_ok=True)
                    avg_path = os.path.join(avg_dir, f"average.{metric}.csv")
                    avg_series.to_csv(avg_path, index=True, header=False)
    print(f"save to {avg_dir}")


def plot_metrics_by_rate_plotly(base_path, subfolders, colors, duration, wa_values, ws_values, injection_rates, interval, html_path):
    metrics = ["latency.average", "injectionrate.rate", "outrate.rate", "throughput.rate", "CPU-agg.average"]
    y_labels = {
        "latency.average": "latency (s)",
        "injectionrate.rate": "injection rate (10³ t/s)",
        "outrate.rate": "outrate (10³ t/s)",
        "throughput.rate": "throughput (10³ t/s)",
        "CPU-agg.average": "average cpu-agg"
    }

    policie_mode_list = [("restart", "pane"), ("strict", "pane")]

    # Step 1: Organize combinations and subfolder mapping
    combinations = []
    subfolder_map = {}
    for subfolder in subfolders:
        parts = os.path.normpath(subfolder).split(os.sep)
        if len(parts) < 5:
            continue
        policy, mode, dur, wa_label, ws_label = parts[-5:]
        key = (wa_label, ws_label, policy)
        subfolder_map[key] = subfolder
        if (wa_label, ws_label) not in combinations:
            combinations.append((wa_label, ws_label))

    num_metrics = len(metrics)
    num_columns = len(combinations) * 2
    subplot_titles = [
        f"{policy}/{mode}<br>wa=({wa_label}), ws=({ws_label})"
        for (wa_label, ws_label) in combinations
        for (policy, mode) in policie_mode_list
    ]

    fig = make_subplots(
        rows=num_metrics,
        cols=num_columns,
        shared_xaxes=True,
        shared_yaxes='rows',
        vertical_spacing=0,
        horizontal_spacing=0,
        subplot_titles=subplot_titles
    )

    global_max = [[0] * num_columns for _ in range(num_metrics)]
    EPS = 1e-9

    for combo_idx, (wa_label, ws_label) in enumerate(combinations):
        wa_list = wa_label.split(',')
        ws_list = ws_label.split(',')
        wa_list = [int(x) for x in wa_list]
        ws_list = [int(x) for x in ws_list]
        # get max length
        max_len = max(len(wa_list), len(ws_list))
        # align
        wa_list += [wa_list[-1]] * (max_len - len(wa_list))
        ws_list += [ws_list[-1]] * (max_len - len(ws_list))
        # get (switch_ts, wa/ws) list
        switchWAWS_with_labels = [
            (idx * interval, f"{wa_list[idx]}/{ws_list[idx]}")
            for idx in range(max_len)
        ]
        print(f"switchWAWS_with_laebls: {switchWAWS_with_labels}")

        for policy_idx, (policy, mode) in enumerate(policie_mode_list):
            col_idx = combo_idx * 2 + policy_idx
            subfolder = subfolder_map.get((wa_label, ws_label, policy))
            if subfolder is None:
                continue
            full_path = os.path.join(base_path, subfolder)

            for row_idx, metric in enumerate(metrics):
                all_values = []

                for rate_idx, rate in enumerate(injection_rates):
                    metric_path = os.path.join(full_path, f"{rate}/average/average.{metric}.csv")
                    if os.path.exists(metric_path):
                        df = pd.read_csv(metric_path, names=["ts", "value"])
                        df["ts"] = range(1, len(df) + 1)
                        if metric == "memory.size":
                            df["value"] /= 1024 * 1024
                        if metric in ["latency.average", "outrate.rate", "throughput.rate", "injectionrate.rate"]:
                            df["value"] /= 1000
                        if metric == "CPU-agg.average":
                            df["value"] = df["value"]
                            
                        valid_data = df[df["value"] != -1].copy()
                        valid_data["value"] = valid_data["value"].clip(lower=EPS)
                        if valid_data.empty:
                            continue
                        # valid_data.loc[-1] = [0, 0]
                        # valid_data.sort_index(inplace=True)
                        all_values.extend(valid_data["value"].tolist())
                        show_rate = f"{rate // 1000}·10³ t/s" if isinstance(rate, int) else str(rate)

                        fig.add_trace(
                            go.Scatter(
                                x=valid_data["ts"],
                                y=valid_data["value"],
                                name=show_rate if row_idx == 0 and col_idx == 0 else None,
                                line=dict(color=colors[rate_idx % len(colors)]),
                                showlegend=(row_idx == 0 and col_idx == 0),
                                connectgaps=True,
                            ),
                            row=row_idx + 1,
                            col=col_idx + 1
                        )
                    else:
                        print(f"missing: {metric_path}")

                # set y-limits
                if all_values:
                    global_max[row_idx][col_idx] = max(global_max[row_idx][col_idx], max(all_values))

                shared_ylim = max(global_max[row_idx]) * 1.05 if global_max[row_idx] else 1

                # Add wa/ws switch annotations
                for switch_value, label in switchWAWS_with_labels:
                    fig.add_vline(
                        x=switch_value,
                        line=dict(color='gray', dash='dash'),
                        row=row_idx + 1,
                        col=col_idx + 1
                    )
                    fig.add_annotation(
                        x=switch_value,
                        y=shared_ylim * 0.95,
                        text=label,
                        showarrow=False,
                        font=dict(size=10),
                        xanchor="center",
                        yanchor="top",
                        row=row_idx + 1,
                        col=col_idx + 1
                    )

                # set y-axis labels only for 1st column group
                fig.update_yaxes(
                    title_text=y_labels[metric], 
                    # type="log",
                    row=row_idx + 1, 
                    col=1)
                # for col in range(2, num_columns + 1):
                #     fig.update_yaxes(
                #         showticklabels=False, 
                #         type="log",
                #         row=row_idx + 1, 
                #         col=col)
                # for col in range(1, num_columns + 1):
                #     fig.update_yaxes(
                #         range=[0, shared_ylim], 
                #         type="log",
                #         row=row_idx + 1, 
                #         col=col)

    # final layout
    sorted_form = os.path.basename(os.path.normpath(base_path))
    fig.update_layout(
        height=300 * num_metrics,
        width=800 * num_columns,
        title=dict(
            text=html_path,
            x=0.5,
            xanchor="center",
            y=0.99,
            yanchor="middle"
        ),
        legend=dict(
            orientation="h",
            x=0.5,
            xanchor="center",
            y=1.05,
            yanchor="top"
        )
    )

    output_html_path = os.path.join(base_path, html_path)
    fig.write_html(output_html_path)
    print(f"saved html to {output_html_path}")
    # fig.show()


# for exp1
def generate_aggregatedFilesForExp1(base_path, duration, wa_values, ws_values, injection_rates, repetitions):
    metrics = ["latency.average", "injectionrate.rate", "outrate.rate", "throughput.rate", "CPU-agg.average"]

    for policy, mode, agg in [("_", "sw", "counter"), ("_", "sw", "heavy")]:
        for wa_list, ws_list in zip(wa_values, ws_values):
            for wa in wa_list:
                for ws in ws_list:
                    for rate in injection_rates:
                        metric_dir = os.path.join(base_path, f"{policy}/{mode}/{duration}/{wa}/{ws}/{agg}/{rate}")
                        aggregated_dir = os.path.join(metric_dir, "aggregated")
                        os.makedirs(aggregated_dir, exist_ok=True)

                        for metric in metrics:
                            value_list = []
                            all_exist = True
                            for repetition in repetitions:
                                metric_path = os.path.join(metric_dir, f"{repetition}/{metric}.csv")
                                if not os.path.exists(metric_path):
                                    print(f"missing: {metric_path}")
                                    all_exist = False
                                    break
                                df = pd.read_csv(metric_path, names=["ts", "value"])
                                value_list.append(df["value"].reset_index(drop=True))
                            if not all_exist:
                                continue

                            df_agg = pd.concat(value_list, axis=1)
                            agg_output_path = os.path.join(aggregated_dir, f"aggregated.{metric}.csv")
                            df_agg.to_csv(agg_output_path, index=False, header=False)
    print(f"saved in all at agg_dir")

def generate_average_metricsForExp1(base_path, duration, wa_values, ws_values, injection_rates, repetitions):
    metrics = [
        "latency.average", "injectionrate.rate", "outrate.rate",
        "throughput.rate", "CPU-agg.average"
    ]
    policy_mode_agg_list = [("_", "sw", "counter"), ("_", "sw", "heavy")]

    for policy, mode, agg in policy_mode_agg_list:
        for wa_list, ws_list in zip(wa_values, ws_values):
            # wa_label = ",".join(map(str, wa_list))
            # ws_label = ",".join(map(str, ws_list))
            for wa in wa_list:
                for ws in ws_list:
                    for rate in injection_rates:
                        for metric in metrics:
                            agg_path = os.path.join(base_path, f"{policy}/{mode}/{duration}/{wa}/{ws}/{agg}/{rate}/aggregated", f"aggregated.{metric}.csv")
                            if not os.path.exists(agg_path):
                                print(f"[MISSING] {agg_path}")
                                continue
                            df = pd.read_csv(agg_path, header=None)
                            df.replace(-1, np.nan, inplace=True)
                            numer = df.sum(axis=1, skipna=True)
                            avg_series = numer / len(repetitions)
                            avg_series = avg_series.fillna(0)
                            # avg_series = df.mean(axis=1, skipna=False)
                            if metric == "memory.size":
                                avg_series /= (1024 * 1024)
                            elif metric in ["latency.average", "injectionrate.rate", "outrate.rate", "throughput.rate"]:
                                avg_series /= 1000
                            avg_dir = os.path.join(base_path, f"{policy}/{mode}/{duration}/{wa}/{ws}/{agg}/{rate}/average")
                            os.makedirs(avg_dir, exist_ok=True)
                            avg_path = os.path.join(avg_dir, f"average.{metric}.csv")
                            avg_series.to_csv(avg_path, index=True, header=False)
    print(f"save to {avg_dir}")

def plot_aggregatedMetrics_by_rate_plotly_mw_Exp1(base_path, colors, duration, wa_values, ws_values, injection_rates, html_path):
    metrics = [
        "latency.average", "injectionrate.rate", "outrate.rate",
        "throughput.rate", "CPU-agg.average"
    ]
    y_labels = {
        "latency.average": "latency (s)",
        "injectionrate.rate": "injection rate (10³ t/s)",
        "outrate.rate": "outrate (10³ t/s)",
        "throughput.rate": "throughput (10³ t/s)",
        "CPU-agg.average": "average cpu-agg",
    }

    global_max_y = {metric: float("-inf") for metric in metrics}
    data_dict = {}

    def load_aggregated_averages(path, metric):
        full_path = os.path.join(path, f"aggregated.{metric}.csv")
        if not os.path.exists(full_path):
            return None
        df = pd.read_csv(full_path, header=None)
        df.replace(-1, np.nan, inplace=True)
        avg_series = df.mean(axis=1)
        if metric == "memory.size":
            avg_series /= (1024 * 1024)
        elif metric in ["latency.average", "injectionrate.rate",
                        "outrate.rate", "throughput.rate"]:
            avg_series /= 1000
        return avg_series

    for sort, policy, mode, agg in [("sorted", "_", "sw", "counter"), ("sorted", "_", "sw", "heavy"), ("unsorted", "_", "mw", "counter"), ("unsorted", "_", "mw", "heavy")]:
        for wa_list, ws_list in zip(wa_values, ws_values):
            for wa in wa_list:
                for ws in ws_list:
                    for rate in injection_rates:
                        for metric in metrics:
                            folder = os.path.join(base_path, f"{sort}/{policy}/{mode}/{duration}/{wa}/{ws}/{agg}/{rate}/aggregated")
                            avg_series = load_aggregated_averages(folder, metric)
                            if avg_series is not None:
                                key = (wa, ws, rate, sort, policy, mode, agg, metric)
                                data_dict[key] = avg_series
                                global_max_y[metric] = max(global_max_y[metric], avg_series.max())
                                avg_dir = os.path.join(base_path, f"{sort}/{policy}/{mode}/{duration}/{wa}/{ws}/{agg}/{rate}/average")
                                os.makedirs(avg_dir, exist_ok=True)
                                avg_file_path = os.path.join(avg_dir, f"average.{metric}.csv")
                                avg_series.to_csv(avg_file_path, index=False, header=False)


    num_metrics = len(metrics)
    combinations = [
        (wa, ws)
        for wa_list, ws_list in zip(wa_values, ws_values)
        for wa in wa_list
        for ws in ws_list
    ]
    num_cols = len(combinations)
    fig = make_subplots(
        rows=num_metrics,
        cols=num_cols * 4,
        shared_xaxes=True,
        shared_yaxes='rows',
        vertical_spacing=0,
        horizontal_spacing=0,
        subplot_titles=[
            title
            for (wa,ws) in combinations
            for title in [f"({wa}, {ws}) sorted sw counter", f"({wa}, {ws}) sorted sw heavy", f"({wa}, {ws}) unsorted mw counter", f"({wa}, {ws}) unsorted mw heavy"]
        ]
    )

    show_legends = set()
    for rate_idx, rate in enumerate(injection_rates):
        for pair_idx, (wa, ws) in enumerate(combinations):
            for row_idx, metric in enumerate(metrics):
                for i, (sort, policy, mode, agg, dash) in enumerate([("sorted", "_", "sw", "counter", "solid"), ("sorted", "_", "sw", "heavy", "solid"), ("unsorted", "_", "mw", "counter", "solid"), ("unsorted", "_", "mw", "heavy", "solid")]):
                    key = (wa, ws, rate ,sort, policy, mode, agg, metric)
                    if key in data_dict:
                        series = data_dict[key]
                        # print(f"{metric}: {series.head(10)}")
                        # showlegend = (rate, mode) not in show_legends
                        showlegend = (rate) not in show_legends
                        if showlegend:
                            # show_legends.add((rate, mode))
                            show_legends.add((rate))
                        try:
                            show_rate = f"{rate // 1000}·10³ t/s"
                        except:
                            show_rate = str(rate)
                        fig.add_trace(
                            go.Scatter(
                                x=list(range(len(series))),
                                y=series,
                                mode='lines',
                                name=f"{show_rate}" if showlegend else None,
                                line=dict(color=colors[rate_idx % len(colors)], dash=dash),
                                legendgroup=f"{rate}",
                                showlegend=showlegend,
                                connectgaps=True # ignore missing values, connect the points before and after the missing values with lines
                            ),
                            row = row_idx + 1,
                            col = pair_idx * 4 + 1 + i
                        )

    for row_idx, metric in enumerate(metrics):
        max_y = global_max_y[metric] * 1.05 if global_max_y[metric] > 0 else 1
        # log_metrics = ["latency.average", "throughput.rate", "injectionrate.rate"]
        for col in range(num_cols * 4):
            # fig.update_yaxes(range=[0, max_y], row=row_idx + 1, col=col + 1)
            fig.update_yaxes(
                type="log",
                row=row_idx + 1,
                col=col + 1
            )

        y_pos = 1 - ((row_idx + 0.5) / num_metrics)
        fig.add_annotation(
            text=y_labels[metric],
            xref="paper",
            yref="paper",
            x=-0.005,
            y=y_pos,
            showarrow=False,
            textangle=-90,
            font=dict(size=12),
            xanchor="right",
            yanchor="middle"
        )

    fig.update_layout(
        height=300 * num_metrics,
        width=400 * num_cols * 4,
        hovermode="x unified",
        margin=dict(l=80, r=10, t=80, b=10),
        title=dict(
                text=html_path,
                xanchor="center",
                x=0.5,
                yanchor="bottom",
                y=0.98,
                ),
        legend=dict(
            orientation="h",
            yanchor="bottom",
            y=1.01,
            xanchor="center",
            x=0.5,
            font=dict(size=12),
            traceorder="grouped"
        )
    )

    output_html_path = os.path.join(base_path, html_path)
    fig.write_html(output_html_path)
    print(f"saved html to: {output_html_path}")
    # fig.show()