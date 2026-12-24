#!/usr/bin/env python3
"""Sprawdzian wydajności i stabilności na emulatorze. Wynik: tabela w logu i zrzuty w katalogu `wynik`.

Grafikę liczy tu procesor, więc czas całej klatki nic nie mówi o telefonie. Porównywać można pracę
wątku UI (kolumna „UI”), start, pamięć, liczbę klatek w spoczynku i awarie.
"""
import base64, json, os, re, statistics, subprocess, sys, time

PKG = "app.nivert.launcher"
ACT = f"{PKG}/.MainActivity"
OUT = "wynik"
name, size, density = sys.argv[1], sys.argv[2], sys.argv[3]
W, H = map(int, size.split("x"))
os.makedirs(OUT, exist_ok=True)


def sh(cmd, timeout=60):
    try:
        r = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=timeout, errors="replace")
        if "no devices/emulators found" in r.stderr or "device offline" in r.stderr:
            # Bez tego zera z martwego emulatora wyglądałyby jak wyniki.
            sys.exit(f"EMULATOR ZNIKNĄŁ przy: {cmd[:120]}")
        return r.stdout + r.stderr
    except subprocess.TimeoutExpired:
        return "TIMEOUT"


def show_shots():
    """Mały arkusz zrzutów jako tekst w logu, dla tych, którzy nie mają dostępu do artefaktów."""
    sheet = f"{OUT}/arkusz.jpg"
    files = sorted(f"{OUT}/{f}" for f in os.listdir(OUT) if f.endswith(".png"))
    subprocess.run(["montage", *files, "-resize", "230x", "-tile", "6x", "-geometry", "+4+4", "-quality", "50", sheet])
    if os.path.exists(sheet):
        print("ARKUSZ " + base64.b64encode(open(sheet, "rb").read()).decode())


def shot(label):
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    open(f"{OUT}/{label}.png", "wb").write(data)


def pid():
    return sh(f"pidof {PKG}").strip().split(" ")[0]


def home():
    sh("input keyevent 3")
    time.sleep(1.2)


def swipe(x1, y1, x2, y2, ms=450):
    sh(f"input swipe {int(x1 * W)} {int(y1 * H)} {int(x2 * W)} {int(y2 * H)} {ms}")
    time.sleep(0.7)


def frames(pkg=PKG):
    """(praca wątku UI, cała klatka) w ms z ostatnich klatek; każdy odczyt czyści licznik."""
    text = sh(f"dumpsys gfxinfo {pkg} framestats")
    sh(f"dumpsys gfxinfo {pkg} reset")
    ui, total = [], []
    for block in text.split("---PROFILEDATA---")[1::2]:
        lines = [l.strip().rstrip(",") for l in block.strip().splitlines() if "," in l]
        if len(lines) < 2:
            continue
        head = lines[0].split(",")
        for line in lines[1:]:
            row = dict(zip(head, line.split(",")))
            try:
                start, queued = int(row["HandleInputStart"]), int(row["SyncQueued"])
                done, vsync = int(row["FrameCompleted"]), int(row["IntendedVsync"])
            except (KeyError, ValueError):
                continue
            if 0 < start < queued and done > vsync:
                ui.append((queued - start) / 1e6)
                total.append((done - queued) / 1e6)
    if not ui:
        print("  brak klatek:", " | ".join(text.strip().splitlines()[:3])[:200])
    return ui, total


def rendered(pkg=PKG):
    m = re.search(r"Total frames rendered: (\d+)", sh(f"dumpsys gfxinfo {pkg}"))
    return int(m.group(1)) if m else 0


def threads(pkg=PKG):
    """Zużyty czas procesora (ms): wątek UI i wątek rysujący. Nie zależy od tego, jak wolny jest emulator."""
    p = sh(f"pidof {pkg}").strip().split(" ")[0]
    out = {"ui": 0, "render": 0}
    for line in sh(f"cat /proc/{p}/task/*/stat").splitlines():
        m = re.match(r"(\d+) \((.*)\) \S+ (.*)", line)
        if not m:
            continue
        f = m.group(3).split()
        ms = (int(f[10]) + int(f[11])) * 10
        if m.group(1) == p:
            out["ui"] += ms
        elif m.group(2).startswith("RenderThread"):
            out["render"] += ms
    return out


def cpu_ticks():
    parts = sh(f"cat /proc/{pid()}/stat").rsplit(")", 1)[-1].split()
    return int(parts[11]) + int(parts[12]) if len(parts) > 13 else 0


def pct(values, p):
    values = sorted(values)
    return round(values[min(len(values) - 1, int(len(values) * p))], 1) if values else None


scenes = {}


def scene(label, steps, picture=True, pkg=PKG):
    frames(pkg)
    before, count = threads(pkg), 0
    total = []
    for index, step in enumerate(steps):
        step()
        _, t = frames(pkg) if index % 2 else ([], [])
        total += t
        if picture and index == 0:
            # Zrzut poza pomiarem byłby po całej scenie; tutaj kosztuje tylko system, nie aplikację.
            shot(label)
        count += len(t)
    _, t = frames(pkg)
    total += t
    count += len(t)
    after = threads(pkg)
    scenes[label] = dict(klatki=count, uiCpu=round((after["ui"] - before["ui"]) / count, 1) if count else None,
                         renderCpu=round((after["render"] - before["render"]) / count, 1) if count else None,
                         rysowanie50=pct(total, .5), rysowanie90=pct(total, .9))
    print(label, scenes[label], flush=True)


result = dict(urzadzenie=name, android=sh("getprop ro.build.version.release").strip(), api=sh("getprop ro.build.version.sdk").strip())
sh(f"wm size {size}; wm density {density}; settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed")
sh("settings put system screen_off_timeout 1800000; svc power stayon true; input keyevent 82")
time.sleep(20)

# Punkt odniesienia: systemowe Ustawienia przewijane tak samo na tym samym emulatorze.
SETTINGS = "com.android.settings"
sh("dumpsys battery unplug")
sh("am start -W -a android.settings.SETTINGS")
time.sleep(4)
scene("00-ustawienia", [lambda: swipe(.5, .75, .5, .3), lambda: swipe(.5, .35, .5, .8)] * 3, pkg=SETTINGS)
sh("input keyevent 3")
print(subprocess.run(["adb", "install", "-r", "Nivert.apk"], capture_output=True, text=True).stdout)
for p in ("POST_NOTIFICATIONS", "BLUETOOTH_CONNECT", "ACTIVITY_RECOGNITION", "READ_CALENDAR", "READ_CONTACTS", "ACCESS_COARSE_LOCATION"):
    sh(f"pm grant {PKG} android.permission.{p}")
sh("logcat -c; logcat -b crash -c")


def cold():
    sh(f"am force-stop {PKG}")
    time.sleep(1.5)
    m = re.search(r"TotalTime: (\d+)", sh(f"am start -W -n {ACT}"))
    time.sleep(2.5)
    return int(m.group(1)) if m else None


result["pierwszyStart"] = cold()
time.sleep(6)
shot("01-pierwszy-start")
print(sh(f"cmd package compile -m speed-profile -f {PKG}", 180).strip())
print(sh(f"cmd package set-home-activity {ACT}").strip())
print(sh(f"cmd role add-role-holder android.app.role.HOME {PKG}").strip())
starts = [v for v in (cold() for _ in range(6)) if v]
result["start"] = round(statistics.median(starts)) if starts else None
result["starty"] = starts
home()
time.sleep(4)
shot("02-pulpit")

left = lambda: swipe(.85, .45, .15, .45)
right = lambda: swipe(.15, .45, .85, .45)
up = lambda: swipe(.5, .75, .5, .3)
down = lambda: swipe(.5, .35, .5, .8)
scene("03-strony", [left, right, left, right, left, left, right, right])
home()
right()
scene("04-dzisiaj", [up, up, down, down, up, down])
home()
for _ in range(5):
    left()
scene("05-biblioteka", [up, up, down, up, down, up])
home()
scene("06-ruch-w-dol", [lambda: swipe(.5, .4, .5, .75), lambda: sh("input keyevent 4") and time.sleep(1)])
home()


def leave_and_return():
    sh("am start -W -a android.settings.SETTINGS")
    time.sleep(1.2)
    home()


scene("07-powrot", [leave_and_return] * 5)
home()
# Przytrzymanie i puszczenie (menu), a potem przytrzymanie z ruchem (przenoszenie).
scene("08-menu", [lambda: (sh(f"input swipe {W // 8} {int(H * .3)} {W // 8} {int(H * .3)} 900"), time.sleep(.8))])
sh("input keyevent 4")
home()
scene("09-przenoszenie", [lambda: (sh(f"input draganddrop {W // 8} {int(H * .3)} {int(W * .6)} {int(H * .6)} 1200"), time.sleep(1))])
home()
shot("10-po-przeniesieniu")

# Spoczynek: ile klatek i procesora zużywa pulpit, na którym nic się nie dzieje.
def idle(label):
    time.sleep(5)
    sh(f"dumpsys gfxinfo {PKG} reset")
    ticks = cpu_ticks()
    time.sleep(30)
    result[label] = dict(cpuProc=round((cpu_ticks() - ticks) / 30, 1), klatki=rendered())
    print(label, result[label], flush=True)


idle("spoczynek")
sh("dumpsys battery set ac 1; dumpsys battery set status 2; dumpsys battery set level 80")
idle("spoczynekLadowanie")
sh("dumpsys battery unplug")
sh("input keyevent 26")
idle("ekranWygaszony")
sh("input keyevent 224; wm dismiss-keyguard")
home()
mem = sh(f"dumpsys meminfo {PKG}")
m = re.search(r"TOTAL(?: PSS)?:?\s+(\d+)", mem)
result["pamiecMB"] = round(int(m.group(1)) / 1024) if m else None
result["pamiec"] = {k: int(v) // 1024 for k, v in re.findall(r"^\s+(Java Heap|Native Heap|Code|Graphics|Private Other|System):\s+(\d+)", mem, re.M)}

before = pid()
monkey = sh(f"monkey -p {PKG} --throttle 60 -s 42 --pct-syskeys 0 --ignore-security-exceptions -v 1500", 300)
result["monkey"] = (re.findall(r"Events injected: \d+|// CRASH.*|// NOT RESPONDING.*|TIMEOUT", monkey) or ["?"])[:4]
time.sleep(3)
home()
time.sleep(2)
shot("11-po-monkey")
result["procesPrzezyl"] = before == pid()
m = re.search(r"TOTAL(?: PSS)?:?\s+(\d+)", sh(f"dumpsys meminfo {PKG}"))
result["pamiecPoMonkeyMB"] = round(int(m.group(1)) / 1024) if m else None
crash = sh("logcat -b crash -d")
result["awarie"] = crash.count("FATAL EXCEPTION")
result["anr"] = len(re.findall(rf"ANR in {PKG}", sh("logcat -d", 120)))
result["sceny"] = scenes
json.dump(result, open(f"{OUT}/wynik.json", "w"), ensure_ascii=False, indent=1)
print("WYNIK " + json.dumps(result, ensure_ascii=False))
show_shots()
print("=== AWARIE\n" + crash[:6000])
print("=== OSTRZEZENIA APLIKACJI\n" + sh(f"logcat -d --pid={pid()} '*:W'", 120)[-5000:])
