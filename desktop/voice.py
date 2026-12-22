# -*- coding: utf-8 -*-
"""Voz de Jarvis: habla (pyttsx3 / voces de Windows) y escucha sin internet (Vosk)."""

import json
import os
import queue
import threading
import time

import config


def clean_for_speech(text):
    t = text.replace("J.A.R.V.I.S.", "Jarvis").replace("J.A.R.V.I.S", "Jarvis")
    t = t.replace("JARVIS", "Jarvis")
    return t


# ------------------------------------------------------------------ hablar

class Speaker:
    def __init__(self):
        self.q = queue.Queue()
        self.busy = threading.Event()
        self.last_end = 0.0
        self.error = None
        self.on_start = lambda: None
        self.on_end = lambda: None
        threading.Thread(target=self._run, daemon=True).start()

    def say(self, text):
        text = clean_for_speech(text).strip()
        if text:
            self.q.put(text)

    def stop_all(self):
        try:
            while True:
                self.q.get_nowait()
        except queue.Empty:
            pass

    def is_speaking(self):
        return self.busy.is_set() or not self.q.empty() or (time.time() - self.last_end) < 0.6

    def _run(self):
        try:
            import pyttsx3
            engine = pyttsx3.init()
            chosen = None
            for v in engine.getProperty("voices"):
                info = (v.name + " " + str(v.id) + " " + " ".join(str(l) for l in (getattr(v, "languages", []) or []))).lower()
                if "es-es" in info or "es_es" in info or "spanish" in info or "español" in info or "helena" in info or "pablo" in info or "sabina" in info or "raul" in info:
                    chosen = v.id
                    if "pablo" in info or "raul" in info:   # voz masculina si existe
                        break
            if chosen:
                engine.setProperty("voice", chosen)
            engine.setProperty("rate", 160)
            engine.setProperty("volume", 1.0)
        except Exception as e:
            self.error = "No pude iniciar la voz: %s" % e
            while True:
                self.q.get()
            return
        while True:
            text = self.q.get()
            self.busy.set()
            try:
                self.on_start()
                engine.say(text)
                engine.runAndWait()
            except Exception:
                pass
            finally:
                self.last_end = time.time()
                self.busy.clear()
                self.on_end()


# ------------------------------------------------------------------ escuchar

def find_model():
    here = config.app_dir()
    for path in (os.path.join(here, "model-es"), os.path.join(here, "_internal", "model-es"),
                 os.path.join(os.getcwd(), "model-es")):
        if os.path.isdir(os.path.join(path, "am")):
            return path
    return None


class Listener:
    """Escucha el micrófono todo el tiempo y entrega cada frase terminada a on_text."""

    def __init__(self, speaker, on_text, on_level=None):
        self.speaker = speaker
        self.on_text = on_text
        self.on_level = on_level or (lambda v: None)
        self.enabled = False
        self.ready = False
        self.error = None
        self._audio = queue.Queue()
        self._stop = False

    def start(self):
        threading.Thread(target=self._run, daemon=True).start()

    def _callback(self, indata, frames, time_info, status):
        self._audio.put(bytes(indata))

    def _run(self):
        try:
            import sounddevice as sd
            from vosk import KaldiRecognizer, Model, SetLogLevel
            SetLogLevel(-1)
            path = find_model()
            if not path:
                self.error = "No encuentro la carpeta model-es con el modelo de voz."
                return
            model = Model(path)
            rec = KaldiRecognizer(model, 16000)
            self.ready = True
            with sd.RawInputStream(samplerate=16000, blocksize=4000, dtype="int16",
                                   channels=1, callback=self._callback):
                while not self._stop:
                    try:
                        data = self._audio.get(timeout=0.5)
                    except queue.Empty:
                        continue
                    if not self.enabled or self.speaker.is_speaking():
                        # no me escucho a mí mismo
                        self._drain()
                        rec.Reset()
                        continue
                    try:
                        peak = max(abs(int.from_bytes(data[i:i + 2], "little", signed=True))
                                   for i in range(0, len(data), 64))
                        self.on_level(min(1.0, peak / 12000.0))
                    except Exception:
                        pass
                    if rec.AcceptWaveform(data):
                        text = json.loads(rec.Result()).get("text", "").strip()
                        if text:
                            self.on_text(text)
        except Exception as e:
            self.error = "No pude usar el micrófono: %s" % e

    def _drain(self):
        try:
            while True:
                self._audio.get_nowait()
        except queue.Empty:
            pass
