#!/usr/bin/env python3
"""Walks through the app on an emulator, saves screenshots and fails on a crash or freeze."""
import argparse
import pathlib
import re
import subprocess
import sys
import threading
import time

import uiautomator2 as u2

APP = "app.dazzit.player"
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


def in_app():
    return d.app_current().get("package") == APP


def start():
    shell(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    end = time.time() + 20
    while time.time() < end and not (find("Library") or find("Continue with")):
        time.sleep(0.5)
    time.sleep(1)


def to_dock():
    """Close whatever covers the tab bar without leaving the app."""
    for _ in range(5):
        if not in_app():
            start()
        if find("Settings") and find("Library"):
            return True
        d.press("back")
        time.sleep(1)
    problem("no tab bar")
    return False


def open_player():
    if not to_dock() or not tap("Open Player"):
        return False
    time.sleep(2)
    return True


def media(what):
    shell(f"cmd media_session dispatch {what}")
    time.sleep(2)


def state():
    text = shell("dumpsys media_session")
    here = text[text.find(APP):]
    playing = re.search(r"state=PlaybackState \{state=(\w+)[^,]*, position=(\d+)", here)
    song = re.search(r"description=([^\n]*)", here)
    return (playing.group(1) if playing else None, int(playing.group(2)) if playing else 0, song.group(1) if song else None)


def clock():
    """Times shown by the app itself, not the status bar."""
    nodes = re.findall(r"<node [^>]*>", d.dump_hierarchy())
    return [m.group(1) for n in nodes if f'package="{APP}"' in n for m in [re.search(r'text="-?(\d+:\d\d)"', n)] if m]


def wake():
    """The player hides its text and buttons after a while. A tap may open Stream Info instead."""
    if clock():
        return
    w, h = d.window_size()
    d.click(w // 2, int(h * 0.3))
    time.sleep(1.5)
    if find("Stream Info"):
        d.press("back")
        time.sleep(1)


SETTINGS_TABS = ["Player UI", "Library Interface", "Widgets UI", "Audio", "DSP", "Streaming", "Advanced"]


def tab_node(label):
    """A name in the strip along the top, not the same words further down the page."""
    limit = d.window_size()[1] * 0.45
    for node in d(text=label):
        if node.info["bounds"]["bottom"] < limit:
            return node
    return None


def settings_tab(label):
    """Settings reopens on the tab used last, so the strip may need scrolling either way."""
    for _ in range(8):
        node = tab_node(label)
        if node:
            node.click()
            time.sleep(1.2)
            return True
        seen = [(SETTINGS_TABS.index(t), n) for t in SETTINGS_TABS for n in [tab_node(t)] if n]
        if not seen:
            return False
        box, w = seen[0][1].info["bounds"], d.window_size()[0]
        y = (box["top"] + box["bottom"]) // 2
        ends = (0.25, 0.8) if seen[0][0] > SETTINGS_TABS.index(label) else (0.8, 0.25)
        d.swipe(int(w * ends[0]), y, int(w * ends[1]), y, 0.2)
        time.sleep(0.8)
    return False


def settings_home():
    for _ in range(3):
        if find("Player UI Studio") and not find("Edit Layout"):
            return True
        if to_dock() and tap("Settings", wait=2, need=False) and settings_tab("Player UI") and scroll_to("Player UI Studio", 4):
            return True
        d.press("back")
        time.sleep(1)
    problem("could not reach Player UI settings")
    shot("no settings")
    return False


def pick_player(name):
    """The row of player names under the Studio title. Its heading repeats the current name."""
    for _ in range(8):
        for chip in d(text=name):
            box = chip.info["bounds"]
            if box["top"] > 100 and box["right"] <= d.window_size()[0]:
                chip.click()
                time.sleep(1.2)
                return True
        seen = [n for p in PLAYERS if p != "Default" for n in [find(p)] if n]
        if not seen:
            break
        box, w = seen[0].info["bounds"], d.window_size()[0]
        y = (box["top"] + box["bottom"]) // 2
        d.swipe(int(w * 0.8), y, int(w * 0.35), y, 0.3)
        time.sleep(0.7)
    problem(f"could not pick {name}")
    shot(f"missing {name}")
    return False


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
    # The session only reports a position that drifts, so read the clock on the player itself.
    open_player()
    wake()
    first = clock()
    time.sleep(5)
    second = clock()
    now = state()
    print("playback", now, first, second, flush=True)
    if "PLAYING" not in str(now[0]) and now[0] != "3" or first == second:
        problem(f"playback did not move: {now} {first} -> {second}")
    shot("playing")
    d.press("back")
    time.sleep(2)


def players():
    for name in PLAYERS:
        if not open_deck(name):
            continue
        wake()
        shot(f"player {name}")
        w, h = args.size.split("x")
        shell(f"wm size {h}x{w}")
        time.sleep(6)
        shot(f"player {name} wide", tree=False)
        shell(f"wm size {args.size}")
        time.sleep(6)


def lyrics():
    tap("Open Player", need=False)
    time.sleep(2)
    tap("Lyrics", need=False)
    time.sleep(3)
    shot("lyrics")
    d.press("back")


def settings():
    settings_home()
    for tab in SETTINGS_TABS:
        if settings_tab(tab):
            shot(f"settings {tab}")


def tabs():
    """The tab bar moving, filmed upright and on its side."""
    w, h = args.size.split("x")
    for name, size in (("upright", args.size), ("wide", f"{h}x{w}")):
        shell(f"wm size {size}")
        time.sleep(6)
        film = f"/sdcard/tabs-{name}.mp4"
        camera = threading.Thread(target=lambda: shell(f"screenrecord --time-limit 12 {film}"))
        camera.start()
        time.sleep(2)
        for tab in ("Home", "Library", "Settings", "Home", "Settings", "Library"):
            node = find(tab)
            if node:
                node.click()
            time.sleep(0.6)
        camera.join()
        adb("pull", film, str(out / f"tabs-{name}.mp4"))
        shot(f"tabs {name}")
    shell(f"wm size {args.size}")
    time.sleep(6)


def scroll_to(label, tries=10):
    w, h = d.window_size()
    for _ in range(tries):
        node = find(label)
        if node and node.info["bounds"]["bottom"] < h * 0.85:
            return node
        d.swipe(w // 2, int(h * 0.7), w // 2, int(h * 0.35), 0.3)
        time.sleep(1)
    return None


def look(finish, transparency=None):
    """Settings > Advanced, where the finish and Card transparency live."""
    if not settings_home() or not settings_tab("Advanced"):
        problem("no Advanced tab")
        return
    if not scroll_to("Finish"):
        problem("no Finish setting")
        return
    if not find(finish):
        tap("Finish")
    scroll_to(finish)
    tap(finish)
    if transparency is not None and scroll_to("Card transparency"):
        row = find("Card transparency").info["bounds"]
        slider = [n for n in d(className="android.widget.SeekBar") if n.info["bounds"]["top"] >= row["top"]]
        if slider:
            b = slider[0].info["bounds"]
            d.click(int(b["left"] + (b["right"] - b["left"]) * (0.05 + 0.9 * transparency / 0.8)), (b["top"] + b["bottom"]) // 2)
            time.sleep(1)
    shot(f"look {finish} {transparency}")


def popups(only=None):
    for finish, transparency in (("Liquid Glass", None), ("Acrylic", None), ("Frosted", None), ("Prism", None), ("Liquid Glass", 0.8)):
        if only and finish != only:
            continue
        look(finish, transparency)
        if not open_player():
            continue
        wake()
        name = f"{finish} {transparency or 'default'}"
        shot(f"player {name}")
        for sheet in ("Pipeline", "Queue"):
            if not tap(sheet, need=False):
                tap("More actions", need=False)
                if not tap(sheet, need=False):
                    w, h = d.window_size()
                    d.swipe(int(w * 0.85), int(h * 0.93), int(w * 0.2), int(h * 0.93), 0.2)
                    time.sleep(1)
                    if not tap(sheet):
                        continue
            time.sleep(2)
            shot(f"{sheet} {name}")
            if sheet == "Pipeline":
                w, h = d.window_size()
                for _ in range(4):
                    d.swipe(w // 2, int(h * 0.8), w // 2, int(h * 0.3), 0.2)
                    time.sleep(0.5)
                time.sleep(1)
                shot(f"{sheet} end {name}")
            d.press("back")
            time.sleep(1.5)
            if find("Open Player"):
                tap("Open Player", need=False)


def open_deck(name):
    if not settings_home() or not tap("Player UI Studio") or not pick_player(name):
        return False
    tap("Back to Settings", need=False)
    return open_player()


def moving(what):
    """Playback has to run once the deck settles."""
    time.sleep(7)
    wake()
    first = clock()
    time.sleep(4)
    second = clock()
    print(what, state(), first, second, flush=True)
    shot(what)
    if first == second:
        problem(f"{what}: playback stopped, {first} {state()}")
        media("play")
        time.sleep(5)


def quick(*keys, gap=0.35):
    shell("; ".join(f"cmd media_session dispatch {k}; sleep {gap}" for k in keys))


def mash(only=None):
    """Presses that land while a deck is still moving."""
    for name, opener in (("Vinyl Turntable", None), ("CD Player", "CD lid"), ("CD Tray", "CD tray"), ("Cassette Tape", "cassette door")):
        if only and name != only or not open_deck(name):
            continue
        media("play")
        moving(f"{name} start")
        film = "/sdcard/mash.mp4"
        camera = threading.Thread(target=lambda: shell(f"screenrecord --time-limit 14 {film}"))
        camera.start()
        time.sleep(1)
        quick("next", "next", "next")
        time.sleep(4)
        quick("next", "previous")
        camera.join()
        adb("pull", film, str(out / f"mash-{name.lower().replace(' ', '-')}.mp4"))
        moving(f"{name} after quick skips")
        if not opener:
            continue
        media("pause")
        time.sleep(3)
        node = find(f"Open {opener}") or find("Eject cassette door")
        if not node:
            problem(f"{name}: nothing to open")
            continue
        node.click()
        time.sleep(0.4)
        quick("play")
        moving(f"{name} play while opening")
        media("pause")
        time.sleep(3)
        node = find(f"Open {opener}") or find("Eject cassette door")
        if node:
            node.click()
            time.sleep(3)
            shot(f"{name} open")
            quick("next")
            time.sleep(1)
            node = find(f"Close {opener}") or find("Eject cassette door")
            if node:
                node.click()
                time.sleep(0.3)
            quick("play")
            moving(f"{name} new song while open")


def covers():
    """Every Library page and Home, with songs that have no cover, for a few sweeps each."""
    for round_ in range(3):
        for page in ("Home", "Library"):
            tap(page, need=False)
            time.sleep(2.5)
            for tab in ("Albums", "Artists", "Music") if page == "Library" else ():
                tap(tab, need=False)
                time.sleep(1.5)
                if not round_:
                    shot(f"covers {page} {tab}")
        if d.app_current().get("package") != APP:
            problem("the app closed")
            start()
    shot("covers end")


def restart():
    before = state()
    shell(f"am force-stop {APP}")
    began = time.time()
    start()
    while time.time() - began < 45 and find("No Track"):
        time.sleep(1)
    print(f"song back after about {time.time() - began:.0f} s", flush=True)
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
        name, _, only = step.strip().partition(":")
        globals()[name](*[only] if only else [])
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
