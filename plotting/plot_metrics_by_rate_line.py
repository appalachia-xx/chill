import os
import pandas as pd
import matplotlib.pyplot as plt
import argparse

def plot_metrics_by_rate_line(base_folder, colors):
    """
    Reads CSV files for different metrics and creates a single plot with rows for each injection rate
    and columns for each metric (tuples, memory, throughput, latency).
    """
    # Metrics and their corresponding filenames
    metrics = {
        'tuples': 'tuples.count.csv',
        'memory': 'memory.size.csv',
        'throughput': 'throughput.rate.csv',
        'latency': 'latency.average.csv'
    }

    wa_values = [20, 60, 100]
    ws_values = [7200, 10800]
    injection_rates = [200000, 100000, 50000, 40000, 25000]

    # order of the (wa, ws) combinations
    order = [f"({wa}, {ws})" for wa in wa_values for ws in sorted(ws_values, reverse=True)]

    # initialize a dictionary to store data for each injection rate
    data_by_metric = {metric: {rate: [] for rate in injection_rates} for metric in metrics}

    # define colors for each injection rate
    rate_colors = {rate: colors[i] for i, rate in enumerate(injection_rates)}

    # traverse the directory to collect data
    for root, dirs, files in os.walk(base_folder):
        path_parts = root.split(os.sep)
        try:
            wa = int(path_parts[-3])
            ws = int(path_parts[-2])
            rate = int(path_parts[-1])
            if wa in wa_values and ws in ws_values and rate in injection_rates:
                # ensure consistent formatting for Combination
                combination = f"({wa}, {ws})"
                for metric, file_name in metrics.items():
                    file_path = os.path.join(root, file_name)
                    if os.path.exists(file_path):
                        df = pd.read_csv(file_path, names=['timestamp', 'value'])
                        df = df[df['value'] != -1]
                        mean_value = df['value'].mean()
                        if metric == 'memory':
                            mean_value /= 1024 * 1024 * 1024 # conver bytes to GB
                        data_by_metric[metric][rate].append((combination, mean_value))
        except ValueError as e:
            print(f"Error parsing path {root}: {e}")
            continue

    # Create a single plot
    num_metrics = len(metrics)
    num_cols = 2
    num_rows = (num_metrics + 1) // num_cols

    fig, axes = plt.subplots(num_rows, num_cols, figsize=(num_cols * 8, num_rows * 6))
    axes = axes.flatten()
    # fig.suptitle("Metrics by Injection Rate", fontsize=20)

    for i, (metric, ax) in enumerate(zip(metrics.keys(), axes)):
        for rate, data in data_by_metric[metric].items():
            df = pd.DataFrame(data, columns=['combination', 'value'])
            if not df.empty:
                # enforce the correct order of x-axis
                df['combination'] = pd.Categorical(df['combination'], categories=order, ordered=True)
                df = df.sort_values(by='combination')
                ax.plot(df['combination'], df['value'], marker='o', label=f"${rate // 1000} \\times 10^3$ t/s", color=rate_colors[rate])
        unit = 't' if metric == 'tuples' else 'GB' if metric == 'memory' else 't/s' if metric == 'throughput' else 'ms'
        ax.set_title(f"{metric.capitalize()} ({unit})")
        ax.set_xlabel("(WA, WS)")
        ax.set_ylabel(metric.capitalize())
        ax.tick_params(axis='x', rotation=30)
    
    # remove unused axes if any
    for j in range(len(metrics), len(axes)):
        fig.delaxes(axes[j])
    
    # legend for the injection rate
    handles = [plt.Line2D([0], [0], color = color, lw = 4, label = f'${rate // 1000} \\times 10^3$ t/s') for rate, color in rate_colors.items()]
    fig.legend(handles = handles, loc = 'upper center', ncol = len(injection_rates), fontsize = 12, bbox_to_anchor = (0.5, 0.98))

    plt.tight_layout(rect=[0, 0, 1, 0.95])
    output_path = os.path.join(base_folder, "metrics_by_rate_line.pdf")
    plt.savefig(output_path)
    plt.close()

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Generate a single plot for metrics grouped by injection rates.")
    parser.add_argument("base_folder", type=str, help="Base folder of CSV files")

    args = parser.parse_args()

    colors = ['slateblue', 'lightsalmon', 'olive', 'lightblue', 'lightgreen', 'orangered']
    plot_metrics_by_rate_line(args.base_folder, colors)
