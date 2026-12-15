pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        maven("https://maven.neoforged.net/releases/") { name = "NeoForged" }
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie" }
        maven("https://maven.minecraftforge.net/") { name = "Forge" }
        maven("https://repo.spongepowered.org/repository/maven-public/") { name = "Sponge" }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.kikugie.stonecutter") version "0.10.1"
}

rootProject.name = "nephritis"
rootProject.buildFileName = "stonecutter.gradle.kts"

stonecutter {
    create(rootProject) {
        version("1.20.1-forge", "1.20.1").buildscript("build.forge.gradle.kts")
        version("1.20.1-fabric", "1.20.1").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.1-neoforge", "1.21.1").buildscript("build.neoforge.gradle.kts")
        version("1.21.1-fabric", "1.21.1").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.4-neoforge", "1.21.4").buildscript("build.neoforge.gradle.kts")
        version("1.21.4-fabric", "1.21.4").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.5-neoforge", "1.21.5").buildscript("build.neoforge.gradle.kts")
        version("1.21.5-fabric", "1.21.5").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.8-neoforge", "1.21.8").buildscript("build.neoforge.gradle.kts")
        version("1.21.8-fabric", "1.21.8").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.10-neoforge", "1.21.10").buildscript("build.neoforge.gradle.kts")
        version("1.21.10-fabric", "1.21.10").buildscript("build.fabric-remap.gradle.kts")
        version("1.21.11-neoforge", "1.21.11").buildscript("build.neoforge.gradle.kts")
        version("1.21.11-fabric", "1.21.11").buildscript("build.fabric-remap.gradle.kts")
        version("26.1.2-neoforge", "26.1.2").buildscript("build.neoforge.gradle.kts")
        version("26.1.2-fabric", "26.1.2").buildscript("build.fabric.gradle.kts")

        vcsVersion = "1.20.1-forge"
    }
}
