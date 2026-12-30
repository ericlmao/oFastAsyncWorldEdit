import buildlogic.PaperCompatTest
import buildlogic.ServerSlot
import buildlogic.minecraftTargets

/*
 * A plugin that edits worlds through FAWE and checks the result with the Bukkit API, and one task per supported Minecraft version
 * that runs it on a real Paper server. Not part of "check", as every version takes a few minutes.
 */
plugins {
    java
    id("buildlogic.common")
    id("buildlogic.common-java")
}

repositories {
    maven {
        name = "PaperMC"
        url = uri("https://repo.papermc.io/repository/maven-public/")
    }
    maven {
        name = "EngineHub Repository"
        url = uri("https://maven.enginehub.org/repo/")
    }
    mavenCentral()
}

java {
    disableAutoTargetJvm()
}

val fawePlugin = configurations.create("fawePlugin") {
    description = "The FAWE jar to test"
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    compileOnly(project(":worldedit-core"))
    compileOnly(project(":worldedit-bukkit"))
    compileOnly(libs.paperApi)
    "fawePlugin"(project(":worldedit-bukkit", configuration = "pluginJar"))
}

tasks.named("javadoc") {
    enabled = false
}

// Tests an already built jar instead: -PfaweJar=<path>
val faweJar = providers.gradleProperty("faweJar").orNull?.let { files(rootProject.file(it)) } ?: files(fawePlugin)

// Servers need a lot of memory, so run one at a time
val serverSlot = gradle.sharedServices.registerIfAbsent("paperServer", ServerSlot::class) {
    maxParallelUsages = 1
}

val compatTest = tasks.register("compatTest") {
    description = "Tests FAWE on a real server of every supported Minecraft version."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
}

minecraftTargets.forEach { target ->
    val test = tasks.register<PaperCompatTest>("compatTest-${target.id}") {
        description = "Tests FAWE on a Paper ${target.server} server."
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        usesService(serverSlot)
        minecraftVersion = target.server
        paperBuild = target.paperBuild
        adapterPackage = target.packageSegment
        launcher = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
        }
        plugins.from(faweJar, tasks.named("jar"))
        cache = gradle.gradleUserHomeDir.resolve("caches/fawe-compat-test")
        serverDirectory = layout.buildDirectory.dir("compat-test/${target.id}")
        reports = layout.buildDirectory.dir("test-results/compat-test/${target.id}")
        offline = gradle.startParameter.isOffline
    }
    compatTest {
        dependsOn(test)
    }
}
