import os
import pandas as pd
import matplotlib.pyplot as plt
import matplotlib.ticker as mticker


def plot_metrics_by_rate(base_path, colors, wa_values, ws_values, injection_rates):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (ms)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate (t/s)",
        "throughput.rate": "throughput (t/s)",
        "tuples.count": "tuples"
    }
    num_metrics = len(metrics)
    num_combinations = len(wa_values) * len(ws_values)

    fig, axes = plt.subplots(num_metrics * 2, num_combinations, figsize=(6 * num_combinations, 4 * num_metrics), sharex=True, sharey = 'row')

    if num_combinations == 1:
        axes = axes.reshape(-1, 1)  # ensure axes is always 2D for single-column cases
    if num_metrics == 1:
        axes = axes.reshape(1, -1)  # ensure axes is always 2D for single-row cases
    
    legend_handles = []
    legend_labels = []

    for col_idx, (wa, ws) in enumerate([(wa, ws) for wa in wa_values for ws in ws_values]):
        for row_idx, metric in enumerate(metrics):
            pane_ax = axes[row_idx * 2, col_idx]
            nopane_ax = axes[row_idx * 2 + 1, col_idx]
            
            for rate_idx, rate in enumerate(injection_rates):
                pane_path = os.path.join(base_path, f"{wa}/{ws}/{rate}/pane/{metric}.csv")
                nopane_path = os.path.join(base_path, f"{wa}/{ws}/{rate}/nopane/{metric}.csv")
                # print(f"checking: {pane_path} - exists: {os.path.exists(pane_path)}")
                # print(f"checking: {nopane_path} - exists: {os.path.exists(nopane_path)}")

                if os.path.exists(pane_path):
                    pane_data = pd.read_csv(pane_path, names=["ts", "value"])
                    pane_data = pane_data[pane_data["value"] != -1] # filter out -1 values
                    pane_data["ts"] = range(len(pane_data))
                    if metric == "memory.size":
                        pane_data["value"] /= 1024 * 1024 # convert bytes to MB
                    line, = pane_ax.plot(pane_data["ts"], pane_data["value"], label=f"pane {rate}", color=colors[rate_idx], linestyle='-')

                    if row_idx == 0 and col_idx == 0:
                        legend_handles.append(line)
                        legend_labels.append(f"{rate} (pane)")

                if os.path.exists(nopane_path):
                    nopane_data = pd.read_csv(nopane_path, names=["ts", "value"])
                    nopane_data = nopane_data[nopane_data["value"] != -1]
                    nopane_data["ts"] = range(len(nopane_data))
                    if metric == "memory.size":
                        nopane_data["value"] /= 1024 * 1024 # convert bytes to MB
                    line, = nopane_ax.plot(nopane_data["ts"], nopane_data["value"], label=f"nopane {rate}", color=colors[rate_idx], linestyle='--')

                    if row_idx == 0 and col_idx == 0:
                        legend_handles.append(line)
                        legend_labels.append(f"{rate} (nopane)")

            pane_ax.set_title(f"({wa}, {ws})" if row_idx == 0 else "")
            if col_idx == 0:
                pane_ax.set_ylabel(y_labels[metric])
                pane_ax.yaxis.set_label_coords(-0.1, -0.02) # shift the label downwards
            # pane_ax.set_ylabel(y_labels[metric] if col_idx == 0 else "")
            nopane_ax.set_ylabel("")
            # scientic notation to y-axis
            pane_ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
            pane_ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))
            nopane_ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
            nopane_ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))

            if row_idx == num_metrics - 1:
                pane_ax.set_xlabel("timestamp")
                nopane_ax.set_xlabel("timestamp")

    fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), fontsize="small", bbox_to_anchor=(0.5, 0.92))
    
    plt.subplots_adjust(wspace=0, hspace=0)