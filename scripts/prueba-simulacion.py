"""Comprueba el arranque, la telemetría y el cierre en Linux con Python 3."""

import os
from pathlib import Path
from queue import Empty, Queue
import re
import signal
import socket
import subprocess
from threading import Thread
from time import monotonic, sleep


class Consola:
    def __init__(self, argumentos, nombre):
        self.nombre = nombre
        self.proceso = subprocess.Popen(
            argumentos,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
        )
        self.pendientes = Queue()
        self.historial = []
        Thread(target=self._leer, daemon=True).start()

    def _leer(self):
        for linea in self.proceso.stdout:
            linea = linea.rstrip()
            print(f"[{self.nombre}] {linea}", flush=True)
            self.pendientes.put(linea)
        self.pendientes.put(None)

    def esperar(self, patron, cantidad=1):
        limite = monotonic() + 10
        while sum(re.fullmatch(patron, linea) is not None for linea in self.historial) < cantidad:
            try:
                linea = self.pendientes.get(timeout=max(0, limite - monotonic()))
            except Empty as error:
                raise AssertionError(f"{self.nombre}: falta {patron}") from error
            if linea is None:
                raise AssertionError(f"{self.nombre}: terminó mientras esperaba {patron}")
            self.historial.append(linea)
        return next(linea for linea in self.historial if re.fullmatch(patron, linea))

    def enviar(self, orden):
        self.proceso.stdin.write(orden + "\n")
        self.proceso.stdin.flush()

    def cerrar(self):
        if self.proceso.poll() is None:
            self.proceso.terminate()
            try:
                self.proceso.wait(timeout=8)
            except subprocess.TimeoutExpired:
                self.proceso.kill()
                self.proceso.wait(timeout=3)


def comprobar_fin_del_hijo(pid):
    limite = monotonic() + 5
    while monotonic() < limite:
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            print(f"PID {pid} del simulador desaparecido")
            return
        sleep(0.05)
    raise AssertionError(f"El simulador {pid} sigue vivo")


def comprobar_puerto_ocupado(lanzador):
    with socket.socket() as reserva:
        reserva.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        reserva.bind(("127.0.0.1", 5000))
        reserva.listen()
        broker = Consola([str(lanzador), "--simulated"], "puerto ocupado")
        try:
            pid = int(broker.esperar(r"PID del simulador: \d+").split()[-1])
            broker.esperar("Simulador detenido correctamente")
            if broker.proceso.wait(timeout=8) == 0:
                raise AssertionError("El broker debía fallar con el puerto TCP ocupado")
            comprobar_fin_del_hijo(pid)
        finally:
            broker.cerrar()


def main():
    proyecto = Path(__file__).resolve().parents[1]
    distribucion = proyecto / "build/install/TelloMissionControlHub"
    lanzador = distribucion / "bin/TelloMissionControlHub"
    jdk = os.environ.get("JAVA_HOME")
    java = str(Path(jdk) / "bin/java") if jdk else "java"
    cliente = [java, "-cp", str(distribucion / "lib/*"), "client.TelloClientKt"]
    comprobar_puerto_ocupado(lanzador)
    consolas = []

    try:
        broker = Consola([str(lanzador), "--simulated"], "broker")
        consolas.append(broker)
        pid = int(broker.esperar(r"PID del simulador: \d+").split()[-1])
        broker.esperar("Broker iniciado en el puerto 5000")

        usuario_a = Consola(cliente, "A")
        consolas.append(usuario_a)
        usuario_a.esperar("WELCOME")
        usuario_a.esperar("EVENT:TELEMETRY;bat=100;h=0", cantidad=2)
        usuario_a.enviar("PING")
        usuario_a.esperar("PONG")
        usuario_a.enviar("REQUEST_TURN")
        usuario_a.esperar("TURN_GRANTED")

        usuario_b = Consola(cliente, "B")
        consolas.append(usuario_b)
        usuario_b.esperar("WELCOME")
        usuario_b.enviar("REQUEST_TURN")
        usuario_b.esperar("WAITING:1")
        usuario_a.enviar("RELEASE_TURN")
        usuario_a.esperar("TURN_RELEASED")
        usuario_b.esperar("EVENT:TURN_ACTIVE")
        usuario_b.esperar("EVENT:TELEMETRY;bat=100;h=0", cantidad=2)

        for usuario in (usuario_a, usuario_b):
            usuario.enviar("QUIT")
            usuario.esperar("BYE")
            if usuario.proceso.wait(timeout=5) != 0:
                raise AssertionError(f"{usuario.nombre}: el cliente terminó con error")

        broker.proceso.send_signal(signal.SIGTERM)
        broker.esperar("Simulador detenido correctamente")
        broker.proceso.wait(timeout=8)
        comprobar_fin_del_hijo(pid)
    finally:
        for consola in reversed(consolas):
            consola.cerrar()


if __name__ == "__main__":
    main()
