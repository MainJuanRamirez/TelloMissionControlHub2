"""Comprueba el arranque, la caducidad y el cierre en Linux con Python 3."""

from datetime import datetime
import json
import os
from pathlib import Path
from queue import Empty, Queue
import re
import signal
import socket
import subprocess
from threading import Thread
from time import monotonic, sleep
from urllib.request import urlopen


class Consola:
    # Leemos la salida de cada programa en paralelo para poder esperar un mensaje concreto.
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

    def esperar(self, patron, cantidad=1, timeout=10):
        limite = monotonic() + timeout
        while sum(re.fullmatch(patron, linea) is not None for linea in self.historial) < cantidad:
            try:
                linea = self.pendientes.get(timeout=max(0, limite - monotonic()))
            except Empty as error:
                raise TimeoutError(f"{self.nombre}: falta {patron}") from error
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
    # Ocupamos el puerto a propósito para comprobar que el simulador también se cierra al fallar.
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


def comprobar_caducidad(titular, siguiente, solicitud):
    limite = solicitud + 70
    while monotonic() < limite:
        # El tiempo de inactividad TCP es de 30 s. PING conserva ambas conexiones
        # durante la prueba y no renueva el turno.
        titular.enviar("PING")
        siguiente.enviar("PING")
        try:
            siguiente.esperar(
                "EVENT:TURN_ACTIVE", cantidad=2, timeout=min(10, max(0, limite - monotonic()))
            )
        except TimeoutError:
            continue

        transcurrido = monotonic() - solicitud
        if transcurrido < 60:
            raise AssertionError(f"El turno caducó antes de tiempo ({transcurrido:.2f} s)")
        titular.enviar("RELEASE_TURN")
        titular.esperar("ERROR:NOT_ACTIVE", cantidad=2)
        print(f"Turno reasignado por caducidad tras {transcurrido:.2f} s")
        return

    raise AssertionError("El siguiente cliente no recibió el turno por caducidad")


def consultar(recurso):
    with urlopen(f"http://127.0.0.1:8090/api/v1/{recurso}", timeout=5) as respuesta:
        assert respuesta.status == 200 and respuesta.headers.get_content_type() == "application/json"
        cuerpo = json.load(respuesta)
    print(f"HTTP {recurso}: {json.dumps(cuerpo)}", flush=True)
    return cuerpo


def comprobar_watchdog(broker, pid):
    # Pausar solo el simulador deja de producir muestras sin apagar el servidor que las vigila.
    activo = r"\[WATCHDOG\] Telemetría activa"
    broker.esperar(activo)
    muestra_activa = consultar("telemetry")
    assert muestra_activa["status"] == "active"
    os.kill(pid, signal.SIGSTOP)
    try:
        broker.esperar(r"\[WATCHDOG\] 5 segundos sin telemetría")
        caducada = consultar("telemetry")
        assert caducada["status"] == "stale" and caducada["sample"]["batteryPercent"] == 100
    finally:
        os.kill(pid, signal.SIGCONT)

    broker.esperar(activo, cantidad=2)
    recuperada = consultar("telemetry")
    assert recuperada["status"] == "active"
    hora_recuperada = datetime.fromisoformat(recuperada["sample"]["receivedAt"].replace("Z", "+00:00"))
    hora_caducada = datetime.fromisoformat(caducada["sample"]["receivedAt"].replace("Z", "+00:00"))
    assert hora_recuperada > hora_caducada
    print("Watchdog: la telemetría caducó y volvió a estar activa")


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
        assert consultar("queue") == {"pilot": None, "waiting": []}
        assert consultar("history") == {"entries": []}

        usuario_a = Consola(cliente, "A")
        consolas.append(usuario_a)
        usuario_a.esperar("WELCOME")
        usuario_a.esperar("EVENT:TELEMETRY;bat=100;h=0", cantidad=2)
        usuario_a.enviar("PING")
        usuario_a.esperar("PONG")
        usuario_a.enviar("REQUEST_TURN")
        usuario_a.esperar("TURN_GRANTED")
        usuario_a.esperar("EVENT:TURN_ACTIVE")

        usuario_b = Consola(cliente, "B")
        consolas.append(usuario_b)
        usuario_b.esperar("WELCOME")
        usuario_b.enviar("REQUEST_TURN")
        usuario_b.esperar("WAITING:1")
        cola = consultar("queue")
        assert cola["pilot"] and len(cola["waiting"]) == 1
        usuario_b.enviar("COMMAND:battery?")
        usuario_b.esperar("ERROR:NOT_ACTIVE")
        assert consultar("history") == {"entries": []}
        usuario_a.enviar("COMMAND:battery?")
        usuario_a.esperar("RESULT:100")
        usuario_a.enviar("COMMAND:height?")
        usuario_a.esperar("RESULT:0cm")
        entradas = consultar("history")["entries"]
        assert [entrada["command"] for entrada in entradas] == ["battery?", "height?"]
        assert all(entrada["clientId"] == cola["pilot"] for entrada in entradas)
        assert entradas[0]["id"] != entradas[1]["id"]
        horas = [datetime.fromisoformat(entrada["executedAt"].replace("Z", "+00:00")) for entrada in entradas]
        assert horas == sorted(horas)

        solicitud_b = monotonic()
        usuario_a.enviar("RELEASE_TURN")
        usuario_a.esperar("TURN_RELEASED")
        usuario_b.esperar("EVENT:TURN_ACTIVE")
        assert consultar("queue") == {"pilot": cola["waiting"][0], "waiting": []}
        usuario_b.esperar("EVENT:TELEMETRY;bat=100;h=0", cantidad=2)

        usuario_a.enviar("REQUEST_TURN")
        usuario_a.esperar("WAITING:1")
        comprobar_caducidad(usuario_b, usuario_a, solicitud_b)
        comprobar_watchdog(broker, pid)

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
