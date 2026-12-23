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
    maven("https://maven.terraformersmc.com/releases/")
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
    modCompileOnly("com.terraformersmc:modmenu:${property("modmenu_version")}")
}

configurations.named("compileClasspath") {
    resolutionStrategy.force("net.fabricmc:sponge-mixin:0.15.4+mixin.0.8.7")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVer)
}

val extraMixinsList = buildList {
    add("LevelChunkSectionFluidMixin")
    add("EntityFluidSkipMixin")
    when (mcVersion) {
        "1.20.1" -> {
            add("explosion.ExplosionAccessor")
            add("explosion.ExplosionRaycastMixin")
            add("explosion.ExplosionLithiumBridgeMixin")
            add("explosion.ExplosionSeenMixin")
        }
        "1.21.1" -> {
            add("explosion.PrimedTntAccessor")
            add("explosion.ExplosionAccessor")
            add("explosion.ExplosionRaycastMixin")
            add("explosion.ExplosionLithiumBridgeMixin")
            add("explosion.ExplosionSeenMixin")
            add("explosion.ExplosionDamageCalcMixin")
            add("explosion.ExplosionSeenDedupeMixin")
            add("gale.MobSensorMixin")
        }
        else -> {
            add("explosion.PrimedTntAccessor")
            add("explosion.ServerExplosionMixin")
            add("gale.MobSensorMixin")
        }
    }
}

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to modVersion,
        "mc_version" to mcVersion,
        "mc_range" to mcRange,
        "java_compat" to "JAVA_$javaVer",
        "java_version" to javaVer.toString(),
        "refmap_line" to "",
        "extra_mixins" to extraMixinsList.joinToString("") { ",\n    \"$it\"" }
    )
    inputs.properties(props)
    exclude("META-INF/mods.toml", "META-INF/neoforge.mods.toml")
    filesMatching(listOf("fabric.mod.json", "nephritis-build.properties", "nephritis.mixins.json")) {
        expand(props)
    }
}
