plugins {
    java
    id("net.fabricmc.fabric-loom")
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
    implementation("net.fabricmc:fabric-loader:${property("fabric_loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    compileOnly("com.terraformersmc:modmenu:${property("modmenu_version")}")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVer)
}

val compileNetworkTest = tasks.register<JavaCompile>("compileNetworkTest") {
    source(rootProject.fileTree("bench/network/test") { include("*.java") })
    source(rootProject.fileTree("bench/network/minecraft") { include("*.java") })
    classpath = sourceSets.main.get().runtimeClasspath
    destinationDirectory.set(layout.buildDirectory.dir("networkTests"))
}

val minecraftCodecTest = tasks.register<JavaExec>("minecraftCodecTest") {
    group = "verification"
    description = "Check packet interoperability with the real Minecraft network handlers."
    classpath = files(compileNetworkTest) + sourceSets.main.get().runtimeClasspath
    mainClass.set("me.nakoulaf4.nephritis.network.MinecraftCodecTest")
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dio.netty.leakDetection.level=paranoid")
}

tasks.register<JavaExec>("networkTest") {
    group = "verification"
    dependsOn(minecraftCodecTest)
    description = "Run deterministic network codec and Netty lifecycle tests."
    classpath = files(compileNetworkTest) + sourceSets.main.get().runtimeClasspath
    mainClass.set("me.nakoulaf4.nephritis.network.NetworkTest")
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dio.netty.leakDetection.level=paranoid")
    if (providers.gradleProperty("withNetworkNative").isPresent) args("native")
}

tasks.register<JavaExec>("codecBench") {
    group = "verification"
    description = "Run the standalone codec CPU and allocation measurements with -PwithNetworkNative."
    classpath = files(compileNetworkTest) + sourceSets.main.get().runtimeClasspath
    mainClass.set("me.nakoulaf4.nephritis.network.CodecBench")
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Xms256m", "-Xmx256m")
    providers.gradleProperty("networkTrace").orNull?.let { args(rootProject.file(it).absolutePath) }
}

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to modVersion,
        "mc_version" to mcVersion,
        "mc_range" to mcRange,
        "java_compat" to "JAVA_$javaVer",
        "java_version" to javaVer.toString(),
        "refmap_line" to "",
        "extra_mixins" to ",\n    \"explosion.PrimedTntAccessor\",\n    \"explosion.ServerExplosionMixin\",\n    \"gale.MobSensorMixin\""
    )
    inputs.properties(props)
    exclude("META-INF/mods.toml", "META-INF/neoforge.mods.toml")
    filesMatching(listOf("fabric.mod.json", "nephritis-build.properties", "nephritis.mixins.json")) {
        expand(props)
    }
}
