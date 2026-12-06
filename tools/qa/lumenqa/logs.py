"""Logcat capture and crash / ANR / FATAL detection."""
from __future__ import annotations

import re
import subprocess
from pathlib import Path

from .device import LUMEN_PKG, Device

# (label, regex). Lines matching any of these are problems. Lumen-specific ones name the package.
PATTERNS = [
    ("fatal_exception", re.compile(r"FATAL EXCEPTION")),
    ("android_runtime", re.compile(r"AndroidRuntime: (Process|java\.|kotlin\.|Caused by)")),
    ("anr", re.compile(r"\bANR in\b|am_anr|Input dispatching timed out|Application Not Responding")),
    ("native_crash", re.compile(r"Fatal signal \d+|\*\*\* \*\*\* \*\*\*|tombstoned")),
    ("am_crash", re.compile(r"am_crash")),
    ("lumen_died", re.compile(rf"(am_proc_died|Process {re.escape(LUMEN_PKG)} \(pid \d+\) has died|WIN DEATH.*{re.escape(LUMEN_PKG)})")),
    ("a11y_unbound", re.compile(r"GameScreenService.*(unbind|died|disabled)", re.I)),
]
NOISE = re.compile(r"(am_proc_died.*(com\.google|com\.android\.(?!systemui)|android\.process))")


def scan(text: str, pkg_filter: str | None = None) -> list[dict]:
    """Every problem line. `pkg_filter` keeps crash/ANR lines that mention a package (others are kept too
    when they belong to a FATAL block, since the package line follows the FATAL header)."""
    hits = []
    for i, line in enumerate(text.splitlines()):
        if NOISE.search(line):
            continue
        for label, rx in PATTERNS:
            if rx.search(line):
                if label == "lumen_died" and LUMEN_PKG not in line:
                    break
                if pkg_filter and label in ("anr", "am_crash") and pkg_filter not in line:
                    break
                hits.append({"line_no": i + 1, "label": label, "line": line.strip()[:400]})
                break
    return hits


class LogCapture:
    """Streams `logcat -v threadtime` into a file for the length of a `with` block, then scans it.

    Does not clear the device buffer: it starts from the current device time (`-T`)."""

    def __init__(self, dev: Device, path: Path, buffers: str = "main,system,crash,events"):
        self.dev, self.path, self.buffers = dev, Path(path), buffers
        self.proc: subprocess.Popen | None = None
        self.hits: list[dict] = []

    def __enter__(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        since = self.dev.device_time()
        self._fh = open(self.path, "wb")
        self.proc = self.dev.popen("logcat", "-b", self.buffers, "-v", "threadtime", "-T", since, stdout=self._fh)
        return self

    def __exit__(self, *exc):
        if self.proc:
            self.proc.terminate()
            try:
                self.proc.wait(5)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self._fh.close()
        self.hits = scan(self.path.read_text(errors="replace"))
        return False

    def lumen_hits(self) -> list[dict]:
        text = self.path.read_text(errors="replace").splitlines()
        out = []
        for h in self.hits:
            ctx = "\n".join(text[h["line_no"] - 1: h["line_no"] + 3])
            if LUMEN_PKG in ctx or "lumen" in ctx.lower() or h["label"] in ("lumen_died", "a11y_unbound"):
                out.append(h)
        return out

    def warnings(self, tag_prefix: str = "Lumen") -> list[str]:
        rx = re.compile(rf" [WE] {tag_prefix}\w*\s*:")
        return [l for l in self.path.read_text(errors="replace").splitlines() if rx.search(l)]
