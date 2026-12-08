rootProject.name = "better-boat-movement"

pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.kikugie.dev/releases")
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.9"
}

stonecutter {
    kotlinController = true
    centralScript = "build.gradle.kts"
    shared {
        version("26.1-fabric", "26.1")
        version("26.1-neoforge", "26.1")
        version("26.3-fabric", "26.3")
        version("26.3-neoforge", "26.3")
        version("26.4-fabric", "26.4")
        version("26.4-neoforge", "26.4")
        vcsVersion = "26.1-fabric"
    }
    create("mod")
}

include(":paper")
