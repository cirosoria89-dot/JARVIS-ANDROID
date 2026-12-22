# -*- coding: utf-8 -*-
"""J.A.R.V.I.S. para Windows: ventana azul holográfica, voz en español y escucha con "Jarvis"."""

import math
import queue
import re
import threading
import time
import tkinter as tk

import brain
import commands
import config
import understanding
import voice

BG = "#02060d"
BLUE = "#00d9ff"
BLUE_DIM = "#0a5a73"
PANEL = "#06131d"
WHITE = "#d8f6ff"
RED = "#ff4d5e"


class JarvisApp:
    def __init__(self, root):
        self.root = root
        root.title("J.A.R.V.I.S.")
        root.configure(bg=BG)
        root.geometry("980x640")
        root.minsize(760, 520)

        self.ui_q = queue.Queue()
        self.history = []
        self.name = config.get("name")
        self.awaiting_name = not self.name
        self.awaiting_until = 0.0
        self.state = "REPOSO"
        self.level = 0.0
        self.angle = 0.0
        self.busy = False

        self.speaker = voice.Speaker()
        self.speaker.on_start = lambda: self.ui_q.put(("state", "HABLANDO"))
        self.speaker.on_end = lambda: self.ui_q.put(("state", "ESCUCHANDO" if self.listener.enabled else "REPOSO"))
        self.listener = voice.Listener(self.speaker, self._heard, lambda v: setattr(self, "level", v))

        self._build()
        self.listener.start()
        self.root.after(60, self._tick)
        self.root.after(800, self._boot)

    # ------------------------------------------------------------ interfaz
    def _build(self):
        top = tk.Frame(self.root, bg=BG)
        top.pack(fill="x", padx=16, pady=(12, 0))
        tk.Label(top, text="J.A.R.V.I.S.", fg=BLUE, bg=BG, font=("Consolas", 20, "bold")).pack(side="left")
        self.status = tk.Label(top, text="● REPOSO", fg=BLUE_DIM, bg=BG, font=("Consolas", 12, "bold"))
        self.status.pack(side="right")

        body = tk.Frame(self.root, bg=BG)
        body.pack(fill="both", expand=True, padx=16, pady=8)

        self.canvas = tk.Canvas(body, width=300, bg=BG, highlightthickness=0)
        self.canvas.pack(side="left", fill="y")

        right = tk.Frame(body, bg=PANEL, highlightbackground=BLUE_DIM, highlightthickness=1)
        right.pack(side="left", fill="both", expand=True, padx=(12, 0))
        self.log = tk.Text(right, bg=PANEL, fg=WHITE, font=("Consolas", 11), wrap="word",
                           bd=0, padx=10, pady=8, state="disabled", insertbackground=BLUE)
        self.log.pack(fill="both", expand=True)
        self.log.tag_configure("jarvis", foreground=BLUE)
        self.log.tag_configure("user", foreground=WHITE)
        self.log.tag_configure("sys", foreground=BLUE_DIM)

        bottom = tk.Frame(self.root, bg=BG)
        bottom.pack(fill="x", padx=16, pady=(0, 14))
        self.entry = tk.Entry(bottom, bg=PANEL, fg=WHITE, insertbackground=BLUE, font=("Consolas", 12),
                              bd=0, highlightbackground=BLUE_DIM, highlightcolor=BLUE, highlightthickness=1)
        self.entry.pack(side="left", fill="x", expand=True, ipady=8)
        self.entry.bind("<Return>", lambda e: self._send())
        self.entry.focus_set()
        tk.Button(bottom, text="ENVIAR", command=self._send, bg=BLUE_DIM, fg=WHITE, bd=0,
                  font=("Consolas", 10, "bold"), padx=14, pady=8, activebackground=BLUE).pack(side="left", padx=(8, 0))
        self.mic_btn = tk.Button(bottom, text="ESCUCHA: APAGADA", command=self._toggle_listen, bg=BLUE_DIM,
                                 fg=WHITE, bd=0, font=("Consolas", 10, "bold"), padx=14, pady=8,
                                 activebackground=BLUE)
        self.mic_btn.pack(side="left", padx=(8, 0))

    def _log(self, who, text):
        self.log.configure(state="normal")
        tag = {"J": "jarvis", "U": "user"}.get(who, "sys")
        prefix = {"J": "JARVIS ▸ ", "U": "TÚ ▸ "}.get(who, "· ")
        self.log.insert("end", prefix + text + "\n\n", tag)
        self.log.see("end")
        self.log.configure(state="disabled")

    def _draw_core(self):
        c = self.canvas
        c.delete("all")
        w = max(c.winfo_width(), 200)
        h = max(c.winfo_height(), 200)
        cx, cy = w / 2, h / 2
        r = min(w, h) * 0.40
        speed = {"HABLANDO": 7, "PENSANDO": 11, "ESCUCHANDO": 3}.get(self.state, 1)
        self.angle = (self.angle + speed) % 360
        pulse = 1 + (0.05 * math.sin(time.time() * 4) if self.state != "REPOSO" else 0)
        pulse += self.level * 0.12
        color = BLUE if self.state != "REPOSO" else BLUE_DIM
        for i, (rr, width, extent, direction) in enumerate(
                [(1.0, 3, 80, 1), (0.82, 2, 120, -1), (0.64, 3, 60, 1), (0.46, 2, 200, -1)]):
            rad = r * rr * pulse
            for k in range(3 if i % 2 == 0 else 2):
                start = self.angle * direction * (1 + i * 0.3) + k * (360 / (3 if i % 2 == 0 else 2))
                c.create_arc(cx - rad, cy - rad, cx + rad, cy + rad, start=start, extent=extent,
                             style="arc", outline=color, width=width)
        core = r * 0.22 * pulse
        c.create_oval(cx - core, cy - core, cx + core, cy + core, fill=color, outline=WHITE, width=2)
        c.create_text(cx, h - 14, text=(self.name or "").upper(), fill=BLUE_DIM, font=("Consolas", 10))

    # ------------------------------------------------------------ ciclo
    def _tick(self):
        try:
            while True:
                kind, value = self.ui_q.get_nowait()
                if kind == "log":
                    self._log(*value)
                elif kind == "state":
                    self._set_state(value)
        except queue.Empty:
            pass
        self.level *= 0.85
        if self.listener.error and not getattr(self, "_err_shown", False):
            self._err_shown = True
            self._log("S", self.listener.error + " Puede seguir escribiéndome.")
        if self.speaker.error and not getattr(self, "_serr_shown", False):
            self._serr_shown = True
            self._log("S", self.speaker.error)
        self._draw_core()
        self.root.after(40, self._tick)

    def _set_state(self, state):
        self.state = state
        colors = {"REPOSO": BLUE_DIM, "ESCUCHANDO": BLUE, "PENSANDO": BLUE, "HABLANDO": WHITE}
        self.status.configure(text="● " + state, fg=colors.get(state, BLUE))

    def _post(self, who, text):
        self.ui_q.put(("log", (who, text)))

    def _reply(self, text):
        self._post("J", text)
        self.speaker.say(text)

    def _boot(self):
        if self.awaiting_name:
            self._reply("Buenos días. Soy Jarvis, su asistente personal. ¿Con quién tengo el gusto?")
        else:
            self._reply("Buenos días, %s. Sistemas en línea." % self.name)
        if not brain.has_key():
            self._post("S", "Para conversar con IA escriba: clave gsk_... (clave gratis de console.groq.com). "
                            "Las órdenes básicas funcionan sin ella.")
        self._post("S", "Pulse ESCUCHA para activar el micrófono y diga «Jarvis» seguido de la orden.")

    def _toggle_listen(self):
        if self.listener.error:
            self._post("S", self.listener.error)
            return
        if not self.listener.ready:
            self._post("S", "Estoy cargando el modelo de voz, un momento.")
            return
        self.listener.enabled = not self.listener.enabled
        self.mic_btn.configure(text="ESCUCHA: ENCENDIDA" if self.listener.enabled else "ESCUCHA: APAGADA",
                               bg=BLUE if self.listener.enabled else BLUE_DIM,
                               fg=BG if self.listener.enabled else WHITE)
        self._set_state("ESCUCHANDO" if self.listener.enabled else "REPOSO")

    def _send(self):
        text = self.entry.get().strip()
        if not text:
            return
        self.entry.delete(0, "end")
        if text.lower().startswith("clave "):
            config.put("groq_key", text[6:].strip())
            self._post("S", "Clave guardada en esta computadora.")
            self._reply("Clave guardada. Ya puedo conversar con usted.")
            return
        self._post("U", text)
        threading.Thread(target=self._handle, args=(text,), daemon=True).start()

    # ------------------------------------------------------------ voz
    def _heard(self, text):
        """Llega una frase del micrófono (hilo de escucha)."""
        if understanding.is_stop(text) and (understanding.wake_command(text) is not None):
            self.root.after(0, self._toggle_listen)
            self._reply("De acuerdo. Dejo de escuchar.")
            return
        command = understanding.wake_command(text)
        if command is None:
            if time.time() < self.awaiting_until:
                command = text            # respuesta a "Dígame"
            elif self.awaiting_name:
                command = text
            else:
                return
        if command is not None and not command.strip():
            self.awaiting_until = time.time() + 10
            self._post("U", "Jarvis")
            self._reply("Dígame." if not self.name else "Dígame, %s." % self.name)
            return
        self.awaiting_until = 0.0
        if command:
            self._post("U", command)
            self._handle(command)

    # ------------------------------------------------------------ cerebro
    def _handle(self, text):
        if self.busy:
            return
        self.busy = True
        self.ui_q.put(("state", "PENSANDO"))
        try:
            self._handle_inner(text)
        except Exception as e:
            self._reply("Ocurrió un error: %s" % e)
        finally:
            self.busy = False
            if not self.speaker.is_speaking():
                self.ui_q.put(("state", "ESCUCHANDO" if self.listener.enabled else "REPOSO"))

    def _handle_inner(self, text):
        if self.awaiting_name:
            name = re.sub(r"^(?:me llamo|mi nombre es|soy|llamame|me dicen|yo soy)\s+", "",
                          text.strip().rstrip(".!"), flags=re.I).strip().title()
            self.name = name[:30] or "señor"
            self.awaiting_name = False
            config.put("name", self.name)
            self._reply("Un placer, %s. Estoy a su disposición." % self.name)
            return

        fixed = understanding.fix_heard(text)
        reply = commands.process(fixed, lambda m: self._reply(m))
        if reply is None:
            alt = understanding.rewrite(fixed)
            if alt:
                reply = commands.process(alt, lambda m: self._reply(m))
        if reply is not None:
            self._reply(reply)
            return

        if not brain.has_key():
            self._reply("Para conversar necesito su clave de Groq. Escríbala así: clave, un espacio y la clave. "
                        "Mientras tanto puedo abrir programas, buscar, calcular, anotar y más.")
            return
        self.history.append({"role": "user", "content": text})
        answer = brain.ask(self.history, self.name) or "No obtuve respuesta."
        m = re.match(r"^\s*CMD:\s*(.+)$", answer, flags=re.I | re.M)
        if m:
            cmd = m.group(1).strip()
            result = commands.process(cmd, lambda x: self._reply(x))
            answer = result or "No pude ejecutar esa orden."
        self.history.append({"role": "assistant", "content": answer})
        self._reply(answer)


def main():
    root = tk.Tk()
    JarvisApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
