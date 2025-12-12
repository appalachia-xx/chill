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



# def plot_example_metrics_by_rate_boxplot(base_path, colors, duration, wa_values, ws_values, injection_rates, policy_mode_list, sorts, aggs, col_index_range, html_path, pdf_path):
#     box_metrics = ["throughput.rate", "latency.average", "CPU-agg.average", "paneActive.count"]

#     y_labels = {
#         "throughput.rate": "Throughput (t/s)",
#         "latency.average": "Latency (s)",
#         "CPU-agg.average": "CPU",
#         "paneActive.count": "Panes",
#     }

#     # only keep pane policy
#     pane_policies = [p for (p, m) in policy_mode_list if m == "pane"]
#     if not pane_policies:
#         print("no pane policies in policy_mode_list, nothing to plot")
#         return
    
#     # only counter
#     if not aggs:
#         raise ValueError("aggs cannot be empty")
#     agg = aggs[0]

#     columns = []
#     for group_idx, (wa_list, ws_list) in enumerate(zip(wa_values, ws_values)):
#         columns.append({"group_idx": group_idx, "wa_list": wa_list, "ws_list": ws_list, "agg": agg})

#     cols = len(columns)
#     rows = len(box_metrics)
#     start_idx = 1 if not col_index_range else int(col_index_range[0])

#     specs = [[{} for _ in range(cols)] for _ in range(rows)]

#     fig = make_subplots(
#         rows=rows,
#         cols=cols,
#         shared_xaxes=False,
#         shared_yaxes=False,
#         horizontal_spacing=0.05 / max(cols, 1),
#         vertical_spacing=0.05 / max(rows, 1),
#         subplot_titles=[] * (rows * cols),
#         specs=specs,
#     )

#     mode_color = {
#         "restart_sorted":   colors[1] if len(colors) > 2 else None,
#         "strict_sorted":    colors[2] if len(colors) > 3 else None,
#         "restart_unsorted": colors[4] if len(colors) > 4 else None,
#         "strict_unsorted":  colors[5] if len(colors) > 5 else None,
#     }

#     label_map = {
#         "restart_sorted":   r'$A^{\ast} \text{(AMO-TB)}$',
#         "strict_sorted":    r"$A^\ast \text{(EO-TB)}$",
#         "restart_unsorted": r'$A^{\ast} \text{(AMO-WB)}$',
#         "strict_unsorted":  r"$A^\ast \text{(EO-WB)}$",
#     }

#     # each legend only shows once
#     legend_shown = {"restart_sorted": False, "strict_sorted": False, "restart_unsorted": False, "strict_unsorted": False}

#     # store the global yrange of each metric
#     row_extents = {metric: [None, None] for metric in box_metrics}

#     def collect_boxplot_values(metric, col_info):
#         wa_dir = ",".join(map(str, col_info["wa_list"]))
#         ws_dir = ",".join(map(str, col_info["ws_list"]))
#         agg = col_info["agg"]

#         samples_by_mode = {
#             "restart_sorted": [],
#             "strict_sorted": [],
#             "restart_unsorted": [],
#             "strict_unsorted": [],
#         }

#         for policy in pane_policies:    
#             for sort_type in sorts:         
#                 key = f"{policy}_{sort_type}" 
#                 if key not in samples_by_mode:
#                     continue

#                 for rate in injection_rates:
#                     box_metric_path = os.path.join(
#                         base_path,
#                         f"{sort_type}/{policy}/pane/{duration}/{wa_dir}/{ws_dir}/{agg}/{rate}/aggregated_average/aggregate.average.{metric}.csv",
#                     )

#                     if not os.path.exists(box_metric_path):
#                         print(f"missing file at box_metric_path for pane: {box_metric_path}")
#                         continue

#                     df = pd.read_csv(box_metric_path)
#                     if "average" not in df.columns:
#                         print(f"missing 'average' column in {box_metric_path}")
#                         continue

#                     values = df["average"].tolist()
#                     samples_by_mode[key].extend(values)

#         return samples_by_mode

#     # plot boxplot
#     for c, col_info in enumerate(columns, start=1):
#         for r, metric in enumerate(box_metrics, start=1):
#             samples = collect_boxplot_values(metric, col_info)

#             for key in ["restart_sorted", "strict_sorted", "restart_unsorted", "strict_unsorted"]:
#                 vals = samples.get(key, [])
#                 if not vals:
#                     continue

#                 showlegend = not legend_shown[key]
#                 fig.add_trace(
#                     go.Box(
#                         y=vals,
#                         name=label_map[key],
#                         boxmean=True,
#                         legendgroup=key,
#                         marker_color=mode_color.get(key, None),
#                         showlegend=showlegend,
#                         width=0.8,
#                         boxpoints=False,
#                     ),
#                     row=r,col=c,
#                 )
#                 legend_shown[key] = legend_shown[key] or showlegend

#                 ymin, ymax = min(vals), max(vals)
#                 low, high = row_extents[metric]
#                 row_extents[metric] = [
#                     ymin if low is None else min(low, ymin),
#                     ymax if high is None else max(high, ymax),
#                 ]

#     # unit y axis
#     for r, metric in enumerate(box_metrics, start=1):
#         low, high = row_extents[metric]
#         if low is None or high is None:
#             continue

#         print("metric", metric, "low", low, "high", high)

#         if low == high:
#             if low == 0: yrange = [-1, 1]
#             else: yrange = [low * 0.9, high * 1.005]
#         else:
#             pad = 0.05 * (high - low)
#             yrange = [0, high + pad]

#         for c in range(1, cols + 1):
#             fig.update_yaxes(
#                 type="linear",  
#                 range=yrange,
#                 showticklabels=(c == 1),
#                 automargin=False, 
#                 row=r, col=c,
#             )

#         fig.update_yaxes(
#             title_text=y_labels.get(metric, metric),
#             title_standoff=10,
#             automargin=False,
#             title_font=dict(size=20),
#             tickfont=dict(size=15),
#             row=r,col=1,
#         )

#     for c, col_info in enumerate(columns, start=1):
#         wa_list = col_info["wa_list"]
#         ws_list = col_info["ws_list"]

#         wa_str = ",".join(str(x) for x in sorted(wa_list))
#         ws_str = ",".join(str(x) for x in sorted(ws_list))

#         wa_set_str = f"{{{wa_str}}}"
#         ws_set_str = f"{{{ws_str}}}"

#         if c == 1:
#             title_text = f"WASet={wa_set_str}<br>WSSet={ws_set_str}"
#         else:
#             title_text = f"{wa_set_str}<br>{ws_set_str}"

#         fig.add_annotation(
#             text=title_text,
#             font=dict(size=20),
#             xref=f"x{(c if c>1 else '')} domain",
#             yref=f"y domain",
#             x=0.5, 
#             y=1.25,
#             showarrow=False,
#             align="center",
#             row=1, col=c
#         )

#     for r in range(1, len(box_metrics) + 1):
#         for c in range(1, cols + 1):
#             fig.update_xaxes(
#                 showticklabels=False,
#                 title_text=None,
#                 row=r,col=c,
#                 # domain=[(c - 1) * (1 / cols), c * (1 / cols)],
#             )

#     borders = []
#     for i in range(1, rows * cols + 1):
#         xax = getattr(fig.layout, f"xaxis{'' if i == 1 else i}", None)
#         yax = getattr(fig.layout, f"yaxis{'' if i == 1 else i}", None)
#         if not xax or not yax or xax.domain is None or yax.domain is None:
#             continue
#         x0, x1 = xax.domain[0], xax.domain[1]
#         y0, y1 = yax.domain[0], yax.domain[1]
#         borders.append(
#             dict(
#                 type="rect",
#                 xref="paper",yref="paper",
#                 x0=x0,x1=x1,y0=y0,y1=y1,
#                 line=dict(color="gray", width=1),
#                 fillcolor="rgba(0,0,0,0)",
#                 layer="above",
#             )
#         )

#     H = 230 * rows
#     W = 210 * cols
#     fig.update_layout(
#         height=H,
#         width=W,
#         template=None,
#         plot_bgcolor="white",
#         boxmode="group", boxgap=0.0, boxgroupgap=0.0,
#         legend=dict(
#             orientation="h",
#             yanchor="bottom", y=1.05,
#             xanchor="center", x=0.5,
#             font=dict(size=20),
#         ),
#         shapes=borders,
#         margin=dict(t=30, b=30, r=10),
#     )

#     fig.write_html(os.path.join(base_path, html_path))
#     fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
#     fig.show()




def plot_example_metrics_by_rate_barplot(base_path, usecase, colors, duration, wa_ws_sets, agg, rate, repetition, head_drop, tail_drop, html_path, pdf_path):
    metrics = ["throughput.rate", "latency.average", "CPU-agg.average", "PaneActive.count"]

    y_labels = {
        "throughput.rate": "Throughput (t/s)",
        "latency.average": "Latency (s)",
        "CPU-agg.average": "CPU",
        "PaneActive.count": "Panes",
    }

    cases = [
        ("sorted", "restart", "restart_sorted"),
        ("unsorted", "restart", "restart_unsorted"),
        ("sorted", "strict", "strict_sorted"),
        ("unsorted", "strict", "strict_unsorted"),
    ]

    color_map = {
        "restart_sorted": colors[0] if len(colors) > 0 else None,
        "restart_unsorted": colors[1] if len(colors) > 1 else None,
        "strict_sorted": colors[2] if len(colors) > 2 else None,
        "strict_unsorted": colors[3] if len(colors) > 3 else None,
    }
    label_map = {
        "restart_sorted": r'$A^{\ast} \text{(AMO-TB)}$',
        "restart_unsorted": r'$A^{\ast} \text{(AMO-WB)}$',
        "strict_sorted": r"$A^\ast \text{(EO-TB)}$",
        "strict_unsorted": r"$A^\ast \text{(EO-WB)}$",
    }

    n_cols = len(wa_ws_sets)
    n_rows = len(metrics)
    specs = [[{} for _ in range(n_cols)] for _ in range(n_rows)]

    fig = make_subplots(
        rows=n_rows,
        cols=n_cols,
        shared_xaxes=False,
        shared_yaxes=False,
        horizontal_spacing=0,
        vertical_spacing=0,
        specs=specs,
        subplot_titles=[""] * (n_rows * n_cols),
    )

    # each legend only shows once
    legend_shown = {key: False for key in color_map.keys()}

    # unit the y-axis
    row_min = {m: None for m in metrics}
    row_max = {m: None for m in metrics}

    for c, wa_ws in enumerate(wa_ws_sets, start=1):
        wa_dir = wa_ws["wa_dir"]
        ws_dir = wa_ws["ws_dir"]
        col_label = wa_ws["label"]

        for r, metric in enumerate(metrics, start=1):
            x_categories = []
            y_means = []
            bar_colors = []
            bar_names = []
            for sort, policy, key in cases:
                metric_file = os.path.join(base_path, usecase, sort, policy, "pane", str(duration), wa_dir, ws_dir, agg, rate, str(repetition), f"{metric}.csv")

                if not os.path.exists(metric_file):
                    print(f"missing file: {metric_file}")
                    continue

                try:
                    df = pd.read_csv(metric_file)
                except Exception as e:
                    print(f"failed to read {metric_file}: {e}")
                    continue

                if df.shape[1] < 2:
                    print(f"file has <2 columns: {metric_file}")
                    continue

                # x = df.iloc[:, 0]
                y_all = df.iloc[:, 1]
                if metric == "latency.average":
                    y_all = y_all / 1000.0
                y_trim = y_all.iloc[head_drop:-tail_drop]
                y_valid = y_trim[y_trim > 0]

                if y_valid.empty:
                    continue

                mean_val = float(y_valid.mean())

                x_categories.append(label_map[key])
                y_means.append(mean_val)
                bar_colors.append(color_map[key])
                bar_names.append(key)

                # update global row_min/row_max in this row
                if row_min[metric] is None or mean_val < row_min[metric]:
                    row_min[metric] = mean_val
                if row_max[metric] is None or mean_val > row_max[metric]:
                    row_max[metric] = mean_val
                
            if not x_categories:
                print(f"no x_categories")
                continue
            
            for x_cat, y_val, color, key in zip(x_categories, y_means, bar_colors, bar_names):
                showlegend = not legend_shown[key]
                fig.add_trace(
                    go.Bar(
                        x=[x_cat],
                        y=[y_val],
                        width=0.6,
                        name=label_map[key],
                        marker_color=color,
                        showlegend=showlegend,
                    ),
                    row=r, col=c,
                )
                legend_shown[key] = legend_shown[key] or showlegend

        # add the subtitle on the top of each column 
        fig.add_annotation(
            text=col_label,
            xref=f"x{c if c > 1 else ''} domain",
            yref=f"y{1 if 1 > 1 else ''} domain",
            x=0.5,
            y=1.30,
            showarrow=False,
            align="center",
            font=dict(size=12),
            row=1,
            col=c,
        )

    # unit the y-axis of each row
    for r, metric in enumerate(metrics, start=1):
        ymin = 0
        ymax = row_max[metric]
        if ymin is None or ymax is None:
            continue
        if ymin == ymax:
            yrange = [ymin * 0.9, ymax * 1.1] if ymin != 0 else [-1, 1]
        else:
            pad = 0.05 * (ymax - ymin)
            yrange = [ymin, ymax + pad]

        for c in range(1, n_cols + 1):
            fig.update_yaxes(
                range=yrange,
                title_text=y_labels.get(metric, metric) if c == 1 else None,
                title_standoff=10,
                automargin=True,
                title_font=dict(size=12),
                tickfont=dict(size=10),
                showticklabels=(c == 1),
                row=r, col=c,
            )

    # only show the x-axis in the last row
    for r in range(1, n_rows + 1):
        for c in range(1, n_cols + 1):
            fig.update_xaxes(
                showticklabels=False, tickfont=dict(size=12), row=r, col=c,
            )

    # give a frame for each subplot
    borders = []
    for i in range(1, n_rows * n_cols + 1):
        xax = getattr(fig.layout, f"xaxis{'' if i == 1 else i}", None)
        yax = getattr(fig.layout, f"yaxis{'' if i == 1 else i}", None)
        if not xax or not yax or xax.domain is None or yax.domain is None:
            continue
        x0, x1 = xax.domain[0], xax.domain[1]
        y0, y1 = yax.domain[0], yax.domain[1]
        borders.append(
            dict(
                type="rect", xref="paper", yref="paper",
                x0=x0, x1=x1, y0=y0, y1=y1,
                line=dict(color="lightgray", width=1),
                fillcolor="rgba(0,0,0,0)", # transparent fill
                layer="above",
            )
        )

    H = 125 * n_rows
    W = 115 * n_cols
    fig.update_layout(
        height=H,
        width=W,
        plot_bgcolor="white",
        legend=dict(
            orientation="h", yanchor="bottom", y=1.03,xanchor="center",x=0.5, 
            font=dict(size=12),
        ),
        margin=dict(t=40, b=20, r=10, l=30),
        shapes=borders,
    )

    fig.write_html(os.path.join(base_path, html_path))
    fig.write_image(os.path.join(base_path, pdf_path), width=W, height=H, scale=1)
    fig.show()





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

def aggregated_average(base_path, duration, wa_values, ws_values, injection_rates, repetitions, policy_mode_agg_list, usecase, duration_by_mode, head_drop, tail_drop):
    avg_metrics_pane = ["throughput.rate", "latency.average", "CPU-agg.average", "paneActive.count", "injectionrate.rate", "outrate.rate"]
    # avg_scale_metrics = {"throughput.rate", "latency.average", "paneActive.count", "injectionrate.rate",  "outrate.rate"}
    avg_scale_metrics = {"latency.average"} # convert ms to sec
    
    def read_metric_csv(csv_path):
        if not os.path.exists(csv_path):
            print(f"missing metric path: {csv_path}")
            return None
        df = pd.read_csv(csv_path, header=None, names=["ts", "value"])
        df["ts"] = pd.to_numeric(df["ts"], errors="coerce")
        df["value"] = pd.to_numeric(df["value"], errors="coerce")
        return df
    
    def trimmed_mean(df, metric):
        if len(df) <= head_drop + tail_drop:
            return None
        trimmed_value = df.iloc[head_drop: len(df) - tail_drop]
        trimmed_valid = trimmed_value[trimmed_value["value"] > 0]
        if trimmed_valid.empty:
            return None
        return float(trimmed_valid["value"].mean())
    
    def scale_value(metric, value):
        if value is None:
            return None
        if metric == "paneLength.average":
            return value / 1000.0 if usecase == "synthetic" else value
        if metric in avg_scale_metrics:
            return value / 1000.0
        return value
    
    for (policy, mode, agg) in policy_mode_agg_list:
        if mode != "pane":
            print("only support pane now")
            continue
        pane_total_ms = duration
        print(f"pane_total_ms: {pane_total_ms}")
        for wa_list, ws_list in zip(wa_values, ws_values):
            # pairs = product_pairs(wa_list, ws_list)
            # segs = split_segments_seconds(pane_total_ms, len(pairs))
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
                        avg = trimmed_mean(df, metric)
                        if avg is None:
                            print(f"empty after trim: {csv_path}")
                            continue
                        avg = scale_value(metric, avg)
                        rows.append({"repetition": repetition, "average": avg})
                    aggregated_average_out_path = os.path.join(aggregated_average_dir, f"aggregate.average.{metric}.csv")
                    pd.DataFrame(rows, columns=["repetition","average"]).to_csv(aggregated_average_out_path, index=False)
                    # print(f"write to aggregated_average_out_path: {aggregated_average_out_path}")
    print(f"write the aggregate_average")