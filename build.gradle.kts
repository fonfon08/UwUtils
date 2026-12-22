import java.io.File

plugins {
    java
    id("gg.essential.loom") version "0.10.0.+"
    id("dev.architectury.architectury-pack200") version "0.1.3"
}

group = "xyz.uwutils"
version = "1.0.1"

val asmVersion = "9.7.1"

java { toolchain.languageVersion.set(JavaLanguageVersion.of(8)) }

loom {
    forge {
        pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter())
        mixinConfig("uwutils.mixins.json")
    }
    mixin { defaultRefmapName.set("uwutils.refmap.json") }
    runConfigs {
        "client" {
            isIdeConfigGenerated = true
            programArgs("--tweakClass", "org.spongepowered.asm.launch.MixinTweaker", "--mixin", "uwutils.mixins.json")
        }
    }
}

repositories {
    mavenCentral()
    maven("https://repo.spongepowered.org/repository/maven-public/")
}

val embed: Configuration by configurations.creating
val asm9: Configuration by configurations.creating
val relocator: SourceSet by sourceSets.creating
configurations.implementation.get().extendsFrom(embed)

relocator.java.srcDir("tools/relocate")

// Forge 1.8.9 brings asm-debug-all 5.0.3 on the compile classpath; the runtime
// transformer is written against ASM 9 because Lunar's baked classes are Java 17
// bytecode. ASM 9 is relocated under xyz.uwutils.runtime.asm after remapping.
configurations.named("compileClasspath") {
    exclude(group = "org.ow2.asm", module = "asm-debug-all")
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")
    embed(files("libs/mixin-0.7.11-SNAPSHOT.jar"))

    compileOnly("org.ow2.asm:asm:$asmVersion")
    compileOnly("org.ow2.asm:asm-tree:$asmVersion")

    asm9("org.ow2.asm:asm:$asmVersion")
    asm9("org.ow2.asm:asm-tree:$asmVersion")
    asm9("org.ow2.asm:asm-commons:$asmVersion")
    asm9("org.ow2.asm:asm-analysis:$asmVersion")

    "relocatorImplementation"("org.ow2.asm:asm:$asmVersion")
    "relocatorImplementation"("org.ow2.asm:asm-tree:$asmVersion")
    "relocatorImplementation"("org.ow2.asm:asm-commons:$asmVersion")
    "relocatorImplementation"("org.ow2.asm:asm-analysis:$asmVersion")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("mcmod.info") { expand("version" to project.version) }
}
tasks.withType<JavaCompile> { options.encoding = "UTF-8" }

tasks.jar {
    from(embed.map { if (it.isDirectory) it else zipTree(it) }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF", "LICENSE.txt")
        exclude("META-INF/services/javax.annotation.processing.Processor")
    }
    manifest.attributes(
        "TweakClass" to "org.spongepowered.asm.launch.MixinTweaker",
        "TweakOrder" to "0",
        "MixinConfigs" to "uwutils.mixins.json",
        "FMLCorePluginContainsFMLMod" to "true",
        "ForceLoadAsMod" to "true"
    )
}

tasks.named<org.gradle.jvm.tasks.Jar>("remapJar") {
    archiveFileName.set("UwUtilsClient.jar")
    dependsOn(tasks.named(relocator.classesTaskName))
    val archiveFileProvider = archiveFile
    doLast {
        // The final artifact must not link against whatever ASM the host
        // launcher happens to carry: rewrite org/objectweb/asm references and
        // add the ASM 9 tree under xyz/uwutils/runtime/asm/. Idempotent.
        val archive = archiveFileProvider.get().asFile
        val asmJars = asm9.files.joinToString(File.pathSeparator) { it.absolutePath }
        project.javaexec {
            classpath = relocator.output + relocator.runtimeClasspath
            mainClass.set("Relocate")
            args("jar", archive.absolutePath, asmJars)
        }
    }
}
