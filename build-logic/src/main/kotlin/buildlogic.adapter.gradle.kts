import buildlogic.MinecraftTarget
import buildlogic.getLibrary
import buildlogic.getVersion
import buildlogic.minecraftTargets
import buildlogic.stringyLibs
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import io.papermc.paperweight.userdev.PaperweightUserDependenciesExtension

/*
 * Compiles the shared adapter sources against one Minecraft version. The project name selects the entry in
 * gradle/minecraft-versions.json, see worldedit-bukkit/adapters/README.md.
 */
plugins {
    `java-library`
    id("buildlogic.common")
    id("buildlogic.common-java")
    id("com.gradleup.shadow")
    id("io.papermc.paperweight.userdev")
}

val adapters: Directory = rootProject.layout.projectDirectory.dir("worldedit-bukkit/adapters")
val allTargets = minecraftTargets
val target = allTargets.singleOrNull { "adapter-${it.id}" == project.name }
    ?: throw GradleException("${project.name} is not listed in ${MinecraftTarget.MANIFEST}")
val sharedPackage = "com.fastasyncworldedit.bukkit.nms"

repositories {
    maven {
        name = "EngineHub Repository"
        url = uri("https://maven.enginehub.org/repo/")
    }
    maven {
        name = "PaperMC"
        url = uri("https://repo.papermc.io/repository/maven-public/")
    }
    mavenCentral()
}

sourceSets {
    main {
        java.setSrcDirs(
            listOf(adapters.dir("shared/src/main/java").asFile) +
                    MinecraftTarget.seamDirectories(adapters.dir("compat").asFile, target, allTargets)
        )
        resources.setSrcDirs(emptyList<File>())
    }
    test {
        java.setSrcDirs(listOf(adapters.dir("shared/src/test/java").asFile))
        resources.setSrcDirs(emptyList<File>())
    }
}

// LeafPile brings another version of SnakeYAML than Bukkit uses
configurations.named("testRuntimeClasspath") {
    exclude(group = "org.yaml", module = "snakeyaml")
}

dependencies {
    the<PaperweightUserDependenciesExtension>().paperDevBundle(target.devBundle)
    implementation(project(":worldedit-bukkit"))
    testRuntimeOnly(stringyLibs.getLibrary("snakeyaml"))
    constraints {
        //Reduces the amount of libraries Gradle and IntelliJ need to resolve
        implementation("net.kyori:adventure-bom") {
            version { strictly(stringyLibs.getVersion("adventure").strictVersion) }
            because("Ensure a consistent version of adventure is used.")
        }
    }
}

java {
    // Required when we de-sync release option and declared Java versions.
    disableAutoTargetJvm()
}

tasks.named<Javadoc>("javadoc") {
    enabled = false
}

// Every version has the same class names, so each one gets its own package in the plugin jar.
val relocatedJar = tasks.register<ShadowJar>("relocatedJar") {
    description = "Moves the adapter classes into the package for Minecraft ${target.id}."
    group = LifecycleBasePlugin.BUILD_GROUP
    archiveClassifier = "relocated"
    from(sourceSets.main.map { it.output })
    configurations = emptyList()
    relocate(sharedPackage, "$sharedPackage.${target.packageSegment}")
}

configurations.consumable("adapterElements") {
    description = "The adapter classes for the plugin jar, without dependencies."
    outgoing.artifact(relocatedJar)
}
