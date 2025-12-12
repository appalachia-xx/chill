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

import os
import math
from itertools import product

import pandas as pd
import plotly.graph_objects as go
from plotly.subplots import make_subplots


def plot_example_metrics_by_rate_boxplot(base_path, colors, duration, wa_values, ws_values, injection_rates, policy_mode_list, sorts,aggs, col_index_range, html_path, pdf_path):
    box_metrics = ["throughput.rate", "paneActive.count"]

    y_labels = {
        "throughput.rate": "Throughput (t/s)",
        # "latency.average": "Latency (s)",
        # "CPU-agg.average": "CPU",
        "paneActive.count": "Panes",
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
    rows = len(box_metrics)
    start_idx = 1 if not col_index_range else int(col_index_range[0])

    specs = [[{} for _ in range(cols)] for _ in range(rows)]

    fig = make_subplots(
        rows=rows,
        cols=cols,
        shared_xaxes=False,
        shared_yaxes=False,
        horizontal_spacing=0.05 / max(cols, 1),
        vertical_spacing=0.05 / max(rows, 1),
        subplot_titles=[] * (rows * cols),
        specs=specs,
    )

    mode_color = {
        "restart_sorted":   colors[1] if len(colors) > 2 else None,
        "strict_sorted":    colors[2] if len(colors) > 3 else None,
        "restart_unsorted": colors[4] if len(colors) > 4 else None,
        "strict_unsorted":  colors[5] if len(colors) > 5 else None,
    }

    label_map = {
        "restart_sorted":   r'$A^{\ast} \text{(AMO-TB)}$',
        "strict_sorted":    r"$A^\ast \text{(EO-TB)}$",
        "restart_unsorted": r'$A^{\ast} \text{(AMO-WB)}$',
        "strict_unsorted":  r"$A^\ast \text{(EO-WB)}$",
    }

    # each legend only show once
    legend_shown = {
        "restart_sorted": False,
        "strict_sorted": False,
        "restart_unsorted": False,
        "strict_unsorted": False,
    }

    # global y range of each metric
    row_extents = {metric: [None, None] for metric in box_metrics}

    def collect_boxplot_values(metric, col_info):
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
                    box_metric_path = os.path.join(
                        base_path,
                        f"{sort_type}/{policy}/pane/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}/aggregated_average/aggregate.average.{metric}.csv",
                    )

                    if not os.path.exists(box_metric_path):
                        print(f"missing file at box_metric_path for pane: {box_metric_path}")
                        continue

                    df = pd.read_csv(box_metric_path)
                    if "average" not in df.columns:
                        print(f"missing 'average' column in {box_metric_path}")
                        continue

                    values = df["average"].tolist()
                    samples_by_mode[key].extend(values)

        return samples_by_mode

    # plot boxplot
    for c, col_info in enumerate(columns, start=1):
        for r, metric in enumerate(box_metrics, start=1):
            samples = collect_boxplot_values(metric, col_info)

            for key in ["restart_sorted", "strict_sorted", "restart_unsorted", "strict_unsorted"]:
                vals = samples.get(key, [])
                if not vals:
                    continue

                showlegend = not legend_shown[key]
                fig.add_trace(
                    go.Box(
                        y=vals,
                        name=label_map[key],
                        boxmean=True,
                        legendgroup=key,
                        marker_color=mode_color.get(key, None),
                        showlegend=showlegend,
                        width=0.8,
                        boxpoints=False,
                    ),
                    row=r,
                    col=c,
                )
                legend_shown[key] = legend_shown[key] or showlegend

                ymin, ymax = min(vals), max(vals)
                low, high = row_extents[metric]
                row_extents[metric] = [
                    ymin if low is None else min(low, ymin),
                    ymax if high is None else max(high, ymax),
                ]

    # unit the y scale
    for r, metric in enumerate(box_metrics, start=1):
        low, high = row_extents[metric]
        if low is None or high is None:
            continue

        print("metric", metric, "low", low, "high", high)

        if low == high:
            if low == 0: yrange = [-1, 1]
            else: yrange = [low * 0.9, high * 1.005]
        else:
            if metric == "CPU-agg.average":
                pad = 0.8 * (high - low)
            else:
                pad = 0.2 * (high - low)
            yrange = [0, high + pad]

        for c in range(1, cols + 1):
            fig.update_yaxes(
                type="linear",  
                range=yrange,
                showticklabels=(c == 1),
                automargin=False, 
                row=r, col=c,
            )

        # yrange = [math.log10(low / 1.005), math.log10(high * 1.005)]
        # for c in range(1, cols + 1):
        #     fig.update_yaxes(
        #         type="log",
        #         range=yrange,
        #         exponentformat="power",
        #         showexponent="all",
        #         showticklabels=(c == 1),
        #         row=r,
        #         col=c,
        #     )

        fig.update_yaxes(
            title_text=y_labels.get(metric, metric),
            title_standoff=10,
            automargin=True,
            title_font=dict(size=15),
            tickfont=dict(size=15),
            row=r,col=1,
        )

    # subtitile on the top of each column
    for c, col_info in enumerate(columns, start=1):
        wa_list = col_info["wa_list"]
        ws_list = col_info["ws_list"]

        wa_str = ",".join(str(x) for x in sorted(wa_list))
        ws_str = ",".join(str(x) for x in sorted(ws_list))

        wa_set_str = f"{{{wa_str}}}"
        ws_set_str = f"{{{ws_str}}}"

        if c == 1:
            title_text = f"WA={wa_set_str}<br>WS={ws_set_str}"
        else:
            title_text = f"{wa_set_str}<br>{ws_set_str}"

        fig.add_annotation(
            text=title_text,
            font=dict(size=15),
            xref=f"x{(c if c > 1 else '')} domain",
            yref=f"y{(1 if 1 > 1 else '')} domain",
            x=0.5,
            y=1.32,
            showarrow=False,
            align="center",
            row=1,col=c,
        )

    for r in range(1, len(box_metrics) + 1):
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

    H = 180 * rows
    W = 150 * cols
    fig.update_layout(
        height=H, width=W,
        template=None,
        plot_bgcolor="white",
        boxmode="group", boxgap=0.0, boxgroupgap=0.0,
        legend=dict(
            orientation="h",
            yanchor="bottom", y=1.08,
            xanchor="center", x=0.5,
            font=dict(size=20),
        ),
        shapes=borders,
        margin=dict(t=50, b=30, r=10),
    )

    fig.write_html(os.path.join(base_path, html_path))
    fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
    fig.show()