"""Screenshots, screen recordings, frame extraction and contact sheets (ffmpeg/ffprobe + Pillow)."""
from __future__ import annotations

import io
import json
import shutil
import subprocess
import threading
import time
from pathlib import Path

from PIL import Image

from .device import Device


def _ff(name: str) -> str:
    return shutil.which(name) or name


def screenshot(dev: Device, path: Path, width: int | None = 960, keep_png: bool = False, quality: int = 88) -> Path:
    """Full-resolution capture through `exec-out screencap -p`; saved as JPEG `width` wide (None = full 1920).

    With keep_png the lossless full-size PNG is written next to it (for 1:1 sharpness checks)."""
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    png = dev.exec_out("screencap -p", timeout=30)
    img = Image.open(io.BytesIO(png)).convert("RGB")
    if keep_png:
        img.save(path.with_suffix(".png"))
    if width and img.width != width:
        img = img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)
    out = path.with_suffix(".jpg")
    img.save(out, quality=quality)
    return out


def grab(dev: Device) -> Image.Image:
    """Full-size screenshot as an image, without saving."""
    return Image.open(io.BytesIO(dev.exec_out("screencap -p", timeout=30))).convert("RGB")


class ScreenRecord:
    """`screenrecord` on the device for the `with` block (or `seconds`), then pulled and removed from the device.

        with ScreenRecord(dev, out / "rec.mp4", size="1920x1080"):
            dev.burst(["RIGHT", "RIGHT"], gap=0.4)
    """

    def __init__(self, dev: Device, local: Path, seconds: int = 30, size: str = "1280x720", bitrate: int = 12_000_000):
        self.dev, self.local, self.seconds, self.size, self.bitrate = dev, Path(local), seconds, size, bitrate
        self.remote = f"/sdcard/Download/qa_{int(time.time())}.mp4"
        self.proc: subprocess.Popen | None = None

    def __enter__(self):
        self.local.parent.mkdir(parents=True, exist_ok=True)
        self.proc = self.dev.popen("shell", f"screenrecord --size {self.size} --bit-rate {self.bitrate} "
                                            f"--time-limit {self.seconds} {self.remote}")
        time.sleep(1.2)  # the encoder needs a moment before the first frame
        return self

    def __exit__(self, *exc):
        time.sleep(0.6)
        # Ctrl-C equivalent: SIGINT lets screenrecord finalise the mp4 (moov atom).
        self.dev.shell("pkill -2 screenrecord")
        try:
            self.proc.wait(15)
        except subprocess.TimeoutExpired:
            self.proc.kill()
        time.sleep(0.8)
        self.dev.adb("pull", self.remote, str(self.local), timeout=120)
        self.dev.shell(f"rm -f {self.remote}")
        return False


def frame_times(video: Path) -> list[float]:
    """Presentation time of every frame (screenrecord is variable-rate: a frame only when the screen changes)."""
    out = subprocess.run([_ff("ffprobe"), "-v", "error", "-select_streams", "v:0", "-show_entries",
                          "frame=pts_time", "-of", "json", str(video)], capture_output=True, text=True).stdout
    return [float(f["pts_time"]) for f in json.loads(out).get("frames", []) if "pts_time" in f]


def extract_frames(video: Path, out_dir: Path, width: int | None = None, crop: str | None = None,
                   start: float | None = None, end: float | None = None) -> list[tuple[float, Path]]:
    """Every frame as PNG (no resampling to a fixed rate), with its timestamp. crop = 'w:h:x:y' in video pixels."""
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    for old in out_dir.glob("f_*.png"):
        old.unlink()
    vf = []
    if start is not None or end is not None:
        vf.append("trim=" + ":".join(f"{k}={v}" for k, v in (("start", start), ("end", end)) if v is not None))
    vf.append("settb=1/30,setpts=N")  # one frame per 1/30 s tick, so the image2 muxer keeps every frame; real times come from ffprobe
    if crop:
        vf.append(f"crop={crop}")
    if width:
        vf.append(f"scale={width}:-1")
    cmd = [_ff("ffmpeg"), "-loglevel", "error", "-y", "-i", str(video), "-fps_mode", "passthrough", "-enc_time_base", "1/30",
           "-vf", ",".join(vf), str(out_dir / "f_%05d.png")]
    subprocess.run(cmd, check=True)
    times = [t for t in frame_times(video)
             if (start is None or t >= start - 1e-6) and (end is None or t < end - 1e-6)]
    files = sorted(out_dir.glob("f_*.png"))
    return list(zip(times[: len(files)], files))


def contact_sheet(images: list[Path], out: Path, cols: int = 6, width: int = 320, labels: list[str] | None = None) -> Path:
    """A grid of thumbnails with optional labels (frame number / time)."""
    from PIL import ImageDraw

    thumbs = []
    for p in images:
        im = Image.open(p).convert("RGB")
        thumbs.append(im.resize((width, round(im.height * width / im.width)), Image.LANCZOS))
    if not thumbs:
        raise ValueError("no images")
    h = thumbs[0].height
    rows = (len(thumbs) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * width, rows * h), "black")
    d = ImageDraw.Draw(sheet)
    for i, t in enumerate(thumbs):
        x, y = (i % cols) * width, (i // cols) * h
        sheet.paste(t, (x, y))
        if labels:
            d.rectangle([x, y, x + 110, y + 16], fill="black")
            d.text((x + 3, y + 2), labels[i], fill="yellow")
    out = Path(out)
    out.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out, quality=85)
    return out


class Poller(threading.Thread):
    """Calls fn() every `interval` s in the background until stop() (e.g. gfxinfo framestats during a scenario)."""

    def __init__(self, fn, interval: float = 0.8):
        super().__init__(daemon=True)
        self.fn, self.interval, self._stop_evt = fn, interval, threading.Event()

    def run(self):
        while not self._stop_evt.is_set():
            try:
                self.fn()
            except Exception as e:  # keep polling; report at the end
                print("poller:", e)
            self._stop_evt.wait(self.interval)

    def stop(self):
        self._stop_evt.set()
        self.join(10)
