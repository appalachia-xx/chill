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
                              pdf_path,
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
        vertical_spacing=0.008,
        horizontal_spacing=0.09,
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
                    title_font=dict(size=10),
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
                            lower = ymin / 1.08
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
    # fig.show()
