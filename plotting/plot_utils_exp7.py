import os
import numpy as np
import pandas as pd
import matplotlib.pyplot as plt
import matplotlib.ticker as mticker
import matplotlib.lines as mlines


def plot_metrics_by_rate(base_path, colors, wa_values, ws_values, injection_rates):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (s)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate ($10^3$ t/s)",
        "throughput.rate": "throughput ($10^3$ t/s)",
        "tuples.count": "tuples ($10^3$)"
    }

    # find the global max_y for each metric across all (wa, ws) to set the y limits
    global_max_y = {metric: float("-inf") for metric in metrics}

    for wa in wa_values:
        for ws in ws_values:
            for metric in metrics:
                for rate in injection_rates:
                    for pane_type in ["pane", "nopane"]:
                        file_path = os.path.join(base_path, f"{wa}/{ws}/{rate}/{pane_type}/{metric}.csv")
                        if os.path.exists(file_path):
                            data = pd.read_csv(file_path, names=["ts", "value"])
                            data = data[data["value"] != -1]
                            if metric == "memory.size":
                                data["value"] /= 1024 * 1024 # convert bytes to MB
                            elif metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                                data["value"] /= 1000 # convert to 10^3
                            if not data.empty:
                                max_val = data["value"].max()
                                global_max_y[metric] = max(global_max_y[metric], max_val)

    # plot
    num_metrics = len(metrics)
    num_combinations = len(wa_values) * len(ws_values)
    fig, axes = plt.subplots(num_metrics * 2, num_combinations, figsize=(7 * num_combinations, 5 * num_metrics), sharex=True, sharey = 'row')

    if num_combinations == 1:
        axes = axes.reshape(-1, 1)  # ensure axes is always 2D for single-column cases
    if num_metrics == 1:
        axes = axes.reshape(1, -1)  # ensure axes is always 2D for single-row cases
    
    legend_handles = []
    legend_labels = []
    # pane_invalid_legend = False
    # nopane_invalid_legend = False

    for col_idx, (wa, ws) in enumerate([(wa, ws) for wa in wa_values for ws in ws_values]):
        for row_idx, metric in enumerate(metrics):
            pane_ax = axes[row_idx * 2, col_idx]
            nopane_ax = axes[row_idx * 2 + 1, col_idx]
            pane_values = []
            nopane_values = []
            
            for rate_idx, rate in enumerate(injection_rates):
                pane_path = os.path.join(base_path, f"{wa}/{ws}/{rate}/pane/{metric}.csv")
                nopane_path = os.path.join(base_path, f"{wa}/{ws}/{rate}/nopane/{metric}.csv")

                if os.path.exists(pane_path):
                    pane_data = pd.read_csv(pane_path, names=["ts", "value"])
                    # pane_data = pane_data[pane_data["value"] != -1] # filter out -1 values
                    pane_data["ts"] = range(len(pane_data))
                    if metric == "memory.size":
                        pane_data["value"] /= 1024 * 1024 # convert bytes to MB
                    if metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                        pane_data["value"] /= 1000 # convert to 10^3

                    # plot valid data (line)
                    pane_valid_data = pane_data[pane_data["value"] != -1]
                    pane_values.extend(pane_valid_data["value"].tolist())
                    line, = pane_ax.plot(pane_valid_data["ts"], pane_valid_data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='-')
                    # plot -1 as hollow circles at the bottom of each subplot
                    # pane_invalid_data = pane_data[pane_data["value"] == -1]
                    # pane_ax.scatter(pane_invalid_data["ts"], [0]*len(pane_invalid_data), facecolors='none', edgecolors=colors[rate_idx], marker='o')
                    #line, = pane_ax.plot(pane_data["ts"], pane_data["value"], label=f"pane {rate}", color=colors[rate_idx], linestyle='-')

                    if row_idx == 0 and col_idx == 0:
                        legend_handles.append(line)
                        legend_labels.append(f"{rate // 1000} $10^3$ t/s (pane)")
                        # if len(pane_invalid_data) > 0 and row_idx == 0:
                        #     pane_invalid_legend = mlines.Line2D(
                        #         [], [], 
                        #         color=colors[rate_idx],
                        #         marker='o',
                        #         linestyle='None',
                        #         markerfacecolor='none'
                        #     )
                        #     legend_handles.append(pane_invalid_legend)
                        #     legend_labels.append("(missing value) -1")
                        #     pane_invalid_legend = True
                        
                if os.path.exists(nopane_path):
                    nopane_data = pd.read_csv(nopane_path, names=["ts", "value"])
                    # nopane_data = nopane_data[nopane_data["value"] != -1]
                    nopane_data["ts"] = range(len(nopane_data))
                    if metric == "memory.size":
                        nopane_data["value"] /= 1024 * 1024 # convert bytes to MB
                    if metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                        nopane_data["value"] /= 1000 # convert to 10^3 t/s
                    
                    # plot valid data (line)
                    nopane_valid_data = nopane_data[nopane_data["value"] != -1]
                    nopane_values.extend(nopane_valid_data["value"].tolist())
                    line, = nopane_ax.plot(nopane_valid_data["ts"], nopane_valid_data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='--')
                    # plot -1 as hollow circles at the bottom of each subplot
                    # nopane_invalid_data = nopane_data[nopane_data["value"] == -1]
                    # nopane_ax.scatter(nopane_invalid_data["ts"], [0]*len(nopane_invalid_data), facecolors='none', edgecolors=colors[rate_idx], marker='o')
                    #line, = nopane_ax.plot(nopane_data["ts"], nopane_data["value"], label=f"nopane {rate}", color=colors[rate_idx], linestyle='--')

                    if row_idx == 0 and col_idx == 0:
                        legend_handles.append(line)
                        legend_labels.append(f"{rate // 1000} $10^3$ t/s (nopane)")
                        # if len(nopane_invalid_data) > 0 and row_idx == 0:
                        #     nopane_invalid_legend = mlines.Line2D(
                        #         [], [], 
                        #         color=colors[rate_idx],
                        #         marker='o',
                        #         linestyle='None',
                        #         markerfacecolor='none'
                        #     )
                        #     legend_handles.append(nopane_invalid_legend)
                        #     legend_labels.append("(missing value) -1")
                        #     nopane_invalid_legend = True

            pane_ax.set_title(f"({wa}, {ws})" if row_idx == 0 else "")
            if col_idx == 0:
                pane_ax.set_ylabel(y_labels[metric])
                pane_ax.yaxis.set_label_coords(-0.1, -0.02) # shift the label downwards
            # pane_ax.set_ylabel(y_labels[metric] if col_idx == 0 else "")
            nopane_ax.set_ylabel("")
            # scientic notation to y-axis
            # pane_ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
            # pane_ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))
            # nopane_ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
            # nopane_ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))

            if row_idx == num_metrics - 1:
                pane_ax.set_xlabel("timestamp")
                nopane_ax.set_xlabel("timestamp")
            
            max_y = global_max_y[metric] if global_max_y[metric] > 0 else 1
            # print(f"{metric} - max_y: {max_y}")
            common_ylim = (0, max_y * 1.05)
            pane_ax.set_ylim(common_ylim)
            nopane_ax.set_ylim(common_ylim)

    fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), bbox_to_anchor=(0.5, 0.93))
    plt.subplots_adjust(wspace=0, hspace=0)


import plotly.graph_objs as go
from plotly.subplots import make_subplots

def plot_metrics_by_rate_plotly(base_path, colors, wa_values, ws_values, injection_rates, html_path):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (s)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate (10³ t/s)",
        "throughput.rate": "throughput (10³ t/s)",
        "tuples.count": "tuples (10³)"
    }

    # get global_max_y for each metric
    global_max_y = {metric: float("-inf") for metric in metrics}
    data_dict = {}

    for wa in wa_values:
        for ws in ws_values:
            for rate in injection_rates:
                for metric in metrics:
                    for pane_type in ["pane", "nopane"]:
                        path = os.path.join(base_path, f"{wa}/{ws}/{rate}/{pane_type}/{metric}.csv")
                        if os.path.exists(path):
                            data = pd.read_csv(path, names=["ts", "value"])
                            data["value"] = data["value"].replace(-1, np.nan) # replace -1 with nan
                            data["ts"] = range(len(data))
                            if metric == "memory.size":
                                data["value"] /= 1024 * 1024
                            elif metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                                data["value"] /= 1000
                            key = (wa, ws, rate, pane_type, metric)
                            data_dict[key] = data
                            if not data.empty:
                                global_max_y[metric] = max(global_max_y[metric], data["value"].max())

    # plot
    num_metrics = len(metrics)
    combinations = [(wa, ws) for wa in wa_values for ws in ws_values]
    num_cols = len(combinations)
    fig = make_subplots(
        rows=num_metrics * 2,
        cols=num_cols,
        shared_xaxes=True,
        shared_yaxes='rows',
        vertical_spacing=0,
        horizontal_spacing=0,
        subplot_titles=[f"({wa}, {ws})" if i < len(combinations) else "" for i, (wa, ws) in enumerate(combinations * num_metrics)]
    )

    # plot
    show_legends = set()
    for rate_idx, rate in enumerate(injection_rates):
            for col_idx, (wa, ws) in enumerate(combinations):
                for row_idx, metric in enumerate(metrics):
                    for pane_type, dash, offset in [("pane", "solid", 1), ("nopane", "dash", 2)]:
                        key = (wa, ws, rate, pane_type, metric)
                        if key in data_dict:
                            data = data_dict[key]
                            legend_key = (rate, pane_type)
                            showlegend = legend_key not in show_legends
                            if showlegend:
                                show_legends.add(legend_key)
                            fig.add_trace(
                                go.Scatter(
                                    x=data["ts"],
                                    y=data["value"],
                                    mode='lines',
                                    name=f"{rate // 1000}·10³ t/s ({pane_type})" if showlegend else None,
                                    line=dict(color=colors[rate_idx % len(colors)], dash=dash),
                                    legendgroup=f"{pane_type}-{rate}",
                                    legendgrouptitle_text=None,
                                    showlegend=showlegend,
                                    connectgaps=True
                                ),
                                row=row_idx * 2 + offset,
                                col=col_idx + 1
                            )
    
    # set y-limits and labels
    for row_idx, metric in enumerate(metrics):
        max_y = global_max_y[metric] * 1.05 if global_max_y[metric] > 0 else 1
        for col in range(num_cols):
            fig.update_yaxes(range=[0, max_y], row=row_idx * 2 + 1, col=col + 1)
            fig.update_yaxes(range=[0, max_y], row=row_idx * 2 + 2, col=col + 1)

        y_pos = 1 - ((row_idx + 0.5) / num_metrics)

        fig.add_annotation(
            text=y_labels[metric],
            xref="paper",
            yref="paper",
            x=-0.01, # left
            y=y_pos, # in the middle of two subplots
            showarrow=False,
            textangle=-90, # show vertically
            font=dict(size=12),
            xanchor="right",
            yanchor="middle"
        )

        # fig.update_yaxes(
        #     title_text=y_labels[metric],
        #     row=row_idx * 2 + 2,
        #     col=1,
        #     title_standoff=10
        #     )

    fig.update_layout(
        height=500 * num_metrics,
        width=700 * num_cols,
        hovermode="x unified",
        margin=dict(l=80, r=10, t=40, b=10),
        legend=dict(
            orientation="h",
            yanchor="bottom",
            y=1.02,
            xanchor="center",
            x=0.5,
            font=dict(size=12),
            traceorder="grouped",
        )
    )

    output_html_path = os.path.join(base_path, html_path)
    fig.write_html(output_html_path)
    print(f"saved html to: {output_html_path}")
    fig.show()


def plot_average_metrics_by_rate_plotly(base_path, colors, wa_values, ws_values, injection_rates, html_path):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (s)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate (10³ t/s)",
        "throughput.rate": "throughput (10³ t/s)",
        "tuples.count": "tuples (10³)"
    }

    combinations = [(wa, ws) for wa in wa_values for ws in ws_values]
    num_metrics = len(metrics)
    num_cols = len(combinations)

    # get the average for each metric and summarize into the data_summary
    data_summary = {
        (wa, ws): {
            metric: {"pane": [], "nopane": []} for metric in metrics
        } for wa in wa_values for ws in ws_values
    }

    for wa in wa_values:
        for ws in ws_values:
            for rate in injection_rates:
                for metric in metrics:
                    for pane_type in ["pane", "nopane"]:
                        path = os.path.join(base_path, f"{wa}/{ws}/{rate}/{pane_type}/{metric}.csv")
                        if os.path.exists(path):
                            values = pd.read_csv(path, names=["ts", "value"])["value"].to_numpy()
                            if len(values) >= 10:
                                trimmed_values = values[int(len(values) * 0.1) : int(len(values) * 0.9)]
                                trimmed_values = trimmed_values[trimmed_values != -1]
                                if metric == "memory.size":
                                    trimmed_values = trimmed_values.astype(float) / (1024 * 1024)
                                elif metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                                    trimmed_values = trimmed_values.astype(float) / 1000
                                if len(trimmed_values) > 0:
                                    average_trimmed_values = trimmed_values.mean()
                                    data_summary[(wa, ws)][metric][pane_type].append((rate, average_trimmed_values))

    # make subplots
    fig = make_subplots(
        rows = num_metrics,
        cols = num_cols,
        shared_xaxes = False,
        shared_yaxes = "rows",
        horizontal_spacing = 0,
        vertical_spacing = 0,
        subplot_titles=[f"({wa}, {ws})" if i < len(combinations) else "" for i, (wa, ws) in enumerate(combinations * num_metrics)]
    )

    # add data
    for col_idx, (wa, ws) in enumerate(combinations):
        for row_idx, metric in enumerate(metrics):
            for pane_type, dash, color_idx in [("pane", "solid", 0), ("nopane", "dash", 1)]:
                data_points = sorted(data_summary[(wa, ws)][metric][pane_type])
                if data_points:
                    x_vals, y_vals = zip(*data_points)
                    fig.add_trace(
                        go.Scatter(
                            x = list(x_vals),
                            y = list(y_vals),
                            mode = "lines + markers",
                            name = f"{pane_type}",
                            line = dict(color = colors[color_idx], dash = dash),
                            legendgroup = pane_type,
                            showlegend = (col_idx == 0 and row_idx == 0) # show the legend only once
                        ),
                        row = row_idx + 1,
                        col = col_idx + 1
                    )
    
    # add annotation to make the y labels show in the middle of the y axis
    # for row_idx, metric in enumerate(metrics):
    #     y_pos = 1 - ((row_idx + 0.5) / num_metrics)
    #     fig.add_annotation(
    #         text = y_labels[metric],
    #         xref = "paper",
    #         yref = "paper",
    #         x = -0.04,
    #         y = y_pos,
    #         showarrow=False,
    #         textangle=-90, # show vertically
    #         font=dict(size=12),
    #         xanchor="right",
    #         yanchor="middle"
    #     )
    
    # y_labels: only show in the left of the first column
    for row_idx, metric in enumerate(metrics):
        fig.update_yaxes(
            title_text = y_labels[metric],
            row = row_idx + 1,
            col = 1,
            title_standoff = 10
        )
    
    # x_laebls: hide non-bottom row's x ticks
    for row in range(1, num_metrics):
        for col in range(num_cols):
            fig.update_xaxes(showticklabels = False, row = row, col = col + 1)
    
    # add the x axix label in the middle below the last row
    fig.add_annotation(
        text = "input rate (t/s)",
        xref = "paper",
        yref = "paper",
        x = 0.5,
        y = -0.015,
        showarrow = False,
        font = dict(size=12),
        xanchor = "center",
        yanchor = "top"
    )

    # set the x tick: default ticks + injection_rates
    default_ticks = list(range(0, max(injection_rates) + 10000, 10000))
    merged_ticks = sorted(default_ticks + injection_rates)
    tick_text = [f"{tick // 1000}k" for tick in merged_ticks]

    for row in range(1, num_metrics + 1):
        for col in range(1, num_cols + 1):
            fig.update_xaxes(
                tickvals = merged_ticks,
                ticktext = tick_text,
                row = row,
                col = col
            )

    fig.update_layout(
        height = 400 * num_metrics,
        width = 500 * num_cols,
        hovermode = "x unified",
        margin = dict(l=80, r=10, t=40, b=80),
        legend = dict(
            orientation = "h",
            yanchor = "bottom",
            y = 1.02,
            xanchor="center",
            x=0.5,
            font=dict(size=12),
            traceorder="grouped",
        )
    )

    output_html_path = os.path.join(base_path, html_path)
    fig.write_html(output_html_path)
    print(f"saved html to: {output_html_path}")
    fig.show()