import os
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