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

def sci_html(x, decimals=2):
    if x == 0:
        return "0"
    exp = int(math.floor(math.log10(abs(x))))
    mant = x / (10 ** exp)
    return f"{mant:.{decimals}f}×10<sup>{exp}</sup>"

def plot_example_metrics_by_rate_violin(
        base_path, colors, duration, wa_values, ws_values, 
        injection_rates, policy_mode_list, sorts,aggs, 
        col_index_range, highlight_wa, highlight_ws,
        head_drop, tail_drop,
        html_path, pdf_path):
    usecase = os.path.basename(os.path.normpath(base_path))
    violin_metrics = ["throughput.rate", "latency.average", "paneActive.count", "CPU-agg.average"]

    y_labels = {
        "throughput.rate": "Throughput (t/s)",
        "latency.average": "Latency (s)",
        "paneActive.count": "Panes",
        "CPU-agg.average": "CPU (%)",
    }

    pane_policies = [p for (p, m) in policy_mode_list if m == "pane"]
    if not pane_policies:
        print("no pane policies in policy_mode_list, nothing to plot")
        return

    if not aggs:
        raise ValueError("aggs cannot be empty")
    agg = aggs[0]

    columns = []
    for group_idx, (wa_list, ws_list) in enumerate(zip(wa_values, ws_values)):
        columns.append(
            {
                "group_idx": group_idx,
                "wa_list": wa_list,
                "ws_list": ws_list,
                "agg": agg,
            }
        )

    cols = len(columns)
    rows = len(violin_metrics)
    # start_idx = 1 if not col_index_range else int(col_index_range[0])

    specs = [[{} for _ in range(cols)] for _ in range(rows)]

    fig = make_subplots(
        rows=rows,
        cols=cols,
        shared_xaxes=False,
        shared_yaxes=False,
        horizontal_spacing=0.05 / max(cols, 1),
        vertical_spacing=0.04 / max(rows, 1),
        subplot_titles=[] * (rows * cols),
        specs=specs,
    )

    mode_color = {
        "restart_sorted":   colors[0] if len(colors) > 2 else None,
        "strict_sorted":    colors[1] if len(colors) > 3 else None,
        "restart_unsorted": colors[2] if len(colors) > 4 else None,
        "strict_unsorted":  colors[3] if len(colors) > 5 else None,
    }

    label_map = {
        "restart_sorted":   r'$A^{\ast} \text{(AMO-TB)}$',
        "strict_sorted":    r"$A^\ast \text{(EO-TB)}$",
        "restart_unsorted": r'$A^{\ast} \text{(AMO-WB)}$',
        "strict_unsorted":  r"$A^\ast \text{(EO-WB)}$",
    }

    pos_map = {
        "restart_sorted": 0,
        "strict_sorted": 1,
        "restart_unsorted": 2,
        "strict_unsorted": 3,
    }

    # each legend only show once
    legend_shown = {
        "restart_sorted": False,
        "strict_sorted": False,
        "restart_unsorted": False,
        "strict_unsorted": False,
    }

    # global y range of each metric
    row_extents = {metric: [None, None] for metric in violin_metrics}

    def read_metrics_values(csv_path, metric_name, head_drop, tail_drop):
        df = pd.read_csv(csv_path, header=None)
        if df.shape[1] < 2:
            print(f"expected at least 2 columns in {csv_path}, got shape={df.shape}")
            return []
        
        n = len(df)
        start = max(0, int(head_drop))
        end = n - max(0, int(tail_drop))
        if start >= end:
            print(f"skip {csv_path}: start={start}, end={end}")
            return []
        df = df.iloc[start: end].copy()
        values = pd.to_numeric(df.iloc[:, 1], errors="coerce").dropna()
        values = values[values != -1]
        if metric_name == "latency.average":
            values = values / 1000.0
        values = values[values > 0]
        return values.tolist()

    def collect_violin_values(metric, col_info):
        wa_dir = ",".join(map(str, col_info["wa_list"]))
        ws_dir = ",".join(map(str, col_info["ws_list"]))
        agg = col_info["agg"]

        samples_by_mode = {
            "restart_sorted": [],
            "strict_sorted": [],
            "restart_unsorted": [],
            "strict_unsorted": [],
        }

        for policy in pane_policies:        
            for sort_type in sorts:        
                key = f"{policy}_{sort_type}"  #
                if key not in samples_by_mode:
                    continue

                for rate in injection_rates:
                    metric_root = os.path.join(
                        base_path,
                        f"{sort_type}/{policy}/pane/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}",
                    )
                    if not os.path.exists(metric_root):
                        print(f"missing path for pane: {metric_root}")
                        continue
                    # repetition folders: 1, 2, 3, ...
                    for rep in os.listdir(metric_root):
                        rep_dir = os.path.join(metric_root, rep)
                        if not os.path.isdir(rep_dir):
                            continue
                        if not rep.isdigit():
                            continue
                        metric_path = os.path.join(rep_dir, f"{metric}.csv")
                        if not os.path.exists(metric_path):
                            print(f"missing metric file: {metric_path}")
                            continue
                        vals = read_metrics_values(metric_path, metric, head_drop, tail_drop)
                        samples_by_mode[key].extend(vals)
        return samples_by_mode

    # plot violin
    for c, col_info in enumerate(columns, start=1):
        for r, metric in enumerate(violin_metrics, start=1):
            samples = collect_violin_values(metric, col_info)
            subplot_values = []
            for key in ["restart_sorted", "strict_sorted", "restart_unsorted", "strict_unsorted"]:
                vals = samples.get(key, [])
                if not vals:
                    continue
                subplot_values.extend(vals)
                showlegend = not legend_shown[key]
                xpos = pos_map[key]
                fig.add_trace(
                    go.Violin(
                        x=[xpos] * len(vals),
                        y=vals,
                        name=label_map[key],
                        legendgroup=key,
                        line_color=mode_color.get(key, None),
                        fillcolor=mode_color.get(key, None),
                        showlegend=showlegend,
                        box_visible=False,
                        meanline_visible=False,
                        points=False,
                        spanmode="hard",
                        width=0.8,
                    ),
                    row=r,
                    col=c,
                )
                # fig.add_trace(
                #     go.Box(
                #         y=vals,
                #         name=label_map[key],
                #         legendgroup=key,
                #         showlegend=False,
                #         boxpoints=False, # no outliers/original points
                #         boxmean=True,
                #         width=0.18,
                #         line=dict(color="black", width=1),
                #         fillcolor="rgba(255,255,255,0.6)",
                #         marker_color=mode_color.get(key, None),
                #     ),
                #     row=r,
                #     col=c,
                # )
                # vmin = min(vals)
                # vmax = max(vals)
                # if metric in {"throughput.rate", "paneActive.count"}:
                #     text_vals = [sci_html(vmin, 2), sci_html(vmax, 2)]
                # else:
                #     text_vals = [f"{vmin}", f"{vmax}"]
                # fig.add_trace(
                #     go.Scatter(
                #         x=[label_map[key], label_map[key]],
                #         y=[vmin, vmax],
                #         mode="markers+text",
                #         text=text_vals,
                #         textfont=dict(size=5, color="gray"),
                #         textposition=["bottom center", "top center"],
                #         marker=dict(size=3, color="black"),
                #         showlegend=False,
                #         hoverinfo="skip",
                #         cliponaxis=False,
                #     ),
                #     row=r,
                #     col=c,
                # )
                q1, q2, q3 = np.percentile(vals, [25, 50, 75])
                half_len = 0.22
                for q in [q1, q2, q3]:
                    fig.add_trace(
                        go.Scatter(
                            # x=[label_map[key], label_map[key]],
                            x=[xpos - half_len, xpos + half_len],
                            y=[q, q],
                            mode="lines",
                            line=dict(color="black", width=0.8, dash="dot"),
                            showlegend=False,
                            hoverinfo="skip",
                        ),
                        row=r, col=c,
                    )
                legend_shown[key] = legend_shown[key] or showlegend

                ymin, ymax = min(vals), max(vals)
                low, high = row_extents[metric]
                row_extents[metric] = [
                    ymin if low is None else min(low, ymin),
                    ymax if high is None else max(high, ymax),
                ]

    # unit the y scale
    for r, metric in enumerate(violin_metrics, start=1):
        low, high = row_extents[metric]
        if low is None or high is None:
            continue
        print("metric", metric, "low", low, "high", high)

        if usecase == "linearroad":
            if low <= 0 or high <= 0:
                continue
            if metric == "throughput.rate":
                lower = low / 1.03
                upper = high * 1.05
            elif metric == "latency.average":
                lower = low / 1.1
                upper = high * 1.05
            elif metric == "paneActive.count":
                lower = low / 1.4
                upper = high * 1.4
            elif metric == "CPU-agg.average":
                lower = low / 1.01
                upper = high * 1.01
        elif usecase == "synthetic":
            if low <= 0 or high <= 0:
                continue
            if metric == "throughput.rate":
                lower = low / 1.2
                upper = high * 1.2
            elif metric == "latency.average":
                lower = (low - 0.02) / 0.78
                upper = high * 1.07
            elif metric == "paneActive.count":
                lower = low / 1.2
                upper = high * 1.2
            elif metric == "CPU-agg.average":
                lower = low / 1.01
                upper = high * 1.01

        for c in range(1, cols + 1):
            fig.update_yaxes(
                # type="linear",  
                # range=yrange,
                type="log",  
                range=[np.log10(lower), np.log10(upper)],
                showticklabels=(c == 1),
                automargin=False, 
                zeroline=False,
                showgrid=False,
                ticks="inside",
                ticklen=2,
                row=r, col=c,
            )
        fig.update_yaxes(
            title_text=y_labels.get(metric, metric),
            # title_standoff=10,
            automargin=True,
            title_font=dict(size=9),
            tickfont=dict(size=9),
            exponentformat="power",
            showexponent="all",
            row=r, col=1,
        )

    # subtitile on the top of each column
    for c, col_info in enumerate(columns, start=1):
        wa_list = col_info["wa_list"]
        ws_list = col_info["ws_list"]

        def bold_format_set(values, bold_value):
            formatted = []
            for v in sorted(values):
                if v == bold_value:
                    formatted.append(f"<b>{v}</b>")
                else:
                    formatted.append(str(v))
            return "{" + ",".join(formatted) + "}"

        wa_set_str = bold_format_set(wa_list, highlight_wa if highlight_wa in wa_list else None)
        ws_set_str = bold_format_set(ws_list, highlight_ws if highlight_ws in ws_list else None)

        if c == 1:
            title_text = f"<i>W</i><i>A</i>={wa_set_str}<br><i>W</i><i>S</i>={ws_set_str}"
        else:
            title_text = f"{wa_set_str}<br>{ws_set_str}"
        fig.add_annotation(
            text=title_text,
            font=dict(size=9),
            xref=f"x{(c if c > 1 else '')} domain",
            yref=f"y{(1 if 1 > 1 else '')} domain",
            x=0.5,
            y=1.28,
            showarrow=False,
            align="center",
            row=1,col=c,
        )

    for r in range(1, len(violin_metrics) + 1):
        for c in range(1, cols + 1):
            fig.update_xaxes(
                showticklabels=False,
                title_text=None,
                row=r,col=c,
                domain=[(c - 1) * (1 / cols), c * (1 / cols)],
            )

    borders = []
    for i in range(1, rows * cols + 1):
        xax = getattr(fig.layout, f"xaxis{'' if i == 1 else i}", None)
        yax = getattr(fig.layout, f"yaxis{'' if i == 1 else i}", None)
        if not xax or not yax or xax.domain is None or yax.domain is None:
            continue
        x0, x1 = xax.domain[0], xax.domain[1]
        y0, y1 = yax.domain[0], yax.domain[1]
        borders.append(
            dict(
                type="rect",
                xref="paper",
                yref="paper",
                x0=x0,x1=x1,
                y0=y0,y1=y1,
                line=dict(color="gray", width=1),
                fillcolor="rgba(0,0,0,0)",
                layer="above",
            )
        )

    H = 120 * rows
    W = 120 * cols
    fig.update_layout(
        height=H, width=W,
        template=None,
        plot_bgcolor="white",
        boxmode="group", boxgap=0.0, boxgroupgap=0.0,
        legend=dict(
            orientation="h",
            yanchor="bottom", y=1.05,
            xanchor="center", x=0.5,
            font=dict(size=9),
        ),
        shapes=borders,
        margin=dict(t=60, b=30, r=10),
    )

    fig.write_html(os.path.join(base_path, html_path))
    fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
    # fig.show()