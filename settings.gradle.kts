// Da nombre al proyecto y permite que Gradle encuentre la versión de Java requerida.
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
// Usamos este nombre en las carpetas y lanzadores que genera la distribución.
rootProject.name = "TelloMissionControlHub"