# -*- coding: utf-8 -*-
"""Órdenes que Jarvis resuelve solo en la computadora, sin internet salvo clima y búsquedas."""

import ast
import ctypes
import datetime
import json
import operator
import os
import random
import re
import subprocess
import threading
import urllib.parse
import urllib.request
import webbrowser

import config
from understanding import fold

try:
    import psutil
except Exception:  # pragma: no cover
    psutil = None

# ------------------------------------------------------------------ teclas multimedia

_VK = {
    "mute": 0xAD, "down": 0xAE, "up": 0xAF,
    "next": 0xB0, "prev": 0xB1, "stop": 0xB2, "playpause": 0xB3,
}


def press_key(name, times=1):
    try:
        user32 = ctypes.windll.user32
        for _ in range(times):
            user32.keybd_event(_VK[name], 0, 0, 0)
            user32.keybd_event(_VK[name], 0, 2, 0)
        return True
    except Exception:
        return False


# ------------------------------------------------------------------ apps y sitios

SITES = {
    "youtube": "https://www.youtube.com",
    "google": "https://www.google.com",
    "gmail": "https://mail.google.com",
    "correo": "https://mail.google.com",
    "whatsapp": "https://web.whatsapp.com",
    "facebook": "https://www.facebook.com",
    "instagram": "https://www.instagram.com",
    "tiktok": "https://www.tiktok.com",
    "netflix": "https://www.netflix.com",
    "twitter": "https://x.com",
    "telegram": "https://web.telegram.org",
    "mapas": "https://maps.google.com",
    "traductor": "https://translate.google.com",
    "drive": "https://drive.google.com",
    "github": "https://github.com",
    "chatgpt": "https://chatgpt.com",
    "spotify": "https://open.spotify.com",
    "mercado libre": "https://www.mercadolibre.com.ar",
}

PROGRAMS = {
    "calculadora": "calc",
    "bloc de notas": "notepad",
    "notas": "notepad",
    "paint": "mspaint",
    "explorador": "explorer",
    "archivos": "explorer",
    "administrador de tareas": "taskmgr",
    "configuracion": "ms-settings:",
    "ajustes": "ms-settings:",
    "word": "winword",
    "excel": "excel",
    "powerpoint": "powerpnt",
    "chrome": "chrome",
    "edge": "msedge",
    "firefox": "firefox",
    "terminal": "wt",
    "cmd": "cmd",
    "recortes": "snippingtool",
}


def open_target(name):
    key = fold(name)
    key = re.sub(r"^(?:el|la|los|las|un|una|mi|mis|la aplicacion de|la app de|aplicacion|app)\s+", "", key)
    if not key:
        return None
    for label, prog in PROGRAMS.items():
        if key == label or key == label + "s":
            try:
                os.startfile(prog) if hasattr(os, "startfile") and prog.endswith(":") else subprocess.Popen(
                    "start \"\" \"%s\"" % prog, shell=True)
                return "Abriendo " + label + "."
            except Exception:
                return "No pude abrir " + label + "."
    for label, url in SITES.items():
        if key == label or key.startswith(label):
            webbrowser.open(url)
            return "Abriendo " + label + "."
    # Cualquier otra cosa: se la pedimos a Windows (menú Inicio / PATH)
    try:
        subprocess.Popen('start "" "%s"' % key.replace('"', ""), shell=True)
        return "Intentando abrir " + key + "."
    except Exception:
        return "No encontré " + key + "."


# ------------------------------------------------------------------ calculadora

_OPS = {
    ast.Add: operator.add, ast.Sub: operator.sub, ast.Mult: operator.mul,
    ast.Div: operator.truediv, ast.Pow: operator.pow, ast.Mod: operator.mod,
    ast.USub: operator.neg, ast.UAdd: operator.pos,
}


def _eval(node):
    if isinstance(node, ast.Expression):
        return _eval(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.BinOp) and type(node.op) in _OPS:
        a, b = _eval(node.left), _eval(node.right)
        if isinstance(node.op, ast.Pow) and abs(b) > 100:
            raise ValueError("exponente grande")
        return _OPS[type(node.op)](a, b)
    if isinstance(node, ast.UnaryOp) and type(node.op) in _OPS:
        return _OPS[type(node.op)](_eval(node.operand))
    raise ValueError("no permitido")


_NUMBER_WORDS = {
    "cero": 0, "uno": 1, "una": 1, "dos": 2, "tres": 3, "cuatro": 4, "cinco": 5, "seis": 6,
    "siete": 7, "ocho": 8, "nueve": 9, "diez": 10, "once": 11, "doce": 12, "trece": 13,
    "catorce": 14, "quince": 15, "veinte": 20, "treinta": 30, "cuarenta": 40,
    "cincuenta": 50, "sesenta": 60, "setenta": 70, "ochenta": 80, "noventa": 90,
    "cien": 100, "ciento": 100, "mil": 1000,
}


def words_to_digits(text):
    return " ".join(str(_NUMBER_WORDS[w]) if w in _NUMBER_WORDS else w for w in text.split(" "))


def calculate(text):
    t = words_to_digits(fold(text).replace("por ciento", "porciento"))
    t = re.sub(r"^(?:cuanto es|cuanto da|cuanto son|calcula|calcular|resuelve|resolver|cuenta de)\s+", "", t)
    t = re.sub(r"(\d)\s+(?:porciento)", r"\1%", t)
    t = re.sub(r"%\s+de\s+", "%*", t)
    for a, b in ((" mas ", "+"), (" menos ", "-"), (" por ", "*"), (" x ", "*"),
                 (" multiplicado por ", "*"), (" dividido por ", "/"), (" dividido ", "/"),
                 (" entre ", "/"), (" sobre ", "/"), (" elevado a ", "**"), (" al cuadrado", "**2")):
        t = t.replace(a, b)
    t = t.replace(" ", "")
    if not re.fullmatch(r"[0-9+\-*/().%]+", t) or not re.search(r"\d[+\-*/%]+\d|\d%", t):
        return None
    m = re.fullmatch(r"(\d+(?:\.\d+)?)%\*?(\d+(?:\.\d+)?)", t)
    try:
        if m:
            value = float(m.group(1)) * float(m.group(2)) / 100
        else:
            value = _eval(ast.parse(t.replace("%", "/100"), mode="eval"))
    except Exception:
        return None
    if isinstance(value, float) and value == int(value) and abs(value) < 1e15:
        value = int(value)
    elif isinstance(value, float):
        value = round(value, 4)
    return "El resultado es %s." % str(value).replace(".", ",")


# ------------------------------------------------------------------ notas

def _notes_path():
    return os.path.join(config.data_dir(), "notas.json")


def _load_notes():
    try:
        with open(_notes_path(), "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return []


def _save_notes(notes):
    with open(_notes_path(), "w", encoding="utf-8") as f:
        json.dump(notes, f, ensure_ascii=False, indent=2)


def notes_command(text):
    f = fold(text)
    m = re.match(r"^(?:anota|apunta|guarda|toma nota|agrega a mis notas|nota)(?: que| esto| la nota)?:?\s+(.+)$", f)
    if m:
        notes = _load_notes()
        notes.append({"texto": m.group(1), "fecha": datetime.datetime.now().strftime("%d/%m %H:%M")})
        _save_notes(notes)
        return "Anotado: " + m.group(1) + "."
    if re.search(r"\b(?:borra|elimina|limpia|vacia)\b.*\bnotas\b", f):
        _save_notes([])
        return "He borrado todas sus notas."
    if re.search(r"\b(?:mis notas|lee las notas|leer notas|que anote|que tengo anotado|muestra las notas|mostrar notas)\b", f):
        notes = _load_notes()
        if not notes:
            return "No tiene notas guardadas."
        return "Tiene %d notas. " % len(notes) + " ".join(
            "%d: %s." % (i, n["texto"]) for i, n in enumerate(notes[-8:], start=max(1, len(notes) - 7)))
    return None


# ------------------------------------------------------------------ recordatorios

_UNITS = {"segundo": 1, "segundos": 1, "minuto": 60, "minutos": 60, "hora": 3600, "horas": 3600}
_timers = []


def reminder_command(text, notify):
    f = words_to_digits(fold(text))
    m = re.match(r"^(?:recuerdame|avisame|recordame|ponme un recordatorio|recordatorio)\s+(?:en|dentro de)\s+(\d+|media|un|una)\s*(segundos?|minutos?|horas?)?\s*(?:de|que|para)?\s*(.*)$", f)
    if not m:
        return None
    amount = m.group(1)
    unit = m.group(2) or "minutos"
    if amount == "media":
        seconds = 1800
    else:
        n = 1 if amount in ("un", "una") else int(amount)
        seconds = n * _UNITS[unit]
    what = m.group(3).strip() or "lo que me pidió"
    if seconds <= 0 or seconds > 86400:
        return "Solo puedo recordar dentro de las próximas 24 horas."

    def fire():
        notify("Recordatorio: " + what + ".")

    t = threading.Timer(seconds, fire)
    t.daemon = True
    t.start()
    _timers.append(t)
    if seconds >= 3600:
        cuando = "%d hora(s)" % (seconds // 3600)
    elif seconds >= 60:
        cuando = "%d minuto(s)" % (seconds // 60)
    else:
        cuando = "%d segundo(s)" % seconds
    return "De acuerdo. Se lo recordaré en %s: %s." % (cuando, what)


# ------------------------------------------------------------------ clima

def _get_json(url, timeout=8):
    req = urllib.request.Request(url, headers={"User-Agent": "Jarvis/1.0"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


_WMO = {
    0: "despejado", 1: "mayormente despejado", 2: "parcialmente nublado", 3: "nublado",
    45: "con niebla", 48: "con niebla", 51: "con llovizna", 53: "con llovizna", 55: "con llovizna fuerte",
    61: "con lluvia ligera", 63: "con lluvia", 65: "con lluvia fuerte", 71: "con nevada ligera",
    73: "con nevada", 75: "con nevada fuerte", 80: "con chubascos", 81: "con chubascos",
    82: "con chubascos fuertes", 95: "con tormenta", 96: "con tormenta y granizo", 99: "con tormenta y granizo",
}


def weather(city=None):
    try:
        if city:
            geo = _get_json("https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name="
                            + urllib.parse.quote(city))
            if not geo.get("results"):
                return "No encontré la ciudad " + city + "."
            r = geo["results"][0]
            lat, lon, name = r["latitude"], r["longitude"], r["name"]
        else:
            lat, lon = config.get("lat"), config.get("lon")
            name = config.get("city")
            if lat is None:
                ip = _get_json("https://ipwho.is/")
                lat, lon, name = ip["latitude"], ip["longitude"], ip.get("city", "su ubicación")
                config.put("lat", lat)
                config.put("lon", lon)
                config.put("city", name)
        w = _get_json("https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s"
                      "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m"
                      "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                      "&timezone=auto&forecast_days=1" % (lat, lon))
        c, d = w["current"], w["daily"]
        return ("En %s hay %d grados, %s, sensación de %d. Máxima de %d, mínima de %d y %d%% de probabilidad de lluvia."
                % (name, round(c["temperature_2m"]), _WMO.get(c["weather_code"], "variable"),
                   round(c["apparent_temperature"]), round(d["temperature_2m_max"][0]),
                   round(d["temperature_2m_min"][0]), d["precipitation_probability_max"][0] or 0))
    except Exception:
        return "No pude consultar el clima. Revise la conexión a internet."


# ------------------------------------------------------------------ fecha y hora

_DIAS = ["lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"]
_MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
          "septiembre", "octubre", "noviembre", "diciembre"]


def hora():
    n = datetime.datetime.now()
    return "Son las %d y %02d." % (n.hour, n.minute) if n.minute else "Son las %d en punto." % n.hour


def fecha():
    n = datetime.datetime.now()
    return "Hoy es %s %d de %s de %d." % (_DIAS[n.weekday()], n.day, _MESES[n.month - 1], n.year)


def battery():
    if psutil is None:
        return "No puedo leer la batería."
    b = psutil.sensors_battery()
    if b is None:
        return "Este equipo no tiene batería; está conectado a la corriente."
    estado = "cargando" if b.power_plugged else "sin cargador"
    return "Batería al %d por ciento, %s." % (round(b.percent), estado)


def system_status():
    if psutil is None:
        return "No puedo leer el sistema."
    cpu = psutil.cpu_percent(interval=0.4)
    ram = psutil.virtual_memory().percent
    return "Procesador al %d por ciento y memoria al %d por ciento." % (round(cpu), round(ram))


# ------------------------------------------------------------------ comando principal

def process(text, notify=lambda m: None):
    """Devuelve la respuesta si la orden es local, o None para que la resuelva la IA."""
    f = fold(text)
    if not f:
        return None

    r = notes_command(text)
    if r:
        return r
    r = reminder_command(text, notify)
    if r:
        return r

    if re.search(r"\b(?:pausa|pausar|reanuda|reanudar)\b.*\b(?:musica|cancion|reproduccion)\b", f) or \
            f in ("pausa", "pausar", "reproduce la musica", "pon musica", "pon la musica"):
        press_key("playpause")
        return "Hecho."
    if re.search(r"\bsiguiente (?:cancion|tema)\b", f):
        press_key("next")
        return "Siguiente canción."
    if re.search(r"\bcancion anterior\b", f):
        press_key("prev")
        return "Canción anterior."
    if re.search(r"\b(?:sube|aumenta)\b.*\bvolumen\b", f):
        press_key("up", 5)
        return "Volumen arriba."
    if re.search(r"\b(?:baja|reduce)\b.*\bvolumen\b", f):
        press_key("down", 5)
        return "Volumen abajo."
    if re.search(r"\b(?:silencia|mutea|quita el sonido|activa el silencio)\b", f):
        press_key("mute")
        return "Silencio."

    if re.search(r"\bque hora\b|\bla hora\b", f):
        return hora()
    if re.search(r"\bque dia es\b|\bque fecha\b|\bfecha de hoy\b", f):
        return fecha()
    if re.search(r"\bbateria\b", f):
        return battery()
    if re.search(r"\b(?:estado del sistema|como esta el sistema|uso del procesador|uso de memoria|estado de la pc|estado de la computadora)\b", f):
        return system_status()

    m = re.search(r"\bclima\b(?: en| de)?\s*(.*)$|\bque tiempo hace\b(?: en)?\s*(.*)$|\bva a llover\b(?: en)?\s*(.*)$|\btemperatura\b(?: en| de)?\s*(.*)$", f)
    if m:
        ciudad = next((g for g in m.groups() if g), "").strip()
        ciudad = re.sub(r"^(?:hoy|ahora|actual|aqui|aca)$", "", ciudad)
        return weather(ciudad or None)

    r = calculate(text)
    if r:
        return r
    if re.search(r"\b(?:tira|lanza|tirar)\b.*\bdado\b", f):
        return "Salió el %d." % random.randint(1, 6)
    if re.search(r"\b(?:tira|lanza|tirar)\b.*\bmoneda\b|\bcara o cruz\b", f):
        return random.choice(["Salió cara.", "Salió cruz."])

    m = re.match(r"^busca (?:en internet |en google )?(.+)$", f)
    if m:
        webbrowser.open("https://www.google.com/search?q=" + urllib.parse.quote(m.group(1)))
        return "Buscando " + m.group(1) + "."
    m = re.match(r"^(?:abre|abrir)\s+(.+)$", f)
    if m:
        return open_target(m.group(1))
    if re.search(r"\b(?:bloquea|bloquear)\b.*\b(?:pantalla|equipo|computadora|pc|sesion)\b", f):
        try:
            ctypes.windll.user32.LockWorkStation()
            return "Bloqueando el equipo."
        except Exception:
            return "No pude bloquear el equipo."
    return None
