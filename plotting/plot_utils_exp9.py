import os
import math
import pandas as pd
import matplotlib.pyplot as plt
import matplotlib.ticker as mticker
import matplotlib.lines as mlines

# one column -- filter out 'value == -1'
# def plot_metrics_by_rate_one_column(base_path, colors, injection_rates):
#     metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
#     y_labels = {
#         "latency.average": "latency (ms)",
#         "memory.size": "memory (MB)",
#         "outrate.rate": "outrate (t/s)",
#         "throughput.rate": "throughput (t/s)",
#         "tuples.count": "tuples"
#     }
#     num_metrics = len(metrics)

#     fig, axes = plt.subplots(num_metrics, 1, figsize=(6, 4 * num_metrics), sharex=True)

#     if num_metrics == 1:
#         axes = [axes]  # ensure it is always iterable
    
#     legend_handles = []
#     legend_labels = []

#     for row_idx, metric in enumerate(metrics):
#         ax = axes[row_idx]
    
#         for rate_idx, rate in enumerate(injection_rates):
#             metric_path = os.path.join(base_path, str(rate), f"{metric}.csv")
#             if os.path.exists(metric_path):
#                 data = pd.read_csv(metric_path, names=["ts", "value"])
#                 data = data[data["value"] != -1] # filter out -1
#                 data["ts"] = range(len(data))
#                 if metric == "memory.size":
#                     data["value"] /= 1024 * 1024 # convert bytes to MB
#                 line, = ax.plot(data["ts"], data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='-')

#                 if row_idx == 0:
#                     legend_handles.append(line)
#                     legend_labels.append(f"{rate} t/s")
        
#         ax.set_ylabel(y_labels[metric])
#         ax.yaxis.set_label_coords(-0.1, 0.5)
#         ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
#         ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))

#     axes[-1].set_xlabel("timestamp")

#     fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), fontsize="small", bbox_to_anchor=(0.5, 0.92))
#     plt.subplots_adjust(wspace=0, hspace=0)

#     wa_ws = os.path.normpath(base_path).split(os.sep)[-2:]
#     wa = wa_ws[0]
#     ws = wa_ws[1]
#     fig.suptitle(f"wa = ({wa}) and ws = ({ws})", y=0.94)

# keep the 'value == -1' and display as the hollow circles
def plot_metrics_by_rate_one_column(base_path, colors, injection_rates):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (s)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate ($10^3$ t/s)",
        "throughput.rate": "throughput ($10^3$ t/s)",
        "tuples.count": "tuples ($10^3$)"
    }
    num_metrics = len(metrics)

    fig, axes = plt.subplots(num_metrics, 1, figsize=(6, 4 * num_metrics), sharex=True)

    if num_metrics == 1:
        axes = [axes]  # ensure it is always iterable
    
    legend_handles = []
    legend_labels = []
    # invalid_legend = False

    for row_idx, metric in enumerate(metrics):
        ax = axes[row_idx]
        values = []
    
        for rate_idx, rate in enumerate(injection_rates):
            metric_path = os.path.join(base_path, str(rate), f"{metric}.csv")
            if os.path.exists(metric_path):
                data = pd.read_csv(metric_path, names=["ts", "value"])
                # data = data[data["value"] != -1] # filter out -1
                data["ts"] = range(len(data))
                if metric == "memory.size":
                    data["value"] /= 1024 * 1024 # convert bytes to MB
                if metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                    data["value"] /= 1000 # convert to 10^3
                # plot valid data (line)
                valid_data = data[data["value"] != -1]
                values.extend(valid_data["value"].tolist())
                line, = ax.plot(valid_data["ts"], valid_data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='-')
                # plot -1 as hollow circles at the bottom of each subplot
                # invalid_data = data[data["value"] == -1]
                # ax.scatter(invalid_data["ts"], [0]*len(invalid_data), facecolors='none', edgecolors=colors[rate_idx], marker='o')

                if row_idx == 0:
                    legend_handles.append(line)
                    legend_labels.append(f"{rate // 1000} $10^3$ t/s")
                    # if len(invalid_data) > 0 and row_idx == 0:
                    #     invalid_legend = mlines.Line2D(
                    #         [], [], 
                    #         color=colors[rate_idx],
                    #         marker='o',
                    #         linestyle='None',
                    #         markerfacecolor='none'
                    #     )
                    #     legend_handles.append(invalid_legend)
                    #     legend_labels.append("(missing value) -1")
                    #     invalid_legend = True
        
        ax.set_ylabel(y_labels[metric])
        ax.yaxis.set_label_coords(-0.1, 0.5)
        # ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
        # ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))

    axes[-1].set_xlabel("timestamp")

    max_y = max(values) if values else 0
    common_ylim = (0, max_y * 1.2)
    ax.set_ylim(common_ylim)

    fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), fontsize="small", bbox_to_anchor=(0.5, 0.92))
    plt.subplots_adjust(wspace=0, hspace=0)

    wa_ws = os.path.normpath(base_path).split(os.sep)[-2:]
    wa = wa_ws[0]
    ws = wa_ws[1]
    fig.suptitle(f"wa = ({wa}) and ws = ({ws})", y=0.94)

# several columns -- filter out 'value == -1'
# def plot_metrics_by_rate_several_columns(base_path, colors, injection_rates):
#     metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
#     y_labels = {
#         "latency.average": "latency (ms)",
#         "memory.size": "memory (MB)",
#         "outrate.rate": "outrate (t/s)",
#         "throughput.rate": "throughput (t/s)",
#         "tuples.count": "tuples"
#     }
#     num_metrics = len(metrics)
#     cols = 2
#     rows = math.ceil(num_metrics / cols)

#     fig, axes = plt.subplots(rows, cols, figsize=(6 * cols, 4 * rows), sharex=True)
#     axes = axes.flatten() # flatten to easily index

#     if num_metrics == 1:
#         axes = [axes]  # ensure it is always iterable
    
#     legend_handles = []
#     legend_labels = []

#     for row_idx, metric in enumerate(metrics):
#         ax = axes[row_idx]
    
#         for rate_idx, rate in enumerate(injection_rates):
#             metric_path = os.path.join(base_path, str(rate), f"{metric}.csv")
#             if os.path.exists(metric_path):
#                 data = pd.read_csv(metric_path, names=["ts", "value"])
#                 data = data[data["value"] != -1] # filter out -1
#                 data["ts"] = range(len(data))
#                 if metric == "memory.size":
#                     data["value"] /= 1024 * 1024 # convert bytes to MB
#                 line, = ax.plot(data["ts"], data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='-')

#                 if row_idx == 0:
#                     legend_handles.append(line)
#                     legend_labels.append(f"{rate} t/s")
                
#                 if row_idx % 2 == 1: # second column in each row
#                     ax.yaxis.tick_right()
#                     ax.yaxis.set_label_position('right')
#                 else:
#                     ax.yaxis.set_label_coords(-0.1, 0.5)

#                 ax.set_ylabel(y_labels[metric])
#                 ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
#                 ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))
    
#     # hide unused subplots if any
#     for i in range(len(metrics), len(axes)):
#         fig.delaxes(axes[i])

#     for col in range(cols):
#         index = (rows - 1) * cols + col
#         if index < len(axes):
#             axes[index].set_xlabel("timestamp")

#     fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), fontsize="small", bbox_to_anchor=(0.5, 0.92))
#     plt.subplots_adjust(wspace=0, hspace=0)

#     wa_ws = os.path.normpath(base_path).split(os.sep)[-2:]
#     wa = wa_ws[0]
#     ws = wa_ws[1]
#     fig.suptitle(f"wa = ({wa}) and ws = ({ws})", y=0.94)
    
# keep the 'value == -1' and display as the hollow circles
def plot_metrics_by_rate_several_columns(base_path, colors, injection_rates):
    metrics = ["latency.average", "memory.size", "outrate.rate", "throughput.rate", "tuples.count"]
    y_labels = {
        "latency.average": "latency (s)",
        "memory.size": "memory (MB)",
        "outrate.rate": "outrate ($10^3$ t/s)",
        "throughput.rate": "throughput ($10^3$ t/s)",
        "tuples.count": "tuples ($10^3$)"
    }
    num_metrics = len(metrics)
    cols = 2
    rows = math.ceil(num_metrics / cols)

    fig, axes = plt.subplots(rows, cols, figsize=(6 * cols, 4 * rows), sharex=True)
    axes = axes.flatten() # flatten to easily index

    if num_metrics == 1:
        axes = [axes]  # ensure it is always iterable
    
    legend_handles = []
    legend_labels = []
    # invalid_legend = False

    for row_idx, metric in enumerate(metrics):
        ax = axes[row_idx]
        values = []
    
        for rate_idx, rate in enumerate(injection_rates):
            metric_path = os.path.join(base_path, str(rate), f"{metric}.csv")
            if os.path.exists(metric_path):
                data = pd.read_csv(metric_path, names=["ts", "value"])
                # data = data[data["value"] != -1] # filter out -1
                data["ts"] = range(len(data))
                if metric == "memory.size":
                    data["value"] /= 1024 * 1024 # convert bytes to MB
                if metric in ["latency.average", "outrate.rate", "throughput.rate", "tuples.count"]:
                    data["value"] /= 1000 # convert to 10^3
                # plot valid data (line)
                valid_data = data[data["value"] != -1]
                values.extend(valid_data["value"].tolist())
                line, = ax.plot(valid_data["ts"], valid_data["value"], label=f"{rate}", color=colors[rate_idx], linestyle='-')
                # plot -1 as hollow circles at the bottom of each subplot
                # invalid_data = data[data["value"] == -1]
                # ax.scatter(invalid_data["ts"], [0]*len(invalid_data), facecolors='none', edgecolors=colors[rate_idx], marker='o')

                if row_idx == 0:
                    legend_handles.append(line)
                    legend_labels.append(f"{rate // 1000} $10^3$ t/s")
                    # if len(invalid_data) > 0 and row_idx == 0:
                    #     invalid_legend = mlines.Line2D(
                    #         [], [], 
                    #         color=colors[rate_idx],
                    #         marker='o',
                    #         linestyle='None',
                    #         markerfacecolor='none'
                    #     )
                    #     legend_handles.append(invalid_legend)
                    #     legend_labels.append("(missing value) -1")
                    #     invalid_legend = True
                
                if row_idx % 2 == 1: # second column in each row
                    ax.yaxis.tick_right()
                    ax.yaxis.set_label_position('right')
                else:
                    ax.yaxis.set_label_coords(-0.1, 0.5)

                ax.set_ylabel(y_labels[metric])
                # ax.yaxis.set_major_formatter(mticker.ScalarFormatter(useMathText=True))
                # ax.ticklabel_format(style='sci', axis='y', scilimits=(0,0))
    
    # hide unused subplots if any
    for i in range(len(metrics), len(axes)):
        fig.delaxes(axes[i])

    for col in range(cols):
        index = (rows - 1) * cols + col
        if index < len(axes):
            axes[index].set_xlabel("timestamp")

    max_y = max(values) if values else 0
    common_ylim = (0, max_y * 1.2)
    ax.set_ylim(common_ylim)

    fig.legend(legend_handles, legend_labels, loc="upper center", ncol=len(injection_rates), bbox_to_anchor=(0.5, 0.93))
    plt.subplots_adjust(wspace=0, hspace=0)

    wa_ws = os.path.normpath(base_path).split(os.sep)[-2:]
    wa = wa_ws[0]
    ws = wa_ws[1]
    fig.suptitle(f"wa = ({wa}) and ws = ({ws})", y=0.94)

