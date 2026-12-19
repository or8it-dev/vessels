plugins {
    id("fabric-loom") version "1.16-SNAPSHOT"
    kotlin("jvm") version "2.2.0"
}

val modId = property("mod_id") as String
val modVersion = property("mod_version") as String
val modGroup = property("mod_group") as String
val minecraftVersion = property("minecraft_version") as String
val loaderVersion = property("loader_version") as String
val fabricApiVersion = property("fabric_api_version") as String
val flkVersion = property("flk_version") as String
val veilVersion = property("veil_version") as String

version = modVersion
group = modGroup

base { archivesName.set(modId) }

// Minecraft 1.21.1 runs on Java 21 no matter which JDK Gradle itself is started with.
java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))
kotlin { jvmToolchain(21) }

repositories {
    mavenCentral()
    maven("https://maven.blamejared.com/") { name = "BlameJared (Veil)" }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    // Official Mojang names, so the code reads exactly like the NeoForge version did.
    mappings(loom.officialMojangMappings())

    modImplementation("net.fabricmc:fabric-loader:$loaderVersion")
    modImplementation("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")
    modImplementation("net.fabricmc:fabric-language-kotlin:$flkVersion")

    // Veil is only touched from net.voiddev.vessels.client.*, so a dedicated server never loads its classes.
    modImplementation("foundry.veil:veil-fabric-1.21.1:$veilVersion")
}

tasks.withType<ProcessResources>().configureEach {
    val props = mapOf("version" to modVersion)
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(21) }

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions { freeCompilerArgs.add("-Xjvm-default=all") }
}
