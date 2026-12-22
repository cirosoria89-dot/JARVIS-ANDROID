# -*- coding: utf-8 -*-
"""Guarda y lee la configuración (nombre, clave de Groq) en %APPDATA%\\Jarvis."""

import json
import os
import sys


def app_dir():
    """Carpeta donde está el programa (junto al .exe o al .py)."""
    if getattr(sys, "frozen", False):
        return os.path.dirname(sys.executable)
    return os.path.dirname(os.path.abspath(__file__))


def data_dir():
    base = os.environ.get("APPDATA") or os.path.expanduser("~")
    path = os.path.join(base, "Jarvis")
    os.makedirs(path, exist_ok=True)
    return path


_FILE = os.path.join(data_dir(), "config.json")


def load():
    try:
        with open(_FILE, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def save(data):
    try:
        with open(_FILE, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
    except Exception:
        pass


def get(key, default=None):
    return load().get(key, default)


def put(key, value):
    data = load()
    data[key] = value
    save(data)
