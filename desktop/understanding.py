# -*- coding: utf-8 -*-
"""Entender mejor lo que se dice: palabra "Jarvis", frases naturales y apps mal escuchadas."""

import re
import unicodedata


def lite(text):
    """Minúsculas y sin tildes, conservando el largo y la puntuación del texto."""
    out = []
    for ch in text:
        base = unicodedata.normalize("NFD", ch)[0]
        out.append(base.lower())
    return "".join(out)


def fold(text):
    """Minúsculas, sin tildes ni signos, con espacios simples."""
    t = unicodedata.normalize("NFD", text.lower())
    t = re.sub(r"[\u0300-\u036f]", "", t)
    t = re.sub(r"[^a-z0-9 ]", " ", t)
    return re.sub(r"\s+", " ", t).strip()


# ---------------------------------------------------------------- sonido

def phonetic(raw):
    """Reduce una palabra a cómo suena, para comparar lo que oyó Vosk con lo esperado."""
    s = fold(raw).replace(" ", "")
    if not s:
        return s
    s = re.sub(r"^(?:ll|ch|j|g|h|x)", "y", s)
    s = s.replace("h", "").replace("z", "s")
    s = re.sub(r"c(?=[ei])", "s", s)
    s = s.replace("c", "k").replace("qu", "k").replace("q", "k")
    s = s.replace("w", "b").replace("v", "b")
    s = re.sub(r"u(?=[aeio])", "b", s)
    s = re.sub(r"(.)\1+", r"\1", s)
    return s


def distance(a, b):
    previous = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        current = [i] + [0] * len(b)
        for j in range(1, len(b) + 1):
            cost = 0 if a[i - 1] == b[j - 1] else 1
            current[j] = min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
        previous = current
    return previous[len(b)]


# ---------------------------------------------------------------- "Jarvis"

_WAKE_WORD = re.compile(r"^(?:j|y|ch|ll|h|g)ar[vb][iy]s$")
_WAKE_KEY = phonetic("jarvis")

_STOP_PHRASES = (
    "deja de escuchar", "dejar de escuchar", "para de escuchar", "modo manual",
    "deten la escucha", "detene la escucha", "no escuches mas", "apaga la escucha",
)


def is_stop(text):
    f = fold(text)
    return any(p in f for p in _STOP_PHRASES)


def _extract(heard):
    words = heard.strip().split()
    for i, w in enumerate(words[:3]):
        if _WAKE_WORD.match(fold(w).replace(" ", "")):
            return " ".join(words[i + 1:]).lstrip(" ,.:;")
    return None


def wake_command(text):
    """Si la frase empieza llamando a Jarvis, devuelve el resto (puede ser vacío).

    Vosk no conoce la palabra y escribe "ya Ruiz", "jar vis", "yarbis"...
    Por eso se compara cómo suenan, no cómo están escritas.
    """
    direct = _extract(text)
    if direct is not None:
        return direct

    words = text.strip().split()
    for start in range(2):
        joined = ""
        for end in range(start, min(start + 3, len(words))):
            joined += fold(words[end]).replace(" ", "")
            if len(joined) < 4 or len(joined) > 10:
                continue
            if distance(phonetic(joined), _WAKE_KEY) <= 1:
                return " ".join(words[end + 1:]).lstrip(" ,.:;")
    return None


# ---------------------------------------------------------------- correcciones

_COMMAND_START = re.compile(
    r"^(?:abre|abrir|abri|abreme|abrime|entra|ir|ve|lanza|inicia|busca|buscar|buscame|"
    r"pon|ponme|poneme|reproduce|muestrame|mostrame)\b",
    re.IGNORECASE,
)

_MISHEARD = [
    (re.compile(r"\b(?:y t[uú]b?e?|yu t[uú]b?e?|you tube|iu t[uú]b?e?|y[uú]t[uú]b?e?)\b", re.I), "youtube"),
    (re.compile(r"\b(?:gu?asap|wasap|whats app|guats ?ap|uasap|wats ?ap|whatsap)\b", re.I), "whatsapp"),
    (re.compile(r"\bface book\b", re.I), "facebook"),
    (re.compile(r"\b(?:insta gram|intagram)\b", re.I), "instagram"),
    (re.compile(r"\btik ?tok\b", re.I), "tiktok"),
    (re.compile(r"\b(?:espotifai|spoti fai|spotifai)\b", re.I), "spotify"),
    (re.compile(r"\b(?:ge|je|yi) mail\b", re.I), "gmail"),
    (re.compile(r"\bnet flix\b", re.I), "netflix"),
    (re.compile(r"\bcrom\b", re.I), "chrome"),
    (re.compile(r"\btele gram\b", re.I), "telegram"),
]


def fix_heard(command):
    """Corrige palabras que Vosk suele escribir mal en órdenes como "abre YouTube"."""
    if not _COMMAND_START.search(command.strip()):
        return command
    result = command
    for pattern, correct in _MISHEARD:
        result = pattern.sub(correct, result)
    return result


def closest_app(spoken, labels, limit=0.34):
    """Entre los nombres dados, devuelve el que más se parece a lo que se oyó."""
    target = phonetic(spoken)
    if len(target) < 3:
        return None

    best, best_ratio = None, 1.0
    for label in labels:
        pieces = [label] + [w for w in label.split(" ") if len(w) >= 4]
        for piece in pieces:
            key = phonetic(piece)
            if not key:
                continue
            ratio = distance(target, key) / max(len(target), len(key))
            if ratio < best_ratio:
                best, best_ratio = label, ratio
    return best if best_ratio <= limit else None


# ---------------------------------------------------------------- frases naturales

_FILLER_START = re.compile(
    r"^(?:jarvis|che|oye|oiga|hey|ey|bueno|bien|dale|ahora|entonces|ok|okey|"
    r"disculpa|disculpame|perdon|por favor|porfa|"
    r"me podrias|me podes|me puedes|me puede|podrias|podes|puedes|puede|podria|"
    r"quiero que|necesito que|te pido que|quisiera que|me gustaria que|"
    r"quiero|necesito|quisiera|me gustaria|"
    r"hazme el favor de|haceme el favor de|serias tan amable de|seria tan amable de|favor de)\s+"
)
_FILLER_END = re.compile(r"\s+(?:por favor|porfa|ahora|ya|nomas|no mas|gracias|jarvis)$")

_WORD_MAP = {
    "poneme": "pon", "ponme": "pon", "ponele": "pon", "ponelo": "pon",
    "pones": "pon", "ponga": "pon", "pone": "pon",
    "reproducime": "reproduce", "reproduces": "reproduce", "reproduci": "reproduce",
    "abrime": "abre", "abreme": "abre", "abris": "abre", "abres": "abre",
    "prendes": "prende", "prendeme": "prende",
    "apagas": "apaga", "apagame": "apaga",
    "subi": "sube", "subile": "sube", "subime": "sube",
    "bajale": "baja", "bajame": "baja",
}

_PAUSE = re.compile(r"^(?:pausa|pausar|para|parar|deten|detene|frena|corta|cortar|silencia|apaga|apagar)\b.*\b(?:musica|cancion|canciones|tema|reproduccion)\b")
_NEXT = re.compile(r"\b(?:siguiente|proxima|proximo|salta|saltar|cambia|cambiar|pasa|pasar|adelanta)\b.*\b(?:cancion|tema|musica|pista)\b|\botra (?:cancion|musica)\b|\botro tema\b")
_PREVIOUS = re.compile(r"\b(?:anterior|previa|vuelve|volver|atras)\b.*\b(?:cancion|tema|musica)\b")
_PLAY = re.compile(r"\b(?:pon|poner|escuchar|escucho|reproduce|reproducir|reanuda|reanudar|continua|continuar|segui|seguir|activa|activar|inicia|iniciar|arranca|arrancar)\b.*\b(?:musica|cancion|canciones|tema|reproduccion)\b")
_VOLUME_UP = re.compile(r"\b(?:(?:sube|subir|aumenta|aumentar|alza)\b.*\b(?:volumen|musica|sonido)|mas fuerte|mas alto|mas volumen)\b")
_VOLUME_DOWN = re.compile(r"\b(?:(?:baja|bajar|reduce|reducir|disminuye)\b.*\b(?:volumen|musica|sonido)|mas bajo|menos volumen)\b")
_HOUR = re.compile(r"\b(?:que hora|la hora|hora tenemos|hora son|hora es)\b")
_DATE = re.compile(r"\b(?:que dia|que fecha|dia es hoy|fecha de hoy|a cuanto estamos)\b")
_BATTERY = re.compile(r"\bbateria\b")
_OPEN = re.compile(r"^(?:entra a|entrar a|anda a|ir a|ve a|lanza|lanzar|inicia|iniciar|ejecuta|ejecutar|arranca|muestrame|mostrame) (.+)$")
_SEARCH = re.compile(r"^(?:buscame|googleame|averigua|investiga|busca en internet|busca en google) (.+)$")


def rewrite(original):
    """Devuelve una forma equivalente que Jarvis entienda, o None si no hay nada que mejorar."""
    folded = fold(original)
    if not folded:
        return None

    text = folded
    while True:
        before = text
        text = _FILLER_START.sub("", text, count=1)
        text = _FILLER_END.sub("", text, count=1)
        if text == before:
            break
    text = " ".join(_WORD_MAP.get(w, w) for w in text.split(" ")).strip()
    if not text:
        return None

    result = _canonical(text)
    return None if result == folded else result


def _canonical(text):
    words = text.split(" ")
    if _PAUSE.search(text):
        return "pausa la musica"
    if _PREVIOUS.search(text):
        return "cancion anterior"
    if _NEXT.search(text):
        return "siguiente cancion"
    if _PLAY.search(text):
        return "reproduce la musica"
    if _VOLUME_UP.search(text):
        return "sube el volumen"
    if _VOLUME_DOWN.search(text):
        return "baja el volumen"
    if "ajustes" not in words and "configuracion" not in words and _BATTERY.search(text):
        return "cuanta bateria tengo"
    if _HOUR.search(text):
        return "que hora es"
    if _DATE.search(text):
        return "que dia es hoy"
    m = _SEARCH.search(text)
    if m:
        return "busca " + m.group(1)
    m = _OPEN.search(text)
    if m:
        return "abre " + m.group(1)
    return text
