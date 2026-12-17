"""Comprueba el arranque, la caducidad y el cierre en Linux con Python 3."""

import base64
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
from queue import Empty, Queue
import re
import secrets
import signal
import socket
import ssl
import subprocess
from tempfile import TemporaryDirectory
from threading import Thread
from time import monotonic, sleep
from urllib.request import urlopen


class Consola:
    # Leo la salida en paralelo para poder esperar un mensaje concreto.
    def __init__(self, argumentos, nombre, entorno):
        self.nombre = nombre
        self.proceso = subprocess.Popen(
            argumentos,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
            env=entorno,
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


def comprobar_puerto_ocupado(lanzador, entorno):
    # Ocupo el puerto para probar que el simulador también se cierra si falla el arranque.
    with socket.socket() as reserva:
        reserva.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        reserva.bind(("127.0.0.1", 5000))
        reserva.listen()
        broker = Consola([str(lanzador), "--simulated"], "puerto ocupado", entorno)
        try:
            pid = int(broker.esperar(r"PID del simulador: \d+").split()[-1])
            broker.esperar("Simulador detenido correctamente")
            if broker.proceso.wait(timeout=8) == 0:
                raise AssertionError("El broker debía fallar con el puerto TCP ocupado")
            comprobar_fin_del_hijo(pid)
        finally:
            broker.cerrar()


def comprobar_caducidad(titular, siguiente, solicitud):
    # Dejo pasar todo el turno sin escribir en ningún cliente para comprobar la espera en la cola.
    siguiente.esperar("EVENT:TURN_ACTIVE", cantidad=2, timeout=70)
    transcurrido = monotonic() - solicitud
    if transcurrido < 60:
        raise AssertionError(f"El turno caducó antes de tiempo ({transcurrido:.2f} s)")
    titular.enviar("RELEASE_TURN")
    titular.esperar("ERROR:NOT_ACTIVE", cantidad=2)
    print(f"Turno reasignado tras {transcurrido:.2f} s sin mensajes de los clientes")


def consultar(recurso):
    with urlopen(f"http://127.0.0.1:8090/api/v1/{recurso}", timeout=5) as respuesta:
        assert respuesta.status == 200 and respuesta.headers.get_content_type() == "application/json"
        cuerpo = json.load(respuesta)
    print(f"HTTP {recurso}: {json.dumps(cuerpo)}", flush=True)
    return cuerpo


def comprobar_watchdog(broker, pid, titular, otro_cliente, identificador_titular, identificador_otro):
    # Pauso el simulador para cortar la telemetría y dejo el servidor encendido.
    activo = r"\[WATCHDOG\] Telemetría activa"
    broker.esperar(activo)
    titular.enviar("COMMAND:takeoff")
    titular.esperar("RESULT:ok")
    titular.esperar("EVENT:TELEMETRY;bat=100;h=50")
    titular.enviar("FIESTA")
    titular.esperar(r"Espera a ver h=0 después de aterrizar y escribe FIESTA otra vez\.")
    titular.enviar("COMMAND:baile")
    titular.esperar("BAILE_COMPLETADO")
    assert [entry["command"] for entry in consultar("history")["entries"]][-3:] == ["cw 45", "ccw 90", "cw 45"]
    broker.esperar(r"\[SIMULADOR\] Posición simulada: x=0 cm, y=0 cm, altura=50 cm, rumbo=0°", cantidad=2)
    # Avanza, gira a la derecha y vuelve a avanzar. El segundo avance cambia de eje.
    for numero, orden in enumerate(("forward 30", "cw 90", "forward 20"), start=5):
        titular.enviar("COMMAND:" + orden)
        titular.esperar("RESULT:ok", cantidad=numero)
    broker.esperar(r"\[SIMULADOR\] Posición simulada: x=30 cm, y=20 cm, altura=50 cm, rumbo=90°")
    # Guardo la altura anterior a la pausa para distinguirla de una nueva lectura a cero.
    muestra_activa = consultar("telemetry")
    assert muestra_activa["status"] == "active" and muestra_activa["sample"]["heightCm"] == 50
    os.kill(pid, signal.SIGSTOP)
    try:
        broker.esperar(r"\[WATCHDOG\] 5 segundos sin telemetría")
        caducada = consultar("telemetry")
        assert caducada["status"] == "stale" and caducada["sample"]["heightCm"] == 50
        # A recibió un aviso de revocación en la liberación inicial y otro al perder la señal.
        titular.esperar("EVENT:TURN_REVOKED", cantidad=2)
        assert consultar("queue") == {"pilot": None, "waiting": [identificador_titular]}
        historial_anterior = consultar("history")
        assert [entrada["command"] for entrada in historial_anterior["entries"]][-7:] == [
            "takeoff", "cw 45", "ccw 90", "cw 45", "forward 30", "cw 90", "forward 20"
        ]
        titular.enviar("COMMAND:forward 30")
        titular.esperar("ERROR:TELEMETRY_UNAVAILABLE")
        otro_cliente.enviar("REQUEST_TURN")
        otro_cliente.esperar("WAITING:2")
        assert consultar("queue") == {"pilot": None, "waiting": [identificador_titular, identificador_otro]}
        assert consultar("history") == historial_anterior
    finally:
        # Reanudo el simulador aunque falle una comprobación para que pueda cerrarse normalmente.
        os.kill(pid, signal.SIGCONT)

    broker.esperar(activo, cantidad=2)
    broker.esperar(r"\[WATCHDOG\] Aterrizaje simulado confirmado")
    # El simulador vuelve a informar altura cero. Esperamos una línea nueva, no las del arranque.
    broker.esperar("Telemetría: batería=100 %, altura=0 cm", cantidad=2)
    recuperada = consultar("telemetry")
    assert recuperada["status"] == "active" and recuperada["sample"]["heightCm"] == 0
    hora_recuperada = datetime.fromisoformat(recuperada["sample"]["receivedAt"].replace("Z", "+00:00"))
    hora_caducada = datetime.fromisoformat(caducada["sample"]["receivedAt"].replace("Z", "+00:00"))
    assert hora_recuperada > hora_caducada
    titular.esperar("EVENT:TURN_ACTIVE", cantidad=3)
    assert consultar("queue") == {"pilot": identificador_titular, "waiting": [identificador_otro]}
    titular.enviar("COMMAND:battery?")
    titular.esperar("RESULT:100", cantidad=2)
    ejecuciones = consultar("history")["entries"]
    nuevas = ejecuciones[len(historial_anterior["entries"]):]
    assert [(entrada["clientId"], entrada["command"]) for entrada in nuevas] == [
        ("watchdog", "land"), (identificador_titular, "battery?")
    ]
    print("Watchdog: aterrizaje simulado confirmado antes de recuperar el turno")


def comprobar_desconexion_del_piloto(broker, piloto, siguiente, confirmaciones, lecturas_en_suelo):
    piloto.enviar("COMMAND:takeoff")
    broker.esperar("Telemetría: batería=100 %, altura=50 cm", cantidad=lecturas_en_suelo - 1)
    piloto.cerrar()
    broker.esperar(r"\[WATCHDOG\] Aterrizaje simulado confirmado", cantidad=confirmaciones)
    broker.esperar("Telemetría: batería=100 %, altura=0 cm", cantidad=lecturas_en_suelo)
    assert consultar("telemetry")["sample"]["heightCm"] == 0
    cola = consultar("queue")
    assert cola["waiting"] == []
    if siguiente is None:
        assert cola["pilot"] is None
    else:
        siguiente.esperar("EVENT:TURN_ACTIVE")
        assert cola["pilot"] is not None
    assert consultar("history")["entries"][-1]["clientId"] == "watchdog"
    print("Desconexión del piloto: aterrizaje confirmado y cola actualizada")


def preparar_tls(carpeta, keytool):
    # Genero certificados temporales para probar la conexión sin usar los archivos de la demo.
    broker = str(carpeta / "broker.p12")
    certificado = str(carpeta / "broker.crt")
    confianza = str(carpeta / "confianza.p12")
    password = secrets.token_urlsafe(24)
    entorno = dict(os.environ, TELLO_TLS_KEYSTORE=broker, TELLO_TLS_KEYSTORE_PASSWORD=password,
                   TELLO_TLS_TRUSTSTORE=confianza, TELLO_TLS_TRUSTSTORE_PASSWORD=password)
    generar = ["-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-storetype", "PKCS12",
               "-keystore", broker, "-dname", "CN=Tello Broker Prueba",
               "-ext", "SAN=IP:127.0.0.1", "-validity", "1"]
    exportar = ["-exportcert", "-rfc", "-keystore", broker, "-file", certificado]
    importar = ["-importcert", "-noprompt", "-storetype", "PKCS12", "-keystore", confianza,
                "-file", certificado]
    for operacion in (generar, exportar, importar):
        subprocess.run(
            [keytool, *operacion, "-alias", "tello-broker", "-storepass:env", "TELLO_TLS_KEYSTORE_PASSWORD"],
            env=entorno, check=True, timeout=15, stdout=subprocess.DEVNULL,
        )
    return entorno, certificado


def comprobar_rechazos_tls(certificado):
    destino = ("127.0.0.1", 5000)
    # Un comando claro en el puerto TLS no debe llegar al manejador de comandos.
    with socket.create_connection(destino, timeout=3) as conexion:
        conexion.sendall(b"PING\n")
        respuesta = conexion.recv(1024)
        assert b"WELCOME" not in respuesta and b"PONG" not in respuesta
        assert respuesta == b"" or respuesta[0] == 21  # Tipo de registro de alerta TLS.
    print("TCP en texto plano rechazado")

    escenarios = [
        (ssl.create_default_context(cafile=certificado), "otro.example"),
        (ssl.create_default_context(), "127.0.0.1"),
    ]
    for contexto, nombre in escenarios:
        with socket.create_connection(destino, timeout=3) as conexion:
            try:
                with contexto.wrap_socket(conexion, server_hostname=nombre):
                    pass
            except ssl.SSLCertVerificationError:
                print(f"Certificado rechazado en la prueba de {nombre}")
                continue
        raise AssertionError(f"Se aceptó un certificado no válido para {nombre}")


def preparar_cuentas(carpeta):
    # Genero dos contraseñas y al servidor le paso solo sus sales y resúmenes.
    passwords = {usuario: secrets.token_urlsafe(24) for usuario in ("alumno-a", "alumno-b")}
    entries = []
    for usuario, password in passwords.items():
        salt = secrets.token_bytes(16)
        digest = hashlib.sha256(salt + password.encode("utf-8")).digest()
        entries.append({
            "username": usuario,
            "saltBase64": base64.b64encode(salt).decode("ascii"),
            "hashBase64": base64.b64encode(digest).decode("ascii"),
        })
    archivo = carpeta / "cuentas.json"
    archivo.write_text(json.dumps(entries), encoding="utf-8")
    return archivo, passwords


def comprobar_rechazos_auth(certificado):
    contexto = ssl.create_default_context(cafile=certificado)
    intentos = [
        b"REQUEST_TURN\n",
        b'AUTH:{"username":"alumno-a","password":"incorrecta"}\n',
        b'AUTH:{"username":"desconocido","password":"incorrecta"}\n',
        b"AUTH:{\n",
        b"X" * 4097,
    ]
    for intento in intentos:
        with socket.create_connection(("127.0.0.1", 5000), timeout=3) as conexion:
            with contexto.wrap_socket(conexion, server_hostname="127.0.0.1") as tls:
                with tls.makefile("rb") as respuestas:
                    tls.sendall(intento)
                    assert respuestas.readline() == b"ERROR:AUTH_FAILED\n"
                    assert respuestas.readline() == b""
    # Una línea a medio escribir también debe terminar en cierre, sin enviar un saludo.
    with socket.create_connection(("127.0.0.1", 5000), timeout=7) as conexion:
        with contexto.wrap_socket(conexion, server_hostname="127.0.0.1") as tls:
            with tls.makefile("rb") as respuestas:
                tls.sendall(b"AUTH:{")
                assert respuestas.readline() == b"ERROR:AUTH_FAILED\n"
                assert respuestas.readline() == b""
    print("Seis intentos de autenticación rechazados sin enviar avisos ni conceder turnos")


def main():
    proyecto = Path(__file__).resolve().parents[1]
    distribucion = proyecto / "build/install/TelloMissionControlHub"
    lanzador = distribucion / "bin/TelloMissionControlHub"
    jdk = os.environ.get("JAVA_HOME")
    java = str(Path(jdk) / "bin/java") if jdk else "java"
    keytool = str(Path(jdk) / "bin/keytool") if jdk else "keytool"
    # En la prueba leo el saludo en la consola sin abrir una ventana en el escritorio.
    cliente = [java, "-Djava.awt.headless=true", "-cp", str(distribucion / "lib/*"), "client.TelloClientKt"]
    with TemporaryDirectory(prefix="tello-tls-") as carpeta:
        entorno, certificado = preparar_tls(Path(carpeta), keytool)
        archivo, passwords = preparar_cuentas(Path(carpeta))
        entorno["TELLO_ACCOUNTS_FILE"] = str(archivo)
        probar_recorrido(lanzador, cliente, entorno, certificado, passwords)


# El orden es el mismo que en la demo: abrir, entrar, pedir turno, volar y cerrar.
def probar_recorrido(lanzador, cliente, entorno, certificado, passwords):
    # Estas consolas hacen lo mismo que las tres pestañas del README: abren un servidor
    # y dos clientes. El script les escribe comandos y compara las respuestas.
    comprobar_puerto_ocupado(lanzador, entorno)
    consolas = []

    try:
        broker = Consola([str(lanzador), "--simulated"], "broker", entorno)
        consolas.append(broker)
        pid = int(broker.esperar(r"PID del simulador: \d+").split()[-1])
        broker.esperar(r"Broker iniciado en el puerto 5000 \(TLS\)")
        comprobar_rechazos_tls(certificado)
        comprobar_rechazos_auth(certificado)
        assert consultar("queue") == {"pilot": None, "waiting": []}
        assert consultar("history") == {"entries": []}

        datos_a = dict(entorno, TELLO_USERNAME="alumno-a", TELLO_PASSWORD=passwords["alumno-a"])
        usuario_a = Consola(cliente, "A", datos_a)
        consolas.append(usuario_a)
        usuario_a.esperar(r"Canal seguro establecido \(TLSv1\.[23]\)\.")
        usuario_a.esperar(r"Autenticación correcta\.")
        usuario_a.esperar("WELCOME")
        usuario_a.esperar("EVENT:TELEMETRY;bat=100;h=0")
        sleep(1.5)
        usuario_a.enviar("FIESTA")
        usuario_a.esperar("¡Turno de aplausos concedido! ¡Gracias por su atención!")
        usuario_a.enviar("PING")
        usuario_a.esperar("PONG")
        # Si la palabra hubiera llegado al servidor, habría contestado con un error antes del PONG.
        assert "ERROR:UNKNOWN_COMMAND" not in usuario_a.historial
        assert consultar("queue") == {"pilot": None, "waiting": []}
        assert consultar("history") == {"entries": []}
        assert usuario_a.historial.count("EVENT:TELEMETRY;bat=100;h=0") == 1
        usuario_a.enviar("TELEMETRIA")
        usuario_a.esperar("EVENT:TELEMETRY;bat=100;h=0", cantidad=2)
        usuario_a.enviar("REQUEST_TURN")
        usuario_a.esperar("TURN_GRANTED")
        usuario_a.esperar("EVENT:TURN_ACTIVE")

        datos_b = dict(entorno, TELLO_USERNAME="alumno-b", TELLO_PASSWORD=passwords["alumno-b"])
        usuario_b = Consola(cliente, "B", datos_b)
        consolas.append(usuario_b)
        usuario_b.esperar(r"Canal seguro establecido \(TLSv1\.[23]\)\.")
        usuario_b.esperar(r"Autenticación correcta\.")
        usuario_b.esperar("WELCOME")
        usuario_b.enviar("REQUEST_TURN")
        usuario_b.esperar("WAITING:1")
        cola = consultar("queue")
        assert cola["pilot"] and len(cola["waiting"]) == 1
        usuario_b.enviar("COMMAND:forward 30")
        usuario_b.esperar("ERROR:NOT_ACTIVE")
        assert consultar("history") == {"entries": []}
        usuario_a.enviar("COMMAND:forward 19")
        usuario_a.esperar("ERROR:UNKNOWN_COMMAND")
        usuario_a.enviar("COMMAND:forward 30;TOKEN:00000000-0000-0000-0000-000000000000")
        usuario_a.esperar("ERROR:INVALID_TOKEN")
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
        usuario_b.esperar("EVENT:TELEMETRY;bat=100;h=0")

        usuario_a.enviar("REQUEST_TURN")
        usuario_a.esperar("WAITING:1")
        comprobar_caducidad(usuario_b, usuario_a, solicitud_b)
        comprobar_watchdog(broker, pid, usuario_a, usuario_b, cola["pilot"], cola["waiting"][0])

        usuario_c = Consola(cliente, "C", datos_b)
        consolas.append(usuario_c)
        usuario_c.esperar("WELCOME")
        usuario_c.enviar("REQUEST_TURN")
        usuario_c.esperar("WAITING:2")
        usuario_c.esperar("EVENT:QUEUE_POSITION:2")
        usuario_b.enviar("QUIT")
        usuario_b.esperar("BYE")
        assert usuario_b.proceso.wait(timeout=5) == 0
        usuario_c.esperar("EVENT:QUEUE_POSITION:1")

        comprobar_desconexion_del_piloto(broker, usuario_a, usuario_c, 2, 3)
        comprobar_desconexion_del_piloto(broker, usuario_c, None, 3, 4)

        broker.proceso.send_signal(signal.SIGTERM)
        broker.esperar("Simulador detenido correctamente")
        broker.proceso.wait(timeout=8)
        comprobar_fin_del_hijo(pid)
    finally:
        for consola in reversed(consolas):
            consola.cerrar()


if __name__ == "__main__":
    main()
