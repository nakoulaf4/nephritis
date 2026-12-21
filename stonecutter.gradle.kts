import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("dev.kikugie.stonecutter")
    id("net.neoforged.moddev") version "2.0.150" apply false
    id("net.neoforged.moddev.legacyforge") version "2.0.150" apply false
    id("net.fabricmc.fabric-loom-remap") version "1.20.2" apply false
    id("net.fabricmc.fabric-loom") version "1.20.2" apply false
}

stonecutter active "1.20.1-forge"

stonecutter parameters {
    val loader = current.project.substringAfterLast('-')
    constants.match(loader, "forge", "neoforge", "fabric")
}

tasks.register("buildRustNative") {
    doLast {
        val os = org.gradle.internal.os.OperatingSystem.current()
        val arch = System.getProperty("os.arch", "").lowercase()
        val rustDir = file("rust/nephritis_native")
        val (srcName, destDir) = when {
            os.isWindows && (arch.contains("amd64") || arch.contains("x86_64")) ->
                "nephritis_native.dll" to file("src/main/resources/assets/nephritis/natives/windows")
            os.isLinux && (arch.contains("amd64") || arch.contains("x86_64")) ->
                "libnephritis_native.so" to file("src/main/resources/assets/nephritis/natives/linux")
            os.isLinux && (arch.contains("aarch64") || arch.contains("arm64")) ->
                "libnephritis_native.so" to file("src/main/resources/assets/nephritis/natives/linux-aarch64")
            os.isMacOsX && (arch.contains("aarch64") || arch.contains("arm64")) ->
                "libnephritis_native.dylib" to file("src/main/resources/assets/nephritis/natives/macos-aarch64")
            os.isMacOsX ->
                "libnephritis_native.dylib" to file("src/main/resources/assets/nephritis/natives/macos")
            else -> throw GradleException("Unsupported native build host: $os / $arch")
        }
        val proc = ProcessBuilder("cargo", "build", "--release")
            .directory(rustDir)
            .inheritIO()
            .start()
        val exit = proc.waitFor()
        if (exit != 0) throw GradleException("cargo build --release failed with exit code $exit")
        destDir.mkdirs()
        file("rust/nephritis_native/target/release/$srcName").copyTo(File(destDir, srcName), overwrite = true)
    }
}

val modVersion = property("mod_version") as String
val networkResources = layout.buildDirectory.dir("networkResources")
val buildNetworkNative = tasks.register("buildNetworkNative") {
    group = "build"
    description = "Build the standalone Panama network codecs for the current host."
    val crate = file("rust/nephritis_net")
    inputs.files(fileTree(crate) { exclude("target/**") })
    outputs.dir(networkResources)
    doLast {
        val os = org.gradle.internal.os.OperatingSystem.current()
        val platform = when {
            os.isWindows -> "windows"
            os.isLinux -> "linux"
            os.isMacOsX -> "macos"
            else -> throw GradleException("Unsupported network native host: $os")
        } + when (System.getProperty("os.arch").lowercase()) {
            "aarch64", "arm64" -> "-aarch64"
            "amd64", "x86_64" -> ""
            else -> throw GradleException("Unsupported network native architecture")
        }
        val name = System.mapLibraryName("nephritis_net")
        val proc = ProcessBuilder("cargo", "build", "--locked", "--release", "--target-dir", "target")
            .directory(crate).inheritIO().start()
        if (proc.waitFor() != 0) throw GradleException("Network native build failed")
        val output = networkResources.get().dir("assets/nephritis/natives/$platform").asFile
        output.mkdirs()
        crate.resolve("target/release/$name").copyTo(output.resolve(name), overwrite = true)
    }
}

subprojects {
    tasks.withType<ProcessResources>().matching { it.name == "processResources" }.configureEach {
        if (providers.gradleProperty("withNetworkNative").isPresent) {
            dependsOn(buildNetworkNative)
            from(networkResources)
        }
        from(rootProject.file("LICENSES.md"))
        from(rootProject.file("LICENSE"))
        from(rootProject.file("licenses/network")) { into("licenses/network") }
    }
}

val mcBranches = listOf(
    Triple("1.20.1", "forge", ">=1.20 <=1.20.1"),
    Triple("1.21.1", "neoforge", ">=1.21 <=1.21.1"),
    Triple("1.21.4", "neoforge", ">=1.21.4 <=1.21.4"),
    Triple("1.21.5", "neoforge", ">=1.21.5 <=1.21.5"),
    Triple("1.21.8", "neoforge", ">=1.21.8 <=1.21.8"),
    Triple("1.21.10", "neoforge", ">=1.21.10 <=1.21.10"),
    Triple("1.21.11", "neoforge", ">=1.21.11 <1.22"),
    Triple("26.1.2", "neoforge", ">=26.1 <26.2")
)

tasks.register("buildAllReleases") {
    group = "build"
    description = "Builds merged universal JARs (Forge/NeoForge + Fabric) for all supported Minecraft versions."
    dependsOn(subprojects.map { "${it.path}:build" })
    doLast {
        val releasesDir = layout.buildDirectory.dir("releases").get().asFile
        if (releasesDir.exists()) releasesDir.deleteRecursively()
        releasesDir.mkdirs()

        val jarsByTarget = mutableMapOf<String, File>()
        for (sub in subprojects) {
            val libsDir = sub.layout.buildDirectory.dir("libs").get().asFile
            val expectedName = "nephritis-$modVersion+mc${sub.name}.jar"
            val jarFile = File(libsDir, expectedName)
            if (!jarFile.isFile) {
                throw GradleException("Expected production JAR $expectedName in $libsDir")
            }
            jarsByTarget[sub.name] = jarFile
        }

        val shaLines = mutableListOf<String>()
        val logoFile = file("src/main/resources/logo.png")
        for ((mcVer, forgeLoader, fabricMcRange) in mcBranches) {
            val fabricJar = jarsByTarget["$mcVer-fabric"] ?: continue
            val forgeJar = jarsByTarget["$mcVer-$forgeLoader"] ?: continue
            val outJar = File(releasesDir, "nephritis-$modVersion+mc$mcVer-universal.jar")
            val fabricEntry = "META-INF/jars/nephritis-$modVersion+mc$mcVer-fabric.jar"
            val forgeEntry = "META-INF/jarjar/nephritis-$modVersion+mc$mcVer-$forgeLoader.jar"

            ZipOutputStream(outJar.outputStream().buffered()).use { zip ->
                fun putText(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                fun putFile(name: String, file: File) {
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }

                putText(
                    "META-INF/MANIFEST.MF",
                    "Manifest-Version: 1.0\n" +
                        "FMLModType: GAMELIBRARY\n" +
                        "Automatic-Module-Name: me.nakoulaf4.nephritis.universal\n\n"
                )
                putText(
                    "fabric.mod.json",
                    """
                    {
                      "schemaVersion": 1,
                      "id": "nephritis_universal",
                      "version": "$modVersion",
                      "name": "Nephritis",
                      "description": "Entity-focused server and client performance mod for Minecraft.",
                      "authors": ["nakoulaf4"],
                      "license": "GPL-3.0-only",
                      "icon": "logo.png",
                      "environment": "*",
                      "depends": {
                        "fabricloader": ">=0.16.0",
                        "minecraft": "$fabricMcRange"
                      },
                      "jars": [
                        { "file": "$fabricEntry" }
                      ],
                      "custom": {
                        "modmenu": {
                          "badges": ["library"]
                        }
                      }
                    }
                    """.trimIndent() + "\n"
                )
                putText(
                    "META-INF/jarjar/metadata.json",
                    """
                    {
                      "jars": [
                        {
                          "identifier": {
                            "group": "me.nakoulaf4.nephritis",
                            "artifact": "nephritis-$mcVer-$forgeLoader"
                          },
                          "version": {
                            "range": "[$modVersion,)",
                            "artifactVersion": "$modVersion"
                          },
                          "path": "$forgeEntry",
                          "isObfuscated": ${forgeLoader == "forge"}
                        }
                      ]
                    }
                    """.trimIndent() + "\n"
                )
                if (logoFile.isFile) putFile("logo.png", logoFile)
                putFile(fabricEntry, fabricJar)
                putFile(forgeEntry, forgeJar)
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(outJar.readBytes())
                .joinToString("") { "%02x".format(it) }
            shaLines.add("$digest  ${outJar.name}")
        }
        File(releasesDir, "SHA256SUMS.txt").writeText(shaLines.joinToString("\n") + "\n", Charsets.UTF_8)
    }
}
