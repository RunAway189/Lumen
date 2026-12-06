"""Simple motion analysis on extracted frames: per-frame crop diffs, element x tracking, overshoot detection."""
from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import numpy as np
from PIL import Image


def load_gray(path: Path, box: tuple[int, int, int, int] | None = None) -> np.ndarray:
    im = Image.open(path).convert("L")
    if box:
        im = im.crop(box)
    return np.asarray(im, dtype=np.float32)


def load_rgb(path: Path, box: tuple[int, int, int, int] | None = None) -> np.ndarray:
    im = Image.open(path).convert("RGB")
    if box:
        im = im.crop(box)
    return np.asarray(im, dtype=np.float32)


def diff_series(frames: list[Path], box=None) -> list[float]:
    """Mean absolute luminance difference between consecutive frames (0..255); 0 for the first frame."""
    out, prev = [0.0], None
    for p in frames:
        cur = load_gray(p, box)
        if prev is not None:
            out.append(float(np.abs(cur - prev).mean()))
        prev = cur
    return out[: len(frames)]


def motion_segments(times: list[float], diffs: list[float], eps: float = 0.4, min_gap: float = 0.15):
    """(start, end) time spans where consecutive-frame diffs exceed eps (merged when closer than min_gap)."""
    segs = []
    for t, d in zip(times, diffs):
        if d > eps:
            if segs and t - segs[-1][1] <= min_gap:
                segs[-1][1] = t
            else:
                segs.append([t, t])
    return [tuple(s) for s in segs]


def white_mask(rgb: np.ndarray, level: float = 215, chroma: float = 40) -> np.ndarray:
    """Near-white, low-saturation pixels (UI text)."""
    mx, mn = rgb.max(axis=2), rgb.min(axis=2)
    return (mn >= level) & (mx - mn <= chroma)


def text_left_edge(path: Path, box, level: float = 215, min_px: int = 3) -> float | None:
    """Leftmost column (in full-frame x) in `box` holding at least `min_px` near-white pixels: a text label's x."""
    m = white_mask(load_rgb(path, box), level)
    cols = np.where(m.sum(axis=0) >= min_px)[0]
    return float(box[0] + cols[0]) if len(cols) else None


def text_extent(path: Path, box, level: float = 215, min_px: int = 3) -> tuple[float, float] | None:
    m = white_mask(load_rgb(path, box), level)
    cols = np.where(m.sum(axis=0) >= min_px)[0]
    return (float(box[0] + cols[0]), float(box[0] + cols[-1])) if len(cols) else None


def match_x(frames: list[Path], template_box, search_box, ref: Path | None = None) -> list[float]:
    """x of the best match (min mean abs diff) of a template, cut from `ref` (default: last frame) at
    `template_box`, inside the band `search_box` of each frame (same y range). Robust when text sits on art."""
    ref = ref or frames[-1]
    tpl = load_gray(ref, template_box)
    tw = tpl.shape[1]
    out = []
    for p in frames:
        band = load_gray(p, search_box)
        best, bx = None, 0
        for x in range(0, band.shape[1] - tw + 1):
            d = np.abs(band[:, x: x + tw] - tpl).mean()
            if best is None or d < best:
                best, bx = d, x
        out.append(float(search_box[0] + bx))
    return out


@dataclass
class Overshoot:
    start: float
    final: float
    peak_beyond: float  # px past the final position, in the direction of travel (>0 = overshoot)
    peak_time: float | None
    settle_time: float | None  # first time after which the value stays within tol of final

    def as_dict(self):
        return self.__dict__


def overshoot(times: list[float], xs: list[float | None], tol: float = 1.5, tail: int = 8) -> Overshoot:
    pts = [(t, x) for t, x in zip(times, xs) if x is not None]
    if len(pts) < 3:
        raise ValueError("not enough tracked frames")
    ts, vs = zip(*pts)
    vs = np.array(vs)
    final = float(np.median(vs[-tail:]))
    start = float(vs[0])
    sign = 1.0 if final >= start else -1.0
    beyond = sign * (vs - final)
    i = int(np.argmax(beyond))
    settle = None
    for k in range(len(vs)):
        if np.all(np.abs(vs[k:] - final) <= tol):
            settle = ts[k]
            break
    return Overshoot(start, final, float(max(0.0, beyond[i])), ts[i] if beyond[i] > tol else None, settle)
