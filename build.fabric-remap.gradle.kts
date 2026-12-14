plugins {
    java
    id("net.fabricmc.fabric-loom-remap")
}

val mcVersion = property("mc_version") as String
val javaVer = (property("java_version") as String).toInt()
val modVersion = property("mod_version") as String
val mcRange = property("mc_range") as String

group = property("maven_group") as String
version = "$modVersion+mc$mcVersion-fabric"
base.archivesName.set(property("archives_base_name") as String)

java.toolchain.languageVersion.set(JavaLanguageVersion.of(javaVer))

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
}

loom {
    runs {
        named("client") {
            runDir("run")
        }
        named("server") {
            runDir("run")
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$mcVersion")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${property("fabric_loader_version")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    compileOnly(files(rootProject.file("libs/nalim.jar")))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVer)
}

val includeRedstoneMixins = mcVersion == "1.20.1" || mcVersion == "1.21.1"

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to modVersion,
        "mc_version" to mcVersion,
        "mc_range" to mcRange,
        "java_compat" to "JAVA_$javaVer",
        "java_version" to javaVer.toString(),
        "refmap_line" to "",
        "extra_mixins" to if (includeRedstoneMixins) ",\n    \"RedStoneWireBlockAccessorMixin\",\n    \"RedStoneWireBlockMixin\"" else ""
    )
    inputs.properties(props)
    exclude("META-INF/mods.toml", "META-INF/neoforge.mods.toml")
    filesMatching(listOf("fabric.mod.json", "nephritis-build.properties", "nephritis.mixins.json")) {
        expand(props)
    }
}

tasks.named<Jar>("jar") {
    exclude("one/nalim/**")
}
