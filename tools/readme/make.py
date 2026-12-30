#!/usr/bin/env python3
"""Makes the README's pictures (docs/readme) from the real screenshots in docs/screenshots.

The same method and style as the TiVì app's README: the screenshots are set in 3D with HTML and CSS and photographed by
headless Chrome. Needs Google Chrome and cwebp (brew install webp).  Usage: python3 tools/readme/make.py [name ...]
en/<name> is the same picture with English words (EN), for README.en.md.
Before adding a screenshot: no personal data (use the demo: --es luma.demo promo), channel names and logos blurred.
"""
import pathlib, re, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
OUT, SHOTS, DRAW = ROOT / "docs/readme", ROOT / "docs/screenshots", ROOT / "res/drawable"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"


# ---- Logo and lettering: taken from the app's own drawings ----

def shapes(xml):
    out = []
    for tag in re.findall(r"<group .*?>|</group>|<path .*?/>", xml, re.S):
        if tag == "</group>": out.append("</g>"); continue
        a = dict(re.findall(r'android:(\w+)="([^"]*)"', tag))
        if tag.startswith("<group"):
            out.append(f'<g transform="translate({a.get("translateX", 0)} {a.get("translateY", 0)}) scale({a.get("scaleX", 1)} {a.get("scaleY", 1)})">'); continue
        fill = a.get("fillColor", "#00000000")
        s = f'<path d="{a["pathData"]}" fill="{"none" if fill == "#00000000" else fill}"'
        if "strokeColor" in a: s += f' stroke="{a["strokeColor"]}" stroke-width="{a["strokeWidth"]}" stroke-linecap="round" stroke-linejoin="round"'
        out.append(s + "/>")
    return "".join(out)


def masked(body, box, ident):
    """The drawing as a mask over TiVì's gradient, so one gradient runs across every letter."""
    x, y, w, h = box
    return (f'<svg viewBox="{x} {y} {w} {h}" style="display:block;width:100%"><defs><linearGradient id="{ident}" x1="0" y1="0" x2="1" y2="1">'
            f'<stop offset="0" stop-color="#D3C4FF"/><stop offset="1" stop-color="#7FD3FF"/></linearGradient>'
            f'<mask id="m{ident}" maskUnits="userSpaceOnUse" x="{x}" y="{y}" width="{w}" height="{h}">{body}</mask></defs>'
            f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="url(#{ident})" mask="url(#m{ident})"/></svg>')


def logo():
    return masked(shapes((DRAW / "tivi_logo.xml").read_text()).replace("#1A1B22", "#000"), (0, 0, 144, 125), "g1")


def lettering():
    after = (DRAW / "app_banner.xml").read_text().split("</group>", 1)[1]
    return masked(shapes(after).replace("#B9A3FF", "#fff"), (164, 40, 131, 113), "g2")


def icon(side):
    return (f'<div style="width:{side}px;height:{side}px;border-radius:{side * .24}px;display:grid;place-items:center;flex:none;'
            'background:linear-gradient(155deg,#34375A,#14162A);box-shadow:inset 0 2px 1px rgba(255,255,255,.28),inset 0 0 0 1.5px rgba(255,255,255,.14),'
            f'0 {side * .16}px {side * .32}px rgba(0,0,0,.5),0 0 {side * .6}px rgba(140,120,255,.35)"><div style="width:66%">{logo()}</div></div>')


CSS = """
*{box-sizing:border-box;margin:0;padding:0}
html,body{background:transparent;overflow:hidden}
body{font-family:'Avenir Next','Helvetica Neue',sans-serif;color:#F6F8FF;-webkit-font-smoothing:antialiased}
.card{position:relative;overflow:hidden;border-radius:30px;background:
 radial-gradient(60% 90% at 8% 0%,rgba(82,60,220,.62),transparent 70%),
 radial-gradient(55% 90% at 100% 10%,rgba(16,128,164,.60),transparent 70%),
 radial-gradient(70% 90% at 68% 115%,rgba(142,42,160,.58),transparent 70%),#080A16}
.card:after{content:'';position:absolute;inset:0;border-radius:30px;border:1.5px solid rgba(255,255,255,.14)}
.txt{position:absolute;z-index:5;top:50%;transform:translateY(-50%)}
.over{font-size:17px;font-weight:700;letter-spacing:.16em;color:#9AD8FF;text-transform:uppercase}
h1{font-weight:700;letter-spacing:-.025em;line-height:1.06}
p{color:#C6CCDC;font-weight:500;line-height:1.45}
.chips{display:flex;gap:10px;flex-wrap:wrap;margin-top:26px}
.chip{padding:9px 17px;border-radius:99px;font-size:17px;font-weight:600;background:rgba(255,255,255,.10);border:1px solid rgba(255,255,255,.18)}
.scene{position:absolute;inset:0;perspective:1900px}
.s3{position:absolute;transform-style:preserve-3d}
.tv{position:absolute;border-radius:16px;background:#0b0c12;padding:9px;
 box-shadow:0 0 0 1.5px rgba(255,255,255,.22),0 50px 90px rgba(0,0,0,.65),0 0 110px rgba(110,130,255,.20)}
.tv img{display:block;width:100%;border-radius:9px}
.tv:after{content:'';position:absolute;inset:9px;border-radius:9px;background:linear-gradient(118deg,rgba(255,255,255,.16),rgba(255,255,255,.03) 32%,transparent 46%)}
"""


def tv(name, wide, x, y, z):
    return f'<div class="tv" style="width:{wide}px;left:{x}px;top:{y}px;transform:translateZ({z}px)"><img src="{(SHOTS / name).as_uri()}"></div>'


def scene(x, y, turn, *screens):
    return f'<div class="s3" style="left:{x}px;top:{y}px;transform:{turn}">{"".join(screens)}</div>'


LEFT, RIGHT = "rotateY(-26deg) rotateX(9deg) rotateZ(2deg)", "rotateY(26deg) rotateX(9deg) rotateZ(-2deg)"
PILE = "rotateX(50deg) rotateZ(-32deg)"


def cover():
    s = scene(720, 160, "rotateY(-24deg) rotateX(7deg) rotateZ(1.5deg)",
              tv("salvaschermo.jpg", 560, 330, -150, -260), tv("canali-satellite.jpg", 520, 400, 320, -150), tv("home-vetro.jpg", 740, 0, 20, 60))
    return 1600, 800, f'''<div class="card" style="width:1600px;height:800px"><div class="scene">{s}</div>
<div class="txt" style="left:76px;width:570px"><div style="display:flex;align-items:center;gap:34px">{icon(168)}<div style="width:270px">{lettering()}</div></div>
<h1 style="font-size:50px;margin:46px 0 16px">La Home della TV,<br>in sintonia con TiVì.</h1>
<p style="font-size:23px">Le tue app, i tuoi canali e niente pubblicità. Stesso stile, stesso tema e stesse impostazioni, su tutte le TV di casa.</p></div></div>'''


def panel(over, title, text, chips, s, side="left:68px", wide=560):
    c = "".join(f'<span class="chip">{t}</span>' for t in chips)
    return 1600, 600, f'''<div class="card" style="width:1600px;height:600px"><div class="scene">{s}</div>
<div class="txt" style="{side};width:{wide}px"><div class="over">{over}</div>
<h1 style="font-size:54px;margin:14px 0 18px">{title}</h1><p style="font-size:22px">{text}</p><div class="chips">{c}</div></div></div>'''


SIGNS = {
    "get": '<path d="M12 4v10m0 0l-4.500-4.500M12 14l4.500-4.500M5 19.500h14"/>',
    "theme": '<circle cx="12" cy="12" r="8.500"/><path d="M12 3.500a8.500 8.500 0 0 0 0 17z" fill="#fff"/>',
    "tv": '<rect x="3" y="6" width="18" height="12" rx="2.500"/><path d="M8.500 21h7"/>',
    "none": '<circle cx="12" cy="12" r="8.500"/><path d="M6 6l12 12"/>',
    "globe": '<circle cx="12" cy="12" r="8.500"/><path d="M3.500 12h17M12 3.500c5 5 5 12 0 17M12 3.500c-5 5-5 12 0 17"/>',
    "star": '<path d="M12 3.500l2.300 6.200 6.200 2.300-6.200 2.300L12 20.500l-2.300-6.200L3.500 12l6.200-2.300z" fill="#fff"/>',
    "list": '<path d="M9 6.500h11M9 12h11M9 17.500h11M4.500 6.500h.01M4.500 12h.01M4.500 17.500h.01"/>',
    "link": '<path d="M10 14a4 4 0 0 0 5.700 0l3-3a4 4 0 0 0-5.700-5.700l-1 1M14 10a4 4 0 0 0-5.700 0l-3 3a4 4 0 0 0 5.700 5.700l1-1"/>',
    "house": '<path d="M4 11l8-7 8 7v8.500a1 1 0 0 1-1 1h-4.500v-6h-5v6H5a1 1 0 0 1-1-1z"/>',
    "news": '<path d="M12 7v5.200l3.500 2"/><path d="M4 12a8 8 0 1 0 2.600-5.900M4 4.500v3.800h3.800"/>',
}
PURPLE, BLUE, TEAL, ORANGE, GREEN = "#A07BFF,#6D3FE0", "#4F8DFF,#2F5BEA", "#2CC7B5,#0E8A86", "#FF9A5A,#E8602C", "#46C983,#1D9152"


def tile(sign, colours, side):
    return (f'<div style="width:{side}px;height:{side}px;border-radius:{side * .28}px;background:linear-gradient(160deg,{colours});display:grid;place-items:center;'
            f'box-shadow:inset 0 1.5px 0 rgba(255,255,255,.4)"><svg width="{side * .58}" height="{side * .58}" viewBox="0 0 24 24" fill="none" stroke="#fff" '
            f'stroke-width="2.200" stroke-linecap="round" stroke-linejoin="round">{SIGNS[sign]}</svg></div>')


def numbers():
    v = [("link", PURPLE, "1 suite", "TiVì e il launcher,<br>un solo stile"), ("theme", BLUE, "5 temi", "Gli stessi di TiVì,<br>cambiano insieme"),
         ("tv", TEAL, "Android 8+", "Google TV<br>e Android TV"), ("none", ORANGE, "0 pubblicità", "Nessun account,<br>nessun tracciamento"),
         ("globe", GREEN, "19 lingue", "Segue quella<br>della TV")]
    t = "".join(f'''<div style="flex:1;border-radius:26px;padding:26px;background:linear-gradient(160deg,#1B1E37,#0E1020);border:1.5px solid rgba(255,255,255,.13)">
{tile(s, c, 58)}<h1 style="font-size:34px;margin:20px 0 8px;white-space:nowrap">{n}</h1><p style="font-size:19px;line-height:1.35">{d}</p></div>''' for s, c, n, d in v)
    return 1600, 256, f'<div style="width:1600px;height:256px;display:flex;gap:16px">{t}</div>'


def button(text, wide, colours="#2A2F52,#171A30"):
    return wide, 64, (f'<div style="width:{wide}px;height:64px;border-radius:32px;background:linear-gradient(160deg,{colours});display:grid;place-items:center;'
                      f'font-size:23px;font-weight:700;box-shadow:inset 0 0 0 1.5px rgba(255,255,255,.25)">{text}</div>')


PICTURES = {
    "copertina": cover,
    "numeri": numbers,
    "insieme": lambda: panel(
        "Insieme a TiVì", "I tuoi canali,<br>già nella Home.", "I preferiti di TiVì con il programma in onda e quanto manca. Premi OK e sei sul canale.",
        ["Canali preferiti", "In onda ora", "Un solo tema"],
        scene(740, 60, LEFT, tv("home-chiaro.jpg", 520, 400, -80, -220), tv("canali-vetro.jpg", 750, 20, 70, 50))),
    "casa": lambda: panel(
        "Home Assistant", "La casa,<br>a portata di telecomando.", "Luci, tapparelle, sensori e telecamere nella Home, e una scena cinema a un tasto di distanza.",
        ["Un QR e sei collegato", "Fino a 8 riquadri", "Scena cinema"],
        scene(740, 60, LEFT, tv("casa-elenco.jpg", 520, 400, -80, -220), tv("casa.jpg", 750, 20, 70, 50))),
    "tutte-le-tv": lambda: panel(
        "Su tutte le tue TV", "Lo imposti una volta,<br>vale per tutta la casa.", "Usa la Condivisione già impostata in TiVì: tema, app e widget ti seguono da una TV all'altra.",
        ["Come in TiVì", "Dati cifrati", "Password solo in TiVì"],
        scene(70, 60, RIGHT, tv("canali-viola.jpg", 520, -60, -80, -220), tv("uguale-su-tutte.jpg", 750, 70, 70, 50)), "right:36px", 600),
    "salvaschermo": lambda: panel(
        "Salvaschermo", "Anche a riposo,<br>è bella da vedere.", "Ora, meteo e le ultime aggiunte di TiVì a tutto schermo. Nella Home o su tutta la TV.",
        ["Ultime aggiunte", "Orologio", "Meteo"],
        scene(740, 60, LEFT, tv("home-vetro.jpg", 520, 400, -80, -220), tv("salvaschermo.jpg", 750, 20, 70, 50))),
    "temi": lambda: panel(
        "Cinque temi", "Cambi abito a TiVì,<br>cambia anche la Home.", "Scegli il tema in una delle due app e l'altra la segue: tinte piatte chiare o scure, anche col sole, vetro liquido e blu satellite.",
        ["Chiaro o scuro", "Automatico", "Vetro liquido", "Blu satellite"],
        scene(120, 245, PILE, tv("canali-viola.jpg", 580, 0, 60, -130), tv("home-vetro.jpg", 580, 0, 60, 20), tv("home-chiaro.jpg", 580, 0, 60, 170)), "right:36px", 600),
    "p-scarica": lambda: button("Scarica l'APK", 230, "#8F6BFF,#4B7BFF"),
    "p-installa": lambda: button("Come si installa", 240),
    "p-novita": lambda: button("Novità", 140),
    "p-tivi": lambda: button("Scopri TiVì", 190),
    "i-insieme": lambda: (68, 68, tile("link", PURPLE, 68)),
    "i-funzioni": lambda: (68, 68, tile("list", BLUE, 68)),
    "i-domotica": lambda: (68, 68, tile("house", GREEN, 68)),
    "i-installa": lambda: (68, 68, tile("get", TEAL, 68)),
    "i-casa": lambda: (68, 68, tile("tv", ORANGE, 68)),
    "i-novita": lambda: (68, 68, tile("news", GREEN, 68)),
}


# The English pictures: these words in place of the Italian ones. The screenshots stay as they are.
EN = {
    "copertina": {"La Home della TV,<br>in sintonia con TiVì.": "The TV's home screen,<br>in tune with TiVì.",
                  "Le tue app, i tuoi canali e niente pubblicità. Stesso stile, stesso tema e stesse impostazioni, su tutte le TV di casa.":
                  "Your apps, your channels and no ads. Same style, same theme and same settings, on every TV in the house."},
    "numeri": {"TiVì e il launcher,<br>un solo stile": "TiVì and the launcher,<br>one style", "5 temi": "5 themes", "Gli stessi di TiVì,<br>cambiano insieme": "The same as TiVì's,<br>they change together",
               "Google TV<br>e Android TV": "Google TV<br>and Android TV", "0 pubblicità": "0 ads", "Nessun account,<br>nessun tracciamento": "No account,<br>no tracking",
               "19 lingue": "19 languages", "Segue quella<br>della TV": "Follows<br>the TV's own"},
    "insieme": {"Insieme a TiVì": "Together with TiVì", "I tuoi canali,<br>già nella Home.": "Your channels,<br>right on Home.",
                "I preferiti di TiVì con il programma in onda e quanto manca. Premi OK e sei sul canale.": "Your TiVì favourites with what's on now and how long is left. Press OK and you're on the channel.",
                "Canali preferiti": "Favourite channels", "In onda ora": "On now", "Un solo tema": "One theme"},
    "casa": {"La casa,<br>a portata di telecomando.": "Your house,<br>on the remote.",
             "Luci, tapparelle, sensori e telecamere nella Home, e una scena cinema a un tasto di distanza.": "Lights, blinds, sensors and cameras on Home, and a cinema scene one press away.",
             "Un QR e sei collegato": "Linked with a QR", "Fino a 8 riquadri": "Up to 8 tiles", "Scena cinema": "Cinema scene"},
    "tutte-le-tv": {"Su tutte le tue TV": "On all your TVs", "Lo imposti una volta,<br>vale per tutta la casa.": "Set it up once,<br>for the whole house.",
                    "Usa la Condivisione già impostata in TiVì: tema, app e widget ti seguono da una TV all'altra.": "It uses the sharing already set up in TiVì: theme, apps and widgets follow you from one TV to another.",
                    "Come in TiVì": "Same as TiVì", "Dati cifrati": "Encrypted", "Password solo in TiVì": "Passwords stay in TiVì"},
    "salvaschermo": {"Salvaschermo": "Screensaver", "Anche a riposo,<br>è bella da vedere.": "Lovely to look at,<br>even at rest.",
                     "Ora, meteo e le ultime aggiunte di TiVì a tutto schermo. Nella Home o su tutta la TV.": "Time, weather and TiVì's latest additions in full screen. On Home or across the whole TV.",
                     "Ultime aggiunte": "Latest additions", "Orologio": "Clock", "Meteo": "Weather"},
    "temi": {"Cinque temi": "Five themes", "Cambi abito a TiVì,<br>cambia anche la Home.": "Dress up TiVì,<br>and Home follows.",
             "Scegli il tema in una delle due app e l'altra la segue: tinte piatte chiare o scure, anche col sole, vetro liquido e blu satellite.": "Pick a theme in either app and the other follows: flat colours, light or dark or by the sun, liquid glass and satellite blue.",
             "Chiaro o scuro": "Light or dark", "Automatico": "Automatic", "Vetro liquido": "Liquid glass", "Blu satellite": "Satellite blue"},
    "p-scarica": {"Scarica l'APK": "Get the APK"}, "p-installa": {"Come si installa": "How to install"}, "p-novita": {"Novità": "News"}, "p-tivi": {"Scopri TiVì": "Discover TiVì"},
}


def make(name):
    wide, high, body = PICTURES[name.removeprefix("en/")]()
    if name.startswith("en/"):
        for italian, english in EN[name[3:]].items():
            if f">{italian}<" not in body: raise SystemExit(f"{name}: {italian!r} is not in the picture")
            body = body.replace(f">{italian}<", f">{english}<")
    k = 2 if high < 100 else 1.5
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        t = pathlib.Path(t)
        (t / "p.html").write_text(f'<!doctype html><meta charset="utf-8"><style>{CSS}</style>{body}')
        subprocess.run([CHROME, "--headless=new", "--hide-scrollbars", "--no-first-run", "--allow-file-access-from-files", f"--user-data-dir={t}/profile",
                        f"--force-device-scale-factor={k}", "--default-background-color=00000000", f"--window-size={max(wide, 600)},{high + 150}",
                        "--virtual-time-budget=3000", f"--screenshot={t}/p.png", (t / "p.html").as_uri()], check=True, capture_output=True, timeout=60)
        subprocess.run(["cwebp", "-quiet", "-q", "88", "-m", "6", "-crop", "0", "0", str(int(wide * k)), str(int(high * k)),
                        t / "p.png", "-o", OUT / f"{name}.webp"], check=True)
    return f"{name}: {(OUT / f'{name}.webp').stat().st_size // 1024} kB"


if __name__ == "__main__":
    (OUT / "en").mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(4) as ex:
        for line in ex.map(make, sys.argv[1:] or [*PICTURES, *(f"en/{n}" for n in EN)]): print(line)
