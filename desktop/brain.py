# -*- coding: utf-8 -*-
"""Cerebro con IA (Groq, gratis). La clave se guarda solo en esta computadora."""

import json
import re
import urllib.request

import config

URL = "https://api.groq.com/openai/v1/chat/completions"
MODEL = "openai/gpt-oss-20b"

SYSTEM = (
    "Eres J.A.R.V.I.S., el asistente personal de la película de Iron Man, ahora en la computadora "
    "con Windows de tu usuario. Hablas en español, con tono formal, elegante y breve (máximo dos o "
    "tres frases), con un toque de ingenio. Si conoces el nombre del usuario, trátalo de señor o "
    "señora según corresponda sin inventar el género: usa su nombre. No uses emojis ni markdown, "
    "porque tus respuestas se leen en voz alta."
)

COMMAND_RULES = (
    "\n\nSi el usuario pide algo que debe ejecutarse en la computadora, responde SOLO con una línea "
    "que empiece por CMD: seguida de UNA de estas órdenes exactas y nada más:\n"
    "pausa la musica | reproduce la musica | siguiente cancion | cancion anterior | sube el volumen | "
    "baja el volumen | silencia | que hora es | que dia es hoy | cuanta bateria tengo | "
    "clima en CIUDAD (o solo: clima) | abre NOMBRE | busca TEXTO | estado del sistema | bloquea la pantalla\n"
    "Si no es una orden, responde normal."
)


def has_key():
    return bool(config.get("groq_key"))


def ask(history, name=None):
    key = config.get("groq_key")
    if not key:
        return None
    system = SYSTEM + (" El usuario se llama %s." % name if name else "") + COMMAND_RULES
    body = json.dumps({
        "model": MODEL,
        "messages": [{"role": "system", "content": system}] + history[-12:],
        "temperature": 0.6,
        "max_tokens": 300,
    }).encode("utf-8")
    req = urllib.request.Request(URL, data=body, headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer " + key,
        "User-Agent": "Jarvis/1.0",
    })
    with urllib.request.urlopen(req, timeout=25) as r:
        data = json.loads(r.read().decode("utf-8"))
    text = data["choices"][0]["message"]["content"].strip()
    return re.sub(r"<think>.*?</think>", "", text, flags=re.S).strip()
