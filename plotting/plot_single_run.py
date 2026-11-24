import argparse
import pandas as pd
import matplotlib.pyplot as plt
import os
from matplotlib.ticker import ScalarFormatter

class UnitScalarFormatter(ScalarFormatter):
    """ScalarFormatter that appends a unit string to the exponent offset label."""
    def __init__(self, unit="", **kwargs):
        super().__init__(**kwargs)
        self._unit = unit

    def get_offset(self):
        s = super().get_offset()
        if s and self._unit:
            return s + " " + self._unit
        return s

plt.rcParams["axes.labelsize"] = 14
plt.rcParams["xtick.labelsize"] = 12
plt.rcParams["ytick.labelsize"] = 12

parser = argparse.ArgumentParser()
parser.add_argument("data_dir")
parser.add_argument("output_pdf")
parser.add_argument("--memory",      action="store_true", help="add memory subplot")
parser.add_argument("--output-rate", action="store_true", help="add output rate subplot")
parser.add_argument("--input-file",  default=None,        help="input CSV to show distinct keys per second")
args = parser.parse_args()

DATA_DIR   = args.data_dir
OUTPUT_PDF = args.output_pdf

SKIP_START = 100
SKIP_END   = 20

def load_csv(filename):
    path = os.path.join(DATA_DIR, filename)
    df = pd.read_csv(path, header=None, names=["ts", "value"])
    df = df.sort_values("ts").reset_index(drop=True)
    t0 = df["ts"].iloc[0]
    df["elapsed"] = df["ts"] - t0
    return df

def trim(df):
    total = df["elapsed"].max()
    return df[(df["elapsed"] >= SKIP_START) & (df["elapsed"] <= total - SKIP_END)].copy()

injection = trim(load_csv("injectionrate.rate.csv"))
windows   = trim(load_csv("windowsChange.count.csv"))
outrate   = trim(load_csv("outrate.rate.csv")) if args.output_rate else None

x_min = injection["elapsed"].min()
x_max = injection["elapsed"].max()

# compute distinct keys per second from input file (if provided)
keys_per_sec = None
if args.input_file:
    inp = pd.read_csv(args.input_file, header=None, names=["type", "ts", "key", "value"])
    t0_inp = inp["ts"].iloc[0]
    inp["elapsed"] = (inp["ts"] - t0_inp) // 1000  # ms to second bucket
    kps = inp.groupby("elapsed")["key"].nunique().reset_index()
    kps.columns = ["elapsed", "distinct_keys"]
    total_kps = kps["elapsed"].max()
    keys_per_sec = kps[(kps["elapsed"] >= SKIP_START) & (kps["elapsed"] <= total_kps - SKIP_END)].copy()

# panels: (x, y, ylabel, unit_suffix, ylim)
# unit_suffix: appended after the sci-notation exponent (e.g. " t/s" → "×10⁴ t/s")
# ylim: (ymin, ymax) to fix the y range, or None for auto
panels = []
if keys_per_sec is not None:
    panels.append((keys_per_sec["elapsed"], keys_per_sec["distinct_keys"], "Distinct Keys", None, None))
panels.append((injection["elapsed"], injection["value"], "Injection Rate", "(tuples/second)", (5000, 15000)))
if outrate is not None:
    panels.append((outrate["elapsed"], outrate["value"], "Output Rate (t/s)", None, None))
panels.append((windows["elapsed"], windows["value"], "Active Windows", None, None))

def apply_common(ax, unit_suffix=None, ylim=None):
    if unit_suffix:
        fmt = UnitScalarFormatter(unit=unit_suffix, useMathText=True)
        fmt.set_scientific(True)
        fmt.set_powerlimits((0, 0))
        ax.yaxis.set_major_formatter(fmt)
    else:
        ax.ticklabel_format(axis="y", style="sci", scilimits=(0, 0), useMathText=True, useOffset=False)
    ax.set_xlim(x_min, x_max)
    if ylim is not None:
        margin = (ylim[1] - ylim[0]) * 0.05
        ax.set_ylim(ylim[0] - margin, ylim[1] + margin)
    ax.set_xticks([])

if args.memory:
    memory = trim(load_csv("memory.size.csv"))
    import math
    n_rows = math.ceil(len(panels) / 2)
    fig, axes = plt.subplots(n_rows, 2, figsize=(8, 3 * n_rows))

    for idx, (x, y, label, suffix, ylim) in enumerate(panels):
        row, col = divmod(idx, 2)
        axes[row, col].plot(x, y, linewidth=2)
        axes[row, col].set_ylabel(label)
        apply_common(axes[row, col], suffix, ylim)

    next_row, next_col = divmod(len(panels), 2)
    ax_mem = axes[next_row, next_col]
    ax_mem.plot(memory["elapsed"], memory["value"] / (1024 * 1024), linewidth=2)
    ax_mem.set_ylabel("Memory Cons. (MB)")
    ax_mem.yaxis.set_major_formatter(plt.FormatStrFormatter("%.2f"))
    ax_mem.set_xlim(x_min, x_max)
    ax_mem.set_xticks([])

    total_slots = n_rows * 2
    for slot in range(len(panels) + 1, total_slots):
        r, c = divmod(slot, 2)
        axes[r, c].set_visible(False)

    fig.tight_layout()
    fig.subplots_adjust(hspace=0)

else:
    n_rows = len(panels)
    fig_height = max(4, 2 * n_rows)
    fig, axes = plt.subplots(n_rows, 1, figsize=(4, fig_height), sharex=True)
    fig.subplots_adjust(hspace=0)

    if n_rows == 1:
        axes = [axes]

    for ax, (x, y, label, suffix, ylim) in zip(axes, panels):
        ax.plot(x, y, linewidth=2)
        ax.set_ylabel(label)
        apply_common(ax, suffix, ylim)
        ax.set_xlim(x_min, x_max)

    axes[-1].set_xlabel("Time (s)")
    axes[-1].set_xticks([])

fig.savefig(OUTPUT_PDF, bbox_inches="tight")
print(f"saved to {OUTPUT_PDF}")
