#!/usr/bin/env python
"""Lumen device QA command line. Run `python tools/qa/qa.py -h` (or `tools/qa/qa -h`) for the commands.

Output goes to $LUMEN_QA_OUT (default tools/qa/out/, gitignored)."""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from lumenqa import media, motion, perf, visual  # noqa: E402
from lumenqa.device import LUMEN_PKG, Device  # noqa: E402
from lumenqa.logs import LogCapture, scan  # noqa: E402

OUT = Path(os.environ.get("LUMEN_QA_OUT") or Path(__file__).resolve().parent / "out")


def out_path(*parts: str) -> Path:
    p = OUT.joinpath(*parts)
    p.parent.mkdir(parents=True, exist_ok=True)
    return p


def cmd_check(d: Device, a):
    info = d.check()
    print(json.dumps(info, indent=1))
    bad = []
    if info["screen_off_timeout"] != "60000":
        bad.append("screen_off_timeout is not 60000")
    if not info["accessibility_ok"]:
        bad.append("Lumen accessibility service missing (restore: qa.py restore-a11y)")
    if info["battery_level"] and int(info["battery_level"]) < 20 and info["battery_ac"] != "true":
        bad.append("battery below 20 % on battery power: stop")
    for b in bad:
        print("WARNING:", b)
    return 1 if bad else 0


def cmd_launch(d: Device, a):
    d.wake()
    print(json.dumps(d.launch_lumen()))


def cmd_key(d: Device, a):
    d.wake()
    if a.burst:
        d.burst(a.keys, gap=a.delay)
    else:
        d.keys(a.keys, delay=a.delay)


def cmd_hold(d: Device, a):
    d.wake()
    d.hold(a.key, a.seconds)


def cmd_hat(d: Device, a):
    d.wake()
    for _ in range(a.times):
        d.hat(a.direction, a.seconds)
        time.sleep(a.gap)


def cmd_home(d: Device, a):
    d.home(a.times)


def cmd_guide(d: Device, a):
    if a.raw:
        d.press_raw("GUIDE")
    else:
        d.key("GUIDE")


def cmd_wake(d: Device, a):
    d.shell("input keyevent KEYCODE_WAKEUP")


def cmd_sleep(d: Device, a):
    d.sleep_screen()


def cmd_shot(d: Device, a):
    p = media.screenshot(d, out_path("shots", a.name), width=None if a.full else 960, keep_png=a.png)
    print(p)


def cmd_record(d: Device, a):
    local = out_path("rec", a.name + ".mp4")
    with media.ScreenRecord(d, local, seconds=a.seconds + 5, size=a.size):
        if a.keys:
            d.burst(a.keys, gap=a.gap)
        time.sleep(a.seconds)
    print(local)


def cmd_frames(d: Device | None, a):
    fr = media.extract_frames(Path(a.video), Path(a.out), width=a.width, crop=a.crop, start=a.start, end=a.end)
    ts, ps = [t for t, _ in fr], [p for _, p in fr]
    diffs = motion.diff_series(ps)
    (Path(a.out) / "frames.json").write_text(json.dumps([{"t": t, "file": str(p), "diff": dd} for t, p, dd in zip(ts, ps, diffs)], indent=0))
    print(f"{len(fr)} frames -> {a.out}; motion segments:", [(round(s, 3), round(e, 3)) for s, e in motion.motion_segments(ts, diffs)])
    if a.sheet:
        step = max(1, len(ps) // 48)
        media.contact_sheet(ps[::step], Path(a.out) / "sheet.jpg", labels=[f"{t:.3f}" for t in ts[::step]])
        print(Path(a.out) / "sheet.jpg")


def cmd_logcat(d: Device, a):
    path = out_path("logs", f"logcat-{time.strftime('%H%M%S')}.txt")
    with LogCapture(d, path) as cap:
        print(f"capturing to {path} for {a.seconds}s ...")
        time.sleep(a.seconds)
    print(json.dumps(cap.hits, indent=1) if cap.hits else "no crash/ANR/FATAL lines")


def cmd_scan(d: Device | None, a):
    hits = scan(Path(a.file).read_text(errors="replace"))
    print(json.dumps(hits, indent=1) if hits else "no crash/ANR/FATAL lines")


def cmd_gfx(d: Device, a):
    fc = perf.FrameCollector(d)
    if a.reset:
        fc.reset()
    fc.poll()
    print(json.dumps({"framestats": fc.summary(float(d.refresh_rate())), "gfxinfo": perf.gfx_summary_text(d)}, indent=1))


def cmd_mem(d: Device, a):
    print(json.dumps(perf.meminfo(d, a.pkg), indent=1))


def cmd_starttime(d: Device, a):
    print(json.dumps(perf.start_time(d), indent=1))


def cmd_restore_a11y(d: Device, a):
    d.restore_accessibility()
    print("accessibility ok:", d.accessibility_ok())


def cmd_baseline(d: Device, a):
    img = media.grab(d)
    print(visual.save_baseline(img, a.name, Path(a.dir) if a.dir else visual.BASELINES))


def cmd_compare(d: Device | None, a):
    res = visual.compare_dirs(Path(a.current), Path(a.baselines) if a.baselines else visual.BASELINES,
                              Path(a.out) if a.out else OUT / "compare", a.fail)
    for r in res:
        if r.get("missing"):
            print(f"{r['screen']:<34} MISSING")
        else:
            print(f"{r['screen']:<34} {r['status']:<4} mean {r['mean_diff']:6.2f}  changed {r['changed_pct']:6.2f}%  ssim {r['ssim']:.4f}")
    (Path(a.out) if a.out else OUT / "compare").mkdir(parents=True, exist_ok=True)
    ((Path(a.out) if a.out else OUT / "compare") / "report.json").write_text(json.dumps(res, indent=1))
    return 1 if any(r.get("status") == "FAIL" for r in res) else 0


def cmd_steps(d: Device, a):
    """Labelled step-through: 'label:item,item;label:item' (physical_burst items: R2, L1, A, H:RIGHT, K:LEFT,
    sleep:1.5 ...), one screenshot after each step, all on one contact sheet."""
    from PIL import ImageDraw
    d.wake()
    shots = []
    for st in a.spec.split(";"):
        label, _, items = st.partition(":")
        if items:
            d.physical_burst(items.split(","), gap=0.25)
        time.sleep(a.wait)
        shots.append((label, media.grab(d).resize((640, 360))))
    from PIL import Image
    cols = 3
    sheet = Image.new("RGB", (640 * cols, 360 * ((len(shots) + cols - 1) // cols)))
    dr = ImageDraw.Draw(sheet)
    for k, (lab, im) in enumerate(shots):
        x, y = (k % cols) * 640, (k // cols) * 360
        sheet.paste(im, (x, y))
        dr.rectangle([x, y + 330, x + 300, y + 360], fill="black")
        dr.text((x + 4, y + 336), f"{k}: {lab}", fill="yellow")
    out = out_path("steps", a.name + ".jpg")
    sheet.save(out, quality=85)
    print(out)


def cmd_scenario(d: Device, a):
    from lumenqa import scenarios
    return scenarios.run(d, a.name, OUT, a.args)


def cmd_screens(d: Device, a):
    from lumenqa import screens
    return screens.capture(d, a.dest or str(OUT / "screens"), a.only, baseline=a.baseline)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("-s", "--serial", help="adb serial (default $LUMEN_QA_SERIAL, $ANDROID_SERIAL or tools/qa/serial.txt)")
    p.add_argument("-v", "--verbose", action="store_true")
    sp = p.add_subparsers(dest="cmd", required=True)
    sp.add_parser("check", help="connection, screen timeout, accessibility service, battery").set_defaults(fn=cmd_check)
    sp.add_parser("launch", help="am start -W Lumen").set_defaults(fn=cmd_launch)
    k = sp.add_parser("key", help="controller keys: A B X Y L1 R1 L2 R2 L3 R3 START SELECT GUIDE UP DOWN LEFT RIGHT BACK")
    k.add_argument("keys", nargs="+"); k.add_argument("--delay", type=float, default=0.35)
    k.add_argument("--burst", action="store_true", help="one adb call, --delay seconds apart on the device")
    k.set_defaults(fn=cmd_key)
    h = sp.add_parser("hold", help="real held key on the controller node"); h.add_argument("key"); h.add_argument("seconds", type=float); h.set_defaults(fn=cmd_hold)
    h = sp.add_parser("hat", help="D-pad via the hat axis"); h.add_argument("direction"); h.add_argument("--times", type=int, default=1)
    h.add_argument("--seconds", type=float, default=0.08); h.add_argument("--gap", type=float, default=0.3); h.set_defaults(fn=cmd_hat)
    h = sp.add_parser("home", help="real controller Home (KEY_HOME via sendevent)"); h.add_argument("times", type=int, nargs="?", default=1); h.set_defaults(fn=cmd_home)
    h = sp.add_parser("guide", help="Guide button (KEYCODE_BUTTON_MODE); --raw = BTN_MODE via sendevent"); h.add_argument("--raw", action="store_true"); h.set_defaults(fn=cmd_guide)
    sp.add_parser("wake").set_defaults(fn=cmd_wake)
    sp.add_parser("sleep").set_defaults(fn=cmd_sleep)
    s = sp.add_parser("shot", help="screenshot (960 wide JPEG; --full 1920; --png lossless too)")
    s.add_argument("name"); s.add_argument("--full", action="store_true"); s.add_argument("--png", action="store_true"); s.set_defaults(fn=cmd_shot)
    r = sp.add_parser("record", help="screenrecord while sending keys"); r.add_argument("name"); r.add_argument("--seconds", type=int, default=5)
    r.add_argument("--size", default="1920x1080"); r.add_argument("--keys", nargs="*"); r.add_argument("--gap", type=float, default=0.5); r.set_defaults(fn=cmd_record)
    f = sp.add_parser("frames", help="extract every frame of a video (+ motion segments, contact sheet)")
    f.add_argument("video"); f.add_argument("out"); f.add_argument("--crop", help="w:h:x:y"); f.add_argument("--width", type=int)
    f.add_argument("--start", type=float); f.add_argument("--end", type=float); f.add_argument("--sheet", action="store_true"); f.set_defaults(fn=cmd_frames, offline=True)
    l = sp.add_parser("logcat", help="capture logcat for N seconds and scan for crashes/ANRs"); l.add_argument("seconds", type=int); l.set_defaults(fn=cmd_logcat)
    l = sp.add_parser("scan", help="scan a saved logcat file"); l.add_argument("file"); l.set_defaults(fn=cmd_scan, offline=True)
    g = sp.add_parser("gfx", help="gfxinfo framestats summary"); g.add_argument("--reset", action="store_true"); g.set_defaults(fn=cmd_gfx)
    m = sp.add_parser("mem", help="dumpsys meminfo summary"); m.add_argument("--pkg", default=LUMEN_PKG); m.set_defaults(fn=cmd_mem)
    sp.add_parser("starttime", help="am start -W timing").set_defaults(fn=cmd_starttime)
    sp.add_parser("restore-a11y", help="re-enable Lumen's accessibility service (after a force-stop)").set_defaults(fn=cmd_restore_a11y)
    b = sp.add_parser("baseline", help="save the current screen as a named baseline"); b.add_argument("name"); b.add_argument("--dir"); b.set_defaults(fn=cmd_baseline)
    c = sp.add_parser("compare", help="compare a capture dir against the baselines"); c.add_argument("current")
    c.add_argument("--baselines"); c.add_argument("--out"); c.add_argument("--fail", type=float, default=8.0); c.set_defaults(fn=cmd_compare, offline=True)
    st = sp.add_parser("steps", help="labelled step-through with one contact sheet: 'R2:R2;right:H:RIGHT;wait:sleep:2'")
    st.add_argument("name"); st.add_argument("spec"); st.add_argument("--wait", type=float, default=1.0); st.set_defaults(fn=cmd_steps)
    sc = sp.add_parser("scenario", help="run a stress/measurement scenario (see lumenqa/scenarios.py)"); sc.add_argument("name"); sc.add_argument("args", nargs="*"); sc.set_defaults(fn=cmd_scenario)
    sc = sp.add_parser("screens", help="walk every major screen and capture it (--baseline writes docs/qa/baselines)")
    sc.add_argument("--dest"); sc.add_argument("--only", nargs="*"); sc.add_argument("--baseline", action="store_true"); sc.set_defaults(fn=cmd_screens)
    a = p.parse_args(argv)
    d = None if getattr(a, "offline", False) else Device(serial=a.serial) if a.serial else Device()
    if d:
        d.verbose = a.verbose
    return a.fn(d, a) or 0


if __name__ == "__main__":
    sys.exit(main())
