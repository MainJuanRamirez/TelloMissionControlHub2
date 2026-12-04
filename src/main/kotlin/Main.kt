package org.example

//TIP To <b>Run</b> code, press <shortcut actionId="Run"/> or
// click the <icon src="AllIcons.Actions.Execute"/> icon in the gutter.

fun main() {
    println("================================")
    println("   TELLO MISSION CONTROL HUB")
    println("================================")
    println("Iniciando servidor Broker...")

    val droneIp = "192.168.10.1"
    val commandPort = 8889
    val telemetryPort = 8890

    println("IP del dron: $droneIp")
    println("Puerto de comandos: $commandPort")
    println("Puerto de telemetría: $telemetryPort")

    println("Configuración cargada correctamente.")
}
