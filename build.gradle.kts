plugins {
    application
    kotlin("jvm") version "2.4.20"
}

group = "org.example"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
}

kotlin {
    // Compilo con Java 21 para que la demo use la misma versión en todos los equipos.
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}

application {
    mainClass.set("server.MainKt")
}

// Conecto el teclado de esta terminal al cliente para poder iniciar sesión y enviar órdenes.
tasks.register<JavaExec>("runClient") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("client.TelloClientKt")
    standardInput = System.`in`
}
