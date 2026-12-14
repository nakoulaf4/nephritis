import java.io.File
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
val mcBranches = listOf(
    Triple("1.20.1", "forge", ">=1.20 <=1.20.1"),
    Triple("1.21.1", "neoforge", ">=1.21 <=1.21.1"),
    Triple("1.21.4", "neoforge", ">=1.21.4 <=1.21.4"),
    Triple("1.21.11", "neoforge", ">=1.21.11 <1.22"),
    Triple("26.1.2", "neoforge", ">=26.1 <26.2")
)

tasks.register("buildAllReleases") {
    group = "build"
    description = "Builds standalone and merged universal JARs for all supported Minecraft versions and loaders."
    dependsOn(subprojects.map { "${it.path}:build" })
    doLast {
        val standaloneDir = layout.buildDirectory.dir("releases/standalone").get().asFile
        val universalDir = layout.buildDirectory.dir("releases/universal").get().asFile
        standaloneDir.mkdirs()
        universalDir.mkdirs()

        val jarsByTarget = mutableMapOf<String, File>()
        for (sub in subprojects) {
            val libsDir = sub.layout.buildDirectory.dir("libs").get().asFile
            val candidates = libsDir.listFiles()
                ?.filter { it.extension == "jar" && !it.name.endsWith("-sources.jar") && !it.name.endsWith("-dev.jar") }
                .orEmpty()
            val jarFile = candidates.singleOrNull()
                ?: throw GradleException("Expected exactly 1 production JAR in $libsDir, found: ${candidates.map { it.name }}")
            val destName = "nephritis-$modVersion+mc${sub.name}.jar"
            val dest = File(standaloneDir, destName)
            jarFile.copyTo(dest, overwrite = true)
            jarsByTarget[sub.name] = dest
        }

        for ((mcVer, forgeLoader, fabricMcRange) in mcBranches) {
            val fabricJar = jarsByTarget["$mcVer-fabric"] ?: continue
            val forgeJar = jarsByTarget["$mcVer-$forgeLoader"] ?: continue
            val outJar = File(universalDir, "nephritis-$modVersion+mc$mcVer-universal.jar")
            val fabricEntry = "META-INF/jars/${fabricJar.name}"
            val forgeEntry = "META-INF/jarjar/${forgeJar.name}"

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
                      "description": "Server and client performance mod for Minecraft.",
                      "authors": ["nakoulaf4"],
                      "license": "MIT",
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
                putFile(fabricEntry, fabricJar)
                putFile(forgeEntry, forgeJar)
            }
        }
    }
}
