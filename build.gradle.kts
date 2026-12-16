// Define cómo se compila el proyecto y qué archivos arrancan el broker y el cliente.
plugins {
    application
    kotlin("jvm") version "2.4.20"
}

group = "org.example"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

// Las corrutinas permiten atender varias tareas. La biblioteca JSON prepara mensajes y respuestas.
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
}

kotlin {
    // Con esto se usa Java 21 para compilar, aunque el equipo tenga instaladas otras versiones.
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}

application {
    mainClass.set("server.MainKt")
}

// Este comando abre solo el cliente y le conecta la entrada del teclado de esta terminal.
tasks.register<JavaExec>("runClient") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("client.TelloClientKt")
    standardInput = System.`in`
}
