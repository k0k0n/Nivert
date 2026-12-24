#!/usr/bin/env python3
"""Zrzuty w trakcie gestów: palec zatrzymuje się w połowie drogi, więc widać, co za nim idzie."""
import base64, os, re, subprocess, sys, time

PKG = "app.nivert.launcher"
W, H, DENSITY = 540, 1170, 220
# Dwie niezależne części idą na osobnych emulatorach naraz: "szukaj" i "okna". Bez argumentu lecą obie.
PART = sys.argv[2] if len(sys.argv) > 2 else ""
OUT = "wynik"
os.makedirs(OUT, exist_ok=True)
failures = []


def sh(cmd, timeout=170):
    r = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=timeout, errors="replace")
    if "no devices/emulators found" in r.stderr or "device offline" in r.stderr:
        sys.exit(f"EMULATOR ZNIKNĄŁ przy: {cmd[:120]}")
    return r.stdout + r.stderr


def shot(label):
    open(f"{OUT}/{label}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def dp(value):
    return int(value * DENSITY / 160)


def keyboard():
    return "mInputShown=true" in sh("dumpsys input_method")


def field_visible():
    sh("uiautomator dump /sdcard/u.xml")
    return "Anuluj" in sh("cat /sdcard/u.xml")


def settings_visible():
    sh("uiautomator dump /sdcard/u.xml")
    return "Gotowe" in sh("cat /sdcard/u.xml")


def check(label, ok):
    print(("OK    " if ok else "BŁĄD  ") + label, flush=True)
    if not ok:
        failures.append(label)


def until(condition, limit=20):
    """Wolny emulator kończy animację po kilku sekundach, więc czekamy na stan, a nie na zegar."""
    end = time.time() + limit
    while True:
        if condition():
            return True
        if time.time() > end:
            return False
        time.sleep(0.5)


def search_open():
    return keyboard() and field_visible()


def search_closed():
    return not keyboard() and not field_visible()


class Finger:
    def __init__(self, x, y):
        self.x, self.y = x, y
        # Dotknięcie idzie w jednym poleceniu z pierwszym ruchem. Osobno przerwa trwa ponad pół sekundy
        # i launcher widzi przytrzymanie, czyli tryb edycji.
        self.pending = f"input motionevent DOWN {x} {y}; "

    def move(self, dy, steps=6):
        start = self.y
        # Jedno polecenie: osobne wywołania adb rozciągnęłyby ruch na sekundy.
        sh(self.pending + "; ".join(f"input motionevent MOVE {self.x} {int(start + dy * i / steps)}" for i in range(1, steps + 1)))
        self.pending = ""
        self.y = int(start + dy)

    def up(self):
        sh(f"input motionevent MOVE {self.x} {self.y}; input motionevent UP {self.x} {self.y}")


def home():
    sh("input keyevent 3")
    time.sleep(2)


def find_text(text):
    sh("uiautomator dump /sdcard/u.xml")
    m = re.search(rf'text="{text}"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh("cat /sdcard/u.xml"))
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap_text(text):
    at = find_text(text)
    if at:
        sh(f"input tap {at[0]} {at[1]}")
    return at is not None


def open_menu():
    # Menu pulpitu jest pod przytrzymaniem pigułki „Szukaj”, a ta na każdym systemie stoi gdzie indziej.
    x, y = find_text("Szukaj") or (W // 2, int(H * .8))
    sh(f"input motionevent DOWN {x} {y}"); time.sleep(2); sh(f"input motionevent UP {x} {y}")
    until(lambda: find_text("Ustawienia Nivert"))
    time.sleep(1)
    return find_text("Ustawienia Nivert")


def open_settings():
    at = open_menu()
    if not at:
        return False
    sh(f"input tap {at[0]} {at[1]}")
    opened = until(settings_visible)
    time.sleep(2)
    return opened


sh(f"wm size {W}x{H}; wm density {DENSITY}; settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed")
sh("settings put system screen_off_timeout 1800000; svc power stayon true; input keyevent 82; settings put secure show_ime_with_hard_keyboard 1")
time.sleep(15)
print(subprocess.run(["adb", "install", "-r", "-g", sys.argv[1]], capture_output=True, text=True).stdout)
sh(f"cmd package set-home-activity {PKG}/.MainActivity; cmd role add-role-holder android.app.role.HOME {PKG}")
sh(f"am start -W -n {PKG}/.MainActivity")
time.sleep(15)
sh("logcat -c; logcat -b crash -c")
home()
# Okno „co nowego” po pierwszym starcie zasłoniłoby pulpit.
sh("input keyevent 4")
home()
shot("00-pulpit")
# Przerwa między ikonami docka: puste miejsce pulpitu po przytrzymaniu włącza edycję, a emulator bywa tak wolny,
# że zwykły ruch wygląda dla launchera jak przytrzymanie. Gest jest ten sam.
start = (W // 2, int(H * .9))

if PART in ("", "szukaj"):
    for round_ in ("a", "b"):
        # Muśnięcie: 28 dp, tyle wystarczało wcześniej.
        f = Finger(*start); f.move(-dp(40)); time.sleep(1); shot(f"10{round_}-musniecie"); f.up(); time.sleep(1.5)
        check(f"{round_}: muśnięcie nie otwiera wyszukiwarki", not field_visible() and not keyboard())
        f = Finger(*start); f.move(-dp(110)); time.sleep(2); shot(f"11{round_}-jedna-trzecia")
        f.move(-dp(60)); time.sleep(1.5); shot(f"12{round_}-wiecej")
        f.move(dp(100)); time.sleep(1.5); shot(f"13{round_}-z-powrotem")
        f.up(); time.sleep(1.5); shot(f"14{round_}-puszczone-nisko")
        check(f"{round_}: cofnięty ruch zamyka wyszukiwarkę i klawiaturę", not field_visible() and not keyboard())
        f = Finger(*start); f.move(-dp(200)); time.sleep(2); shot(f"15{round_}-prawie-cala"); f.up(); time.sleep(2.5); shot(f"16{round_}-otwarta")
        check(f"{round_}: ruch za połowę otwiera z klawiaturą", until(search_open))
        sh("input text us"); time.sleep(1.5); shot(f"17{round_}-pisanie")
        home()
        check(f"{round_}: Home zamyka", until(search_closed))

    # Dock: tak zaczyna się ruch na prawdziwym telefonie. `input swipe` czeka na obsłużenie dotknięcia,
    # więc bardzo krótkie machnięcie na wolnym emulatorze dochodzi bez ruchu.
    dock = (W // 2, int(H * .9))
    f = Finger(*dock); f.move(-dp(110)); time.sleep(1.5); shot("20-z-docka-w-polowie"); f.move(-dp(80)); f.up(); time.sleep(2.5); shot("21-z-docka-otwarta")
    check("ruch z docka otwiera z klawiaturą", until(search_open))
    home(); until(search_closed)
    sh("cmd statusbar collapse")
    sh(f"input swipe {W // 2} {int(H * .75)} {W // 2} {int(H * .75) - dp(180)} 700"); time.sleep(3); shot("22a-machniecie-z-pulpitu")
    check("machnięcie z pulpitu otwiera z klawiaturą", until(search_open))
    home(); until(search_closed)
    f = Finger(*dock); f.move(-dp(90)); f.up(); time.sleep(4); shot("22b-szybko-puszczone")
    check("krótki szybki ruch nie zostawia klawiatury", not keyboard())
    sh(f"input swipe {dock[0]} {dock[1]} {dock[0]} {dock[1] - dp(180)} 700"); time.sleep(3); shot("22-machniecie-z-docka")
    check("machnięcie z docka otwiera z klawiaturą", until(search_open))
    sh("input keyevent 4"); time.sleep(1.5)
    f = Finger(W // 2, int(H * .25)); f.move(dp(200)); f.up(); time.sleep(2); shot("23-po-sciagnieciu")
    check("ściągnięcie w dół zamyka wyszukiwarkę", until(search_closed))
    home()


if PART in ("", "okna"):
    sh("cmd statusbar collapse"); time.sleep(1)
    check("menu pulpitu ma Ustawienia", open_settings())
    shot("30-ustawienia")
    top = (W // 2, int(H * .13))
    f = Finger(*top); f.move(int(H * .35)); time.sleep(1); shot("31-ustawienia-35-procent"); f.up(); time.sleep(4); shot("32-wrocily")
    check("35% drogi nie zamyka ustawień", settings_visible())
    sh(f"input swipe {top[0]} {top[1]} {top[0]} {top[1] + int(H * .3)} 350"); time.sleep(4)
    check("szybkie machnięcie na 30% nie zamyka ustawień", settings_visible())
    f = Finger(*top); f.move(int(H * .56)); time.sleep(1); shot("33-ustawienia-56-procent"); f.up(); time.sleep(1.5); shot("34-zamkniete")
    check("56% drogi zamyka ustawienia", until(lambda: not settings_visible()))
    sh("cmd statusbar collapse"); home()
    # Palec na oknie, które dopiero wjeżdża: dotknięcie idzie zaraz po stuknięciu w menu.
    at = open_menu()
    early = "; ".join(f"input motionevent MOVE {top[0]} {top[1] + int(H * .35 * i / 6)}" for i in range(1, 7))
    if at:
        sh(f"input tap {at[0]} {at[1]}; input motionevent DOWN {top[0]} {top[1]}; {early}; screencap -p /sdcard/w.png; input motionevent UP {top[0]} {top[1] + int(H * .35)}")
        subprocess.run(["adb", "pull", "/sdcard/w.png", f"{OUT}/34a-w-trakcie-wjezdzania.png"], capture_output=True)
        time.sleep(5); shot("34b-po-puszczeniu")
    check("złapane w trakcie wjeżdżania ustawienia zostają", bool(at) and settings_visible())
    sh("cmd statusbar collapse")

    # Kosz: przytrzymanie ikony, ruch pod pasek stanu, puszczenie, a potem „Cofnij”.
    def on_desktop(text):
        sh("uiautomator dump /sdcard/u.xml")
        return f'text="{text}"' in sh("cat /sdcard/u.xml")


    home()
    sh("uiautomator dump /sdcard/u.xml")
    m = re.search(r'text="Gmail"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh("cat /sdcard/u.xml"))
    check("ikona Gmail jest na pulpicie", bool(m))
    if m:
        x1, y1, x2, y2 = map(int, m.groups())
        icon, top_y = ((x1 + x2) // 2, y1 - dp(24)), dp(24 + 4 + 24)
        sh(f"input motionevent DOWN {icon[0]} {icon[1]}"); time.sleep(1.5)
        path = [(icon[0] + (W // 2 - icon[0]) * i // 6, icon[1] + (top_y - icon[1]) * i // 6) for i in range(1, 7)]
        sh("; ".join(f"input motionevent MOVE {x} {y}" for x, y in path[:3])); time.sleep(1); shot("35-kosz-w-drodze")
        sh("; ".join(f"input motionevent MOVE {x} {y}" for x, y in path[3:])); time.sleep(1); shot("36-kosz-nad")
        sh(f"input motionevent UP {W // 2} {top_y}"); time.sleep(1); shot("37-kosz-usuniete")
        check("„Cofnij” się pojawia i działa", tap_text("Cofnij"))
        time.sleep(1.5); shot("38-kosz-cofniete")
        check("po cofnięciu ikona wraca", on_desktop("Gmail"))
        sh(f"input motionevent DOWN {icon[0]} {icon[1]}"); time.sleep(1.5)
        # Tym razem do samej góry ekranu, na pasek stanu: to też ma trafić w kosz.
        sh("; ".join(f"input motionevent MOVE {x} {y}" for x, y in path) + f"; input motionevent MOVE {W // 2} 6"); time.sleep(1)
        sh(f"input motionevent UP {W // 2} 6"); time.sleep(9); shot("39-kosz-bez-cofania")
        check("bez cofania ikona znika", not on_desktop("Gmail"))

    # Krawędzie list: góra ma łagodnie znikać po przewinięciu.
    home()
    sh(f"input swipe {int(W * .15)} {int(H * .5)} {int(W * .9)} {int(H * .5)} 250"); time.sleep(4); shot("38a-dzisiaj")
    sh(f"input swipe {W // 2} {int(H * .7)} {W // 2} {int(H * .7) - dp(150)} 600"); time.sleep(3); shot("38b-dzisiaj-przewiniete")
    home()
    for _ in range(4):
        sh(f"input swipe {int(W * .9)} {int(H * .55)} {int(W * .1)} {int(H * .55)} 250"); time.sleep(3)
    shot("38c-biblioteka")
    sh(f"input swipe {W // 2} {int(H * .75)} {W // 2} {int(H * .75) - dp(130)} 600"); time.sleep(3); shot("38d-biblioteka-przewinieta")
    home()

    # Spoczynek przy ładowaniu: pulpit, na którym nic się nie dzieje, nie powinien rysować klatek.
    sh("dumpsys battery set ac 1; dumpsys battery set status 2")
    home()
    time.sleep(12)
    sh(f"dumpsys gfxinfo {PKG} reset")
    time.sleep(30)
    idle = int((re.search(r"Total frames rendered: (\d+)", sh(f"dumpsys gfxinfo {PKG}")) or [0, 999])[1])
    shot("40-spoczynek")
    print("klatki w 30 s spoczynku:", idle)
    check("pulpit w spoczynku nie rysuje bez przerwy", idle < 20)

if PART == "diagnoza":
    # Menu najpierw, póki launcher żyje. Potem ten sam ruch z klawiaturą i bez niej: co wiesza rysowanie?
    def drags(label, count=6):
        deaths = 0
        for n in range(count):
            pid = sh(f"pidof {PKG}").strip()
            began = time.time()
            f = Finger(*start); f.move(-dp(110)); time.sleep(1); f.move(-dp(60)); time.sleep(1); f.move(dp(100)); f.up(); time.sleep(3)
            now = sh(f"pidof {PKG}").strip()
            deaths += now != pid
            print(f"{label} {n}: pid {pid} -> {now}, {time.time() - began:.0f} s", flush=True)
            if now != pid:
                sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(12)
            home()
        print(f"{label}: zamknięcia {deaths} z {count}", flush=True)

    for label, how in (("tap", "input tap {x} {y}"), ("palec", "input motionevent DOWN {x} {y}; sleep 0.1; input motionevent UP {x} {y}")):
        for text in ("Ustawienia Nivert", "Przegląd stron"):
            open_menu()
            at = find_text(text)
            node = re.search(rf'<node[^>]*text="{text}"[^>]*>', sh("cat /sdcard/u.xml"))
            print("MENU", label, text, at, node and node[0][:400], flush=True)
            if at:
                sh(how.format(x=at[0], y=at[1])); time.sleep(4)
            print("   menu dalej otwarte:", bool(find_text("Edytuj ekran główny")), "ustawienia:", settings_visible(), flush=True)
            shot(f"d-{label}-{text[:4]}")
            home(); sh("input keyevent 4"); home()
    drags("z klawiaturą")
    sh("settings put secure show_ime_with_hard_keyboard 0"); time.sleep(3)
    drags("bez klawiatury")

print("=== POWODY ZAMKNIĘCIA\n" + sh(f"dumpsys activity exit-info {PKG}")[:3000])
subprocess.run(["adb", "root"], capture_output=True); time.sleep(4)
print("=== ANR\n" + sh(f"for f in $(ls -t /data/anr/* 2>/dev/null | head -3); do echo $f; grep -m1 -i subject $f; awk '/^----- pid/{{n++}} n<=1' $f | grep -A28 -E '^.(main|RenderThread|hwuiTask0). ' | grep -E '^.(main|RenderThread|hwuiTask)|native:|  at |state=' | cut -c1-170 | head -75; done", 120)[:16000])
print("=== ZDARZENIA\n" + sh(f"logcat -b events -d | grep -E 'am_anr|am_kill|am_proc_died|am_crash' | grep {PKG}")[-2500:])
files = sorted(f"{OUT}/{f}" for f in os.listdir(OUT) if f.endswith(".png"))
subprocess.run(["montage", "-label", "%t", *files, "-resize", "250x", "-tile", "7x", "-geometry", "+4+4", "-quality", "55", f"{OUT}/arkusz.jpg"])
print("ARKUSZ " + base64.b64encode(open(f"{OUT}/arkusz.jpg", "rb").read()).decode())
print("=== GESTY\n" + sh("logcat -d -s Nivert/Gesty:D ImeInsetsSourceConsumer InsetsController ImeTracker", 120)[-7000:])
crash = sh("logcat -b crash -d")
check("bez awarii", "FATAL EXCEPTION" not in crash)
print(crash[:5000])
print("BŁĘDY:", failures)
sys.exit(1 if failures else 0)
