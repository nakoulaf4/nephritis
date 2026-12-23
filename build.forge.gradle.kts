plugins {
    java
    id("net.neoforged.moddev.legacyforge")
}

val mcVersion = property("mc_version") as String
val javaVer = (property("java_version") as String).toInt()
val modVersion = property("mod_version") as String
val mcRange = property("mc_range") as String
val loaderRange = property("loader_range") as String

group = property("maven_group") as String
version = "$modVersion+mc$mcVersion-forge"
base.archivesName.set(property("archives_base_name") as String)

java.toolchain.languageVersion.set(JavaLanguageVersion.of(javaVer))

repositories {
    mavenCentral()
    maven("https://maven.minecraftforge.net/")
    maven("https://repo.spongepowered.org/repository/maven-public/")
}

legacyForge {
    version = property("forge_version") as String

    runs {
        register("client") {
            client()
            gameDirectory.set(layout.projectDirectory.dir("run"))
            systemProperty("forge.logging.markers", "REGISTRIES")
            systemProperty("forge.logging.console.level", "info")
        }
        register("server") {
            server()
            gameDirectory.set(layout.projectDirectory.dir("run"))
            programArgument("--nogui")
            systemProperty("forge.logging.markers", "REGISTRIES")
            systemProperty("forge.logging.console.level", "info")
        }
    }

    mods {
        register("nephritis") {
            sourceSet(sourceSets.main.get())
        }
    }
}

mixin {
    add(sourceSets.main.get(), "nephritis.refmap.json")
    config("nephritis.mixins.json")
}

dependencies {
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
}

tasks.withType<JavaExec>().configureEach {
    standardInput = System.`in`
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVer)
}

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to modVersion,
        "mc_version" to mcVersion,
        "mc_range" to mcRange,
        "loader_range" to loaderRange,
        "java_compat" to "JAVA_$javaVer",
        "refmap_line" to "\"refmap\": \"nephritis.refmap.json\",",
        "extra_mixins" to ",\n    \"LevelChunkSectionFluidMixin\",\n    \"EntityFluidSkipMixin\",\n    \"ForgeHopperExtractHintMixin\",\n    \"explosion.ExplosionAccessor\",\n    \"explosion.ExplosionRaycastMixin\",\n    \"explosion.ExplosionLithiumBridgeMixin\",\n    \"explosion.ExplosionSeenMixin\""
    )
    inputs.properties(props)
    exclude("fabric.mod.json", "META-INF/neoforge.mods.toml")
    filesMatching(listOf("META-INF/mods.toml", "nephritis-build.properties", "nephritis.mixins.json")) {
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
            "Implementation-Vendor" to "nakoulaf4",
            "MixinConfigs" to "nephritis.mixins.json"
        )
    )
}
