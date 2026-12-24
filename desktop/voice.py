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
    """Habla con las voces de Windows (SAPI). Cada frase se dice por separado y sin trabarse."""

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

    @staticmethod
    def _is_spanish(info):
        info = info.lower()
        return any(k in info for k in ("es-es", "es_es", "es-mx", "es-ar", "spanish", "espa", "helena",
                                        "pablo", "sabina", "raul", "laura", "zira_es"))

    def _start_sapi(self):
        import pythoncom
        import win32com.client
        pythoncom.CoInitialize()
        voice_obj = win32com.client.Dispatch("SAPI.SpVoice")
        chosen = None
        voices = voice_obj.GetVoices()
        for i in range(voices.Count):
            v = voices.Item(i)
            desc = v.GetDescription()
            if self._is_spanish(desc):
                chosen = v
                if "pablo" in desc.lower() or "raul" in desc.lower():
                    break
        if chosen is not None:
            voice_obj.Voice = chosen
        voice_obj.Volume = 100
        voice_obj.Rate = 0

        def speak(text):
            voice_obj.Speak(text)   # espera a que termine de hablar
        return speak

    def _start_pyttsx3(self):
        import pyttsx3

        def speak(text):
            engine = pyttsx3.init()          # motor nuevo por frase: evita que se quede mudo
            for v in engine.getProperty("voices"):
                info = v.name + " " + str(v.id) + " " + " ".join(str(l) for l in (getattr(v, "languages", []) or []))
                if self._is_spanish(info):
                    engine.setProperty("voice", v.id)
                    break
            engine.setProperty("rate", 160)
            engine.setProperty("volume", 1.0)
            engine.say(text)
            engine.runAndWait()
            engine.stop()
        return speak

    def _run(self):
        speak = None
        try:
            speak = self._start_sapi()
        except Exception as e1:
            try:
                speak = self._start_pyttsx3()
            except Exception as e2:
                self.error = "No pude iniciar la voz: %s / %s" % (e1, e2)
        while True:
            text = self.q.get()
            if speak is None:
                continue
            self.busy.set()
            try:
                self.on_start()
                speak(text)
            except Exception as e:
                self.error = "Fallo al hablar: %s" % e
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
