#!/usr/bin/env python3
"""
plot_results.py — reads results/concurrency/experiment_{A,B,C}.csv written by Main.java and
draws the figures into results/concurrency/.

  exp_a.png   Experiment A: execution time and speedup vs transactions per block
  exp_b.png   Experiment B: speedup vs threads (error bars = IQR error bars)
  exp_c.png   Experiment C: speedup, aborts and BG critical path vs conflict %

Usage:  python3 plot_results.py
"""
import csv
import math
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

RES = OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "results", "concurrency")
os.makedirs(OUT, exist_ok=True)

# Colour = role (fixed order, colour-blind-checked categorical palette)
C_SER_MINER = "#2a78d6"   # serial miner         (blue)
C_CON_MINER = "#eb6834"   # concurrent miner     (orange)
C_SER_VAL   = "#1baf7a"   # serial validator     (aqua)
C_CON_VAL   = "#4a3aa7"   # concurrent validator (violet)
INK, MUTED, GRID = "#0b0b0b", "#52514e", "#e4e3df"

plt.rcParams.update({
    "font.family": "DejaVu Sans", "font.size": 10.5,
    "axes.edgecolor": MUTED, "axes.labelcolor": INK, "axes.titlesize": 11.5,
    "axes.titleweight": "bold", "axes.spines.top": False, "axes.spines.right": False,
    "xtick.color": MUTED, "ytick.color": MUTED, "axes.grid": True,
    "grid.color": GRID, "grid.linewidth": 0.8, "legend.frameon": False,
    "figure.dpi": 150, "savefig.dpi": 220, "savefig.bbox": "tight",
    "lines.linewidth": 2, "lines.markersize": 6.5,
})


def load(name):
    with open(os.path.join(RES, name)) as f:
        rows = list(csv.DictReader(f))
    for r in rows:
        for k, v in r.items():
            try:
                r[k] = float(v)
            except ValueError:
                pass
        # speedups from the millisecond columns (the CSV's speedup columns are rounded to 3 decimals,
        # which can flip the second decimal, e.g. 2.2552 is stored as 2.255)
        r["minerSpeedup"] = r["serialMinerMs"] / r["concMinerMs"]
        r["validatorSpeedup"] = r["serialValidatorMs"] / r["concValidatorMs"]
    return rows


def ratio_sd(a, sa, b, sb):
    """s.d. of a/b by first-order error propagation."""
    return (a / b) * math.sqrt((sa / a) ** 2 + (sb / b) ** 2)


def label_pair(ax, xs, top, bottom, dx=0):
    """Label two series without collisions: the higher value above, the lower below."""
    for x, a, b in zip(xs, top, bottom):
        hi, lo = (a, b) if a >= b else (b, a)
        ax.annotate(f"{hi:.2f}×", (x, hi), xytext=(dx, 9), textcoords="offset points",
                    ha="left" if dx else "center", fontsize=8.5, color=INK)
        ax.annotate(f"{lo:.2f}×", (x, lo), xytext=(dx, -15), textcoords="offset points",
                    ha="left" if dx else "center", fontsize=8.5, color=INK)


def errs(rows):
    me = [ratio_sd(r["serialMinerMs"], r["serialMinerIqr"], r["concMinerMs"], r["concMinerIqr"]) for r in rows]
    ve = [ratio_sd(r["serialValidatorMs"], r["serialValidatorIqr"], r["concValidatorMs"], r["concValidatorIqr"]) for r in rows]
    return me, ve


A, B, C = load("experiment_A.csv"), load("experiment_B.csv"), load("experiment_C.csv")
threadsAC = int(A[0]["threads"])

# --------------------------------------------------------------------------- #
#  Experiment A                                                                #
# --------------------------------------------------------------------------- #
n = [r["param"] for r in A]
fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(11, 4.2))
series = [("serialMinerMs", "Serial miner", C_SER_MINER, "o"),
          ("serialValidatorMs", "Serial validator", C_SER_VAL, "s"),
          ("concMinerMs", f"Concurrent miner ({threadsAC} thr)", C_CON_MINER, "o"),
          ("concValidatorMs", f"Concurrent validator ({threadsAC} thr)", C_CON_VAL, "s")]
for key, lab, col, m in series:
    ax1.plot(n, [r[key] for r in A], marker=m, color=col, label=lab,
             markeredgecolor="white", markeredgewidth=1.2)
ax1.set_xlabel("Transactions per block")
ax1.set_ylabel("Execution time (ms)")
ax1.set_title("(a) Execution time")
ax1.set_xticks(n)
ax1.set_ylim(bottom=0)
ax1.legend(loc="upper left", fontsize=9)

meA, veA = errs(A)
ax2.errorbar(n, [r["minerSpeedup"] for r in A], capsize=3, marker="o", color=C_CON_MINER, label="Miner speedup",
         markeredgecolor="white", markeredgewidth=1.2)
ax2.errorbar(n, [r["validatorSpeedup"] for r in A], capsize=3, marker="s", color=C_CON_VAL, label="Validator speedup",
         markeredgecolor="white", markeredgewidth=1.2)
ax2.axhline(1, color=MUTED, lw=1, ls=":")
label_pair(ax2, n, [r["minerSpeedup"] for r in A], [r["validatorSpeedup"] for r in A], dx=6)
ax2.set_xlabel("Transactions per block")
ax2.set_ylabel("Speedup over serial (×)")
ax2.set_title("(b) Speedup (serial / concurrent)")
ax2.set_xticks(n)
ax2.set_ylim(0, 7.5)
ax2.legend(loc="lower right", fontsize=9)
fig.suptitle(f"Experiment A — vary block size (conflict = 25%, threads = {threadsAC}, median of {int(A[0]['runs'])} runs)",
             fontsize=12, fontweight="bold", y=1.02)
fig.savefig(os.path.join(OUT, "exp_a.png"))
plt.close(fig)

# --------------------------------------------------------------------------- #
#  Experiment B                                                                #
# --------------------------------------------------------------------------- #
t = [r["param"] for r in B]
fig, ax = plt.subplots(figsize=(7.2, 4.4))
ms = [r["minerSpeedup"] for r in B]
vs = [r["validatorSpeedup"] for r in B]
me = [ratio_sd(r["serialMinerMs"], r["serialMinerIqr"], r["concMinerMs"], r["concMinerIqr"]) for r in B]
ve = [ratio_sd(r["serialValidatorMs"], r["serialValidatorIqr"], r["concValidatorMs"], r["concValidatorIqr"]) for r in B]
ax.plot(t, [min(x, 8) for x in t], color=MUTED, lw=1, ls="--", label="Ideal (linear, capped at 8 cores)")
ax.errorbar(t, ms, marker="o", color=C_CON_MINER, capsize=3, label="Concurrent miner",
            markeredgecolor="white", markeredgewidth=1.2)
ax.errorbar(t, vs, marker="s", color=C_CON_VAL, capsize=3, label="Concurrent validator",
            markeredgecolor="white", markeredgewidth=1.2)
label_pair(ax, t, ms, vs, dx=6)
ax.axhline(1, color=MUTED, lw=1, ls=":")
ax.set_xscale("log", base=2)
ax.set_xticks(t)
ax.set_xticklabels([str(int(x)) for x in t])
ax.set_xlabel("Threads (1 = sequential baseline)")
ax.set_ylabel("Speedup over serial (×)")
ax.set_ylim(0, 8.5)
ax.legend(loc="upper left", fontsize=9)
ax.set_title(f"Experiment B — vary threads\n(N = 100, conflict = 25%, median of {int(B[0]['runs'])} runs)")
fig.savefig(os.path.join(OUT, "exp_b.png"))
plt.close(fig)

# --------------------------------------------------------------------------- #
#  Experiment C                                                                #
# --------------------------------------------------------------------------- #
c = [r["param"] for r in C]
fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(11, 4.2))
meC, veC = errs(C)
ax1.errorbar(c, [r["minerSpeedup"] for r in C], capsize=3, marker="o", color=C_CON_MINER, label="Concurrent miner",
         markeredgecolor="white", markeredgewidth=1.2)
ax1.errorbar(c, [r["validatorSpeedup"] for r in C], capsize=3, marker="s", color=C_CON_VAL, label="Concurrent validator",
         markeredgecolor="white", markeredgewidth=1.2)
label_pair(ax1, c, [r["minerSpeedup"] for r in C], [r["validatorSpeedup"] for r in C], dx=6)
ax1.axhline(1, color=MUTED, lw=1, ls=":")
ax1.set_xticks(c)
ax1.set_xlabel("Conflict % (transactions sharing state)")
ax1.set_ylabel("Speedup over serial (×)")
ax1.set_ylim(0, 7.5)
ax1.set_xlim(5, 100)
ax1.set_title("(a) Speedup")
ax1.legend(loc="lower left", fontsize=9)

ax2.plot(c, [r["avgAborts"] for r in C], marker="o", color=C_CON_MINER, label="Miner aborts (mean / block)",
         markeredgecolor="white", markeredgewidth=1.2)
ax2.plot(c, [r["criticalPath"] for r in C], marker="s", color=C_CON_VAL, label="BG critical path (tx)",
         markeredgecolor="white", markeredgewidth=1.2)
ax2.set_xticks(c)
ax2.set_xlabel("Conflict % (transactions sharing state)")
ax2.set_ylabel("Transactions")
ax2.set_ylim(bottom=0)
ax2.set_title("(b) Aborts and longest dependency chain")
ax2.legend(loc="upper left", fontsize=9)
fig.suptitle(f"Experiment C — vary conflict % (N = 100, threads = {threadsAC}, median of {int(C[0]['runs'])} runs)",
             fontsize=12, fontweight="bold", y=1.02)
fig.savefig(os.path.join(OUT, "exp_c.png"))
plt.close(fig)

print("Wrote results/concurrency/exp_a.png, exp_b.png, exp_c.png")
