"""Frame pacing (dumpsys gfxinfo framestats), memory (dumpsys meminfo) and start time (am start -W)."""
from __future__ import annotations

import re
import statistics
import time

from .device import LUMEN_COMPONENT, LUMEN_PKG, Device

NS = 1e6  # ns -> ms


def parse_framestats(text: str) -> list[dict]:
    """Rows of every ---PROFILEDATA--- block (header + CSV). Values are ns timestamps."""
    rows, header = [], None
    in_block = False
    for line in text.splitlines():
        line = line.strip()
        if line == "---PROFILEDATA---":
            in_block = not in_block
            header = None
            continue
        if not in_block or not line:
            continue
        parts = [p for p in line.split(",") if p != ""]
        if header is None:
            header = parts
            continue
        try:
            vals = [int(p) for p in parts]
        except ValueError:
            continue
        rows.append(dict(zip(header, vals)))
    return rows


class FrameCollector:
    """Accumulates framestats rows (deduplicated by IntendedVsync). gfxinfo keeps only ~120 frames, so poll it
    (e.g. with media.Poller) while the scenario runs."""

    def __init__(self, dev: Device, pkg: str = LUMEN_PKG):
        self.dev, self.pkg = dev, pkg
        self.rows: dict[int, dict] = {}

    def reset(self) -> None:
        self.dev.shell(f"dumpsys gfxinfo {self.pkg} reset")
        self.rows.clear()

    def poll(self) -> None:
        for r in parse_framestats(self.dev.shell(f"dumpsys gfxinfo {self.pkg} framestats", timeout=30)):
            if r.get("IntendedVsync"):
                self.rows[r["IntendedVsync"]] = r

    def summary(self, refresh_hz: float = 120.0) -> dict:
        return summarize(list(self.rows.values()), refresh_hz)


def _pct(vals: list[float], p: float) -> float:
    if not vals:
        return float("nan")
    s = sorted(vals)
    k = min(len(s) - 1, max(0, round(p / 100 * (len(s) - 1))))
    return s[k]


def summarize(rows: list[dict], refresh_hz: float = 120.0) -> dict:
    """Per-frame:
       cpu_ms     = SwapBuffersCompleted (or SwapBuffers) - HandleInputStart: UI thread start to the RenderThread's
                    swap, close to Macrobenchmark's frameDurationCpuMs
       gpu_ms     = GpuCompleted - SwapBuffers
       total_ms   = FrameCompleted - IntendedVsync (input to GPU done)
       overrun_ms = FrameCompleted - FrameDeadline (>0 = missed its deadline; Macrobenchmark's frameOverrunMs)
       Rows with Flags != 0 (first frame after a window change, etc.) are left out."""
    # incomplete rows (the newest frames) carry a stale FrameCompleted; the header's FrameStartTime/FrameInterval
    # labels are swapped on this Android 15 build, so neither is used
    good = [r for r in rows if r.get("Flags", 0) == 0 and r.get("FrameCompleted", 0) > r.get("IntendedVsync", 0)]
    good.sort(key=lambda r: r["IntendedVsync"])
    cpu = [((r.get("SwapBuffersCompleted") or r["SwapBuffers"]) - r["HandleInputStart"]) / NS for r in good
           if r.get("SwapBuffers") and r.get("HandleInputStart")]
    gpu = [(r["GpuCompleted"] - r["SwapBuffers"]) / NS for r in good if r.get("GpuCompleted", 0) > r.get("SwapBuffers", 0) > 0]
    total = [(r["FrameCompleted"] - r["IntendedVsync"]) / NS for r in good]
    overrun = [(r["FrameCompleted"] - r["FrameDeadline"]) / NS for r in good if r.get("FrameDeadline")]
    # the display switches between 60 and 120 Hz by itself, so the frame budget is the median vsync gap while animating
    starts0 = [r["IntendedVsync"] / NS for r in good]
    gaps0 = sorted(b - a for a, b in zip(starts0, starts0[1:]) if 0 < b - a < 100)
    budget = gaps0[len(gaps0) // 2] if gaps0 else 1000.0 / refresh_hz
    out = {"frames": len(good), "budget_ms": round(budget, 2), "reported_refresh_hz": refresh_hz}
    for name, vals in (("cpu_ms", cpu), ("gpu_ms", gpu), ("total_ms", total), ("overrun_ms", overrun)):
        out[name] = {f"p{p}": round(_pct(vals, p), 2) for p in (50, 90, 95, 99)} | {"max": round(max(vals), 2) if vals else None}
    out["cpu_over_budget"] = sum(1 for v in cpu if v > budget)
    out["missed_deadline"] = sum(1 for v in overrun if v > 0)
    out["missed_deadline_pct"] = round(100 * out["missed_deadline"] / len(overrun), 1) if overrun else None
    # gaps between consecutive presented frames while animating (frame pacing)
    starts = [r["IntendedVsync"] / NS for r in good]
    gaps = [b - a for a, b in zip(starts, starts[1:]) if b - a < 100]
    out["vsync_gap_ms"] = {f"p{p}": round(_pct(gaps, p), 2) for p in (50, 90, 99)} if gaps else {}
    return out


def gfx_summary_text(dev: Device, pkg: str = LUMEN_PKG) -> dict:
    """The aggregate lines of `dumpsys gfxinfo <pkg>` (janky frames, percentiles) since the last reset."""
    t = dev.shell(f"dumpsys gfxinfo {pkg}")
    keys = ["Total frames rendered", "Janky frames", "50th percentile", "90th percentile", "95th percentile",
            "99th percentile", "Number Missed Vsync", "Number High input latency", "Number Slow UI thread",
            "Number Slow bitmap uploads", "Number Slow issue draw commands", "Number Frame deadline missed"]
    out = {}
    for k in keys:
        m = re.search(rf"{re.escape(k)}: ([^\n]+)", t)
        if m:
            out[k] = m.group(1).strip()
    return out


def meminfo(dev: Device, pkg: str = LUMEN_PKG) -> dict:
    t = dev.shell(f"dumpsys meminfo {pkg}")
    out = {}
    for k, rx in {
        "total_pss_kb": r"TOTAL PSS:\s+(\d+)", "total_rss_kb": r"TOTAL RSS:\s+(\d+)",
        "java_heap_kb": r"Java Heap:\s+(\d+)", "native_heap_kb": r"Native Heap:\s+(\d+)",
        "graphics_kb": r"Graphics:\s+(\d+)", "code_kb": r"Code:\s+(\d+)", "views": r"Views:\s+(\d+)",
        "activities": r"Activities:\s+(\d+)",
    }.items():
        m = re.search(rx, t)
        if m:
            out[k] = int(m.group(1))
    if "total_pss_kb" not in out:  # older layout: "TOTAL  <pss> ..."
        m = re.search(r"^\s+TOTAL\s+(\d+)", t, re.M)
        if m:
            out["total_pss_kb"] = int(m.group(1))
    return out


def start_time(dev: Device, component: str = LUMEN_COMPONENT) -> dict:
    """One `am start -W` (LaunchState COLD/WARM/HOT, TotalTime, WaitTime in ms). Lumen is never force-stopped:
    to get a WARM/HOT start, put another task in front first (see scenarios.start_times)."""
    out = dev.shell(f"am start -W -n {component}", timeout=60)
    res = {k: v for k, v in re.findall(r"(\w+): (\S+)", out)}
    return {"LaunchState": res.get("LaunchState"), "TotalTime": int(res.get("TotalTime", -1)),
            "WaitTime": int(res.get("WaitTime", -1)), "raw": out.strip()}


def stats(vals: list[float]) -> dict:
    if not vals:
        return {}
    return {"n": len(vals), "min": min(vals), "median": statistics.median(vals), "max": max(vals),
            "mean": round(statistics.mean(vals), 1), "sd": round(statistics.pstdev(vals), 1)}
