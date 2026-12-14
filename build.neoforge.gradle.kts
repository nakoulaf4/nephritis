plugins {
    java
    id("net.neoforged.moddev")
}

val mcVersion = property("mc_version") as String
val javaVer = (property("java_version") as String).toInt()
val modVersion = property("mod_version") as String
val mcRange = property("mc_range") as String
val loaderRange = property("loader_range") as String

group = property("maven_group") as String
version = "$modVersion+mc$mcVersion-neoforge"
base.archivesName.set(property("archives_base_name") as String)

java.toolchain.languageVersion.set(JavaLanguageVersion.of(javaVer))

repositories {
    mavenCentral()
    maven("https://maven.neoforged.net/releases/")
}

neoForge {
    version = property("neoforge_version") as String

    runs {
        register("client") {
            client()
            gameDirectory.set(layout.projectDirectory.dir("run"))
            systemProperty("neoforge.logging.markers", "REGISTRIES")
            systemProperty("neoforge.logging.console.level", "info")
        }
        register("server") {
            server()
            gameDirectory.set(layout.projectDirectory.dir("run"))
            programArgument("--nogui")
            systemProperty("neoforge.logging.markers", "REGISTRIES")
            systemProperty("neoforge.logging.console.level", "info")
        }
    }

    mods {
        register("nephritis") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    compileOnly(files(rootProject.file("libs/nalim.jar")))
}

tasks.withType<JavaExec>().configureEach {
    standardInput = System.`in`
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVer)
}

val includeRedstoneMixins = mcVersion == "1.20.1" || mcVersion == "1.21.1"
val includeFluidMixins = !mcVersion.startsWith("26.")

val extraMixinsList = buildList {
    if (includeFluidMixins) {
        add("LevelChunkSectionFluidMixin")
        add("EntityFluidSkipMixin")
    }
    if (includeRedstoneMixins) {
        add("RedStoneWireBlockAccessorMixin")
        add("RedStoneWireBlockMixin")
    }
}

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to modVersion,
        "mc_version" to mcVersion,
        "mc_range" to mcRange,
        "loader_range" to loaderRange,
        "java_compat" to "JAVA_$javaVer",
        "refmap_line" to "",
        "extra_mixins" to extraMixinsList.joinToString("") { ",\n    \"$it\"" }
    )
    inputs.properties(props)
    exclude("fabric.mod.json", "META-INF/mods.toml")
    filesMatching(listOf("META-INF/neoforge.mods.toml", "nephritis-build.properties", "nephritis.mixins.json")) {
        expand(props)
    }
}

tasks.named<Jar>("jar") {
    manifest.attributes(
        mapOf(
            "Specification-Title" to "Nephritis",
            "Specification-Vendor" to "nakoulaf4",
            "Specification-Version" to modVersion,
            "Implementation-Title" to "nephritis",
            "Implementation-Version" to modVersion,
            "Implementation-Vendor" to "nakoulaf4"
        )
    )
    exclude("one/nalim/**")
}
