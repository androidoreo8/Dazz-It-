#!/usr/bin/env python3
"""Walks through the app on an emulator, saves screenshots and fails on a crash or freeze."""
import argparse
import pathlib
import re
import subprocess
import sys
import time

import uiautomator2 as u2

APP = "com.aistudio.dazzit.kxmpzq"
PLAYERS = ["Default", "Dazzle", "Flow", "Cassette Tape", "Vinyl Turntable", "CD Player", "CD Tray", "Spectrum"]
SCAN = "Scan All Storage"
CRASH = re.compile(r"FATAL EXCEPTION|ANR in " + re.escape(APP) + r"|Fatal signal")

ap = argparse.ArgumentParser()
for name in ("apk", "songs", "size", "density", "steps", "out"):
    ap.add_argument("--" + name, required=True)
args = ap.parse_args()
out = pathlib.Path(args.out)
out.mkdir(parents=True, exist_ok=True)
problems = []


def adb(*cmd, check=False, timeout=180):
    p = subprocess.run(["adb", *cmd], capture_output=True, text=True, errors="replace", timeout=timeout)
    if check and p.returncode:
        sys.exit(f"adb {' '.join(cmd)}: {p.stdout}{p.stderr}")
    return p.stdout


def shell(cmd):
    return adb("shell", cmd)


def problem(text):
    print("PROBLEM:", text, flush=True)
    problems.append(text)


apk = next(p for p in sorted(pathlib.Path(args.apk).rglob("*.apk")) if "compact" in p.name or "debug" in p.name)
print("installing", apk, flush=True)
print(adb("install", "-r", "-g", str(apk), check=True, timeout=600))
shell("mkdir -p /sdcard/Music")
for song in sorted(pathlib.Path(args.songs).iterdir()):
    adb("push", str(song), "/sdcard/Music/", check=True)
    shell(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file:///sdcard/Music/{song.name.replace(' ', '%20')}'")
shell("content call --uri content://media --method scan_volume --arg external_primary")
shell(f"wm size {args.size}; wm density {args.density}; settings put system accelerometer_rotation 0")
shell("logcat -c")
d = u2.connect()
d.settings["wait_timeout"] = 3
d.jsonrpc.setConfigurator({"waitForIdleTimeout": 0, "waitForSelectorTimeout": 0})
count = 0


def shot(name, tree=True):
    global count
    count += 1
    base = out / f"{count:02d}-{re.sub(r'[^a-z0-9]+', '-', name.lower())}"
    d.screenshot(str(base) + ".png")
    if tree:
        nodes = re.findall(r'(?:text|content-desc)="([^"]+)"', d.dump_hierarchy())
        pathlib.Path(str(base) + ".txt").write_text("\n".join(dict.fromkeys(nodes)), encoding="utf-8")


def find(label):
    for how in ({"text": label}, {"description": label}, {"descriptionStartsWith": label}, {"textStartsWith": label}):
        node = d(**how)
        if node.exists:
            return node
    return None


def tap(label, wait=4.0, need=True):
    end = time.time() + wait
    while time.time() < end:
        node = find(label)
        if node:
            try:
                node.click()
                time.sleep(1.2)
                return True
            except Exception as e:  # The screen moved on. Look again.
                print("retry", label, type(e).__name__)
        time.sleep(0.3)
    if need:
        problem(f"could not find '{label}'")
        shot(f"missing {label}")
    return False


def start():
    shell(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(12)


def media(what):
    shell(f"cmd media_session dispatch {what}")
    time.sleep(2)


def state():
    text = shell("dumpsys media_session")
    here = text[text.find(APP):]
    playing = re.search(r"state=PlaybackState \{state=(\w+)[^,]*, position=(\d+)", here)
    song = re.search(r"description=([^\n]*)", here)
    return (playing.group(1) if playing else None, int(playing.group(2)) if playing else 0, song.group(1) if song else None)


def settings_home():
    for _ in range(4):
        if find("Player UI Studio"):
            return
        d.press("back")
        time.sleep(1)
        if d.app_current().get("package") != APP:
            start()
    tap("Settings", need=False)


def first_run():
    shot("first start")
    for label in ("Continue with", "Skip", "Not now", "Later", "Got it", "Done"):
        tap(label, wait=3, need=False)
    time.sleep(2)
    shot("after setup")


def add_songs():
    tap("Library")
    time.sleep(3)
    shot("empty library")
    tap("Add to Library")
    shot("add to library")
    for _ in range(4):
        if find(SCAN):
            break
        w, h = d.window_size()
        d.swipe(w // 2, int(h * 0.8), w // 2, int(h * 0.4), 0.2)
        time.sleep(0.7)
    tap(SCAN)
    time.sleep(15)
    d.press("back")
    time.sleep(2)


def play_something():
    add_songs()
    tap("Library", need=False)
    time.sleep(4)
    shot("library")
    # The default view shows one cover at a time, so the wanted song may not be on screen.
    if not tap("Third Rail", need=False, wait=8):
        tap("Resume playback")
    time.sleep(5)
    first = state()
    time.sleep(4)
    second = state()
    print("playback", first, second, flush=True)
    if "PLAYING" not in str(second[0]) and second[0] != "3" or second[1] <= first[1]:
        problem(f"playback did not move: {first} -> {second}")
    shot("playing")


def players():
    for name in PLAYERS:
        settings_home()
        if not tap("Player UI Studio"):
            continue
        for _ in range(7):
            if find(name):
                break
            w, h = d.window_size()
            chips = d(text="Default") if d(text="Default").exists else None
            y = chips.info["bounds"]["top"] + 20 if chips else int(h * 0.22)
            d.swipe(int(w * 0.8), y, int(w * 0.25), y, 0.2)
            time.sleep(0.7)
        if not tap(name):
            continue
        tap("Back to Settings", need=False)
        tap("Open Player")
        time.sleep(3)
        shot(f"player {name}")
        w, h = args.size.split("x")
        shell(f"wm size {h}x{w}")
        time.sleep(6)
        shot(f"player {name} wide", tree=False)
        shell(f"wm size {args.size}")
        time.sleep(6)
        d.press("back")
        time.sleep(1)


def lyrics():
    tap("Open Player", need=False)
    time.sleep(2)
    tap("Lyrics", need=False)
    time.sleep(3)
    shot("lyrics")
    d.press("back")


def settings():
    settings_home()
    for tab in ("Player UI", "Library Interface", "Widgets UI", "Audio", "DSP", "Appearance", "Storage", "About"):
        if tap(tab, wait=3, need=False):
            shot(f"settings {tab}")


def restart():
    before = state()
    shell(f"am force-stop {APP}")
    start()
    shot("after restart")
    media("play")
    time.sleep(4)
    after = state()
    print("restart", before, after, flush=True)
    if before[2] and after[2] != before[2]:
        problem(f"song changed after a restart: {before[2]} -> {after[2]}")


def keys():
    media("pause")
    start()
    for i, key in enumerate(["DPAD_DOWN"] * 4 + ["DPAD_RIGHT"] * 2 + ["DPAD_CENTER", "DPAD_DOWN", "DPAD_DOWN", "BACK"], 1):
        shell(f"input keyevent KEYCODE_{key}")
        time.sleep(1.2)
        shot(f"key {i} {key}", tree=False)


start()
first_run()
play_something()
for step in filter(None, args.steps.split(",")):
    print("==", step, flush=True)
    try:
        globals()[step.strip()]()
    except Exception as e:
        problem(f"{step}: {type(e).__name__}: {e}")
        try:
            shot(f"failed {step}")
        except Exception:
            pass
log = adb("logcat", "-d", timeout=300)
(out / "logcat.txt").write_text(log, encoding="utf-8")
for line in log.splitlines():
    if CRASH.search(line):
        problem(line)
(out / "problems.txt").write_text("\n".join(problems) or "none", encoding="utf-8")
print("\n".join(problems) or "no problems")
sys.exit(any(CRASH.search(p) for p in problems))
