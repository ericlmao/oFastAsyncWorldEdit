import buildlogic.MinecraftTarget
import buildlogic.minecraftTargets
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import me.modmuss50.mpp.ReleaseType

plugins {
    `java-library`
    id("buildlogic.platform")
    alias(libs.plugins.mod.publish.plugin)
}

project.description = "Bukkit"

// The jar needs their group and version, which are unknown before they are evaluated
evaluationDependsOn(":worldedit-core")
evaluationDependsOn(":worldedit-libs:core")
evaluationDependsOn(":worldedit-libs:bukkit")

platform {
    kind = buildlogic.WorldEditKind.Plugin
    includeClasspath = true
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
    maven {
        // mirroring + caching from unstable third-party repositories for community plugins (partially limited by routing rules)
        // (currently Residence, GriefPrevention, GriefDefender, Towny)
        name = "IntellectualSites Repository"
        url = uri("https://repo.intellectualsites.dev/repository/maven-all/")
    }
    maven {
        name = "OSS Sonatype Snapshots"
        url = uri("https://oss.sonatype.org/content/repositories/snapshots/")
    }
    flatDir { dir(File("src/main/resources")) }
}

java {
    // The Paper API requires Java 25, but keep the API usable for plugins which target Java 21
    disableAutoTargetJvm()
}

val localImplementation = configurations.create("localImplementation") {
    description = "Dependencies used locally, but provided by the runtime Bukkit implementation"
    isCanBeConsumed = false
    isCanBeResolved = false
}
configurations["compileOnly"].extendsFrom(localImplementation)
configurations["testImplementation"].extendsFrom(localImplementation)

val adapters = configurations.create("adapters") {
    description = "Adapters to include in the JAR"
    isCanBeConsumed = false
    isCanBeResolved = true
}

allprojects {
    configurations.configureEach {
        resolutionStrategy {
            capabilitiesResolution {
                withCapability("org.lz4:lz4-java") {
                    select(candidates.first {
                        (it.id as org.gradle.api.artifacts.component.ModuleComponentIdentifier).group == "at.yawk.lz4"
                    })
                }
            }
        }
    }
}

dependencies {
    api(project(":worldedit-core"))
    api(project(":worldedit-libs:bukkit"))

    localImplementation(libs.paperApi) {
        exclude("junit", "junit")
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    localImplementation(platform(libs.log4j.bom)) {
        because("Paper provides Log4J (sort of, not in API, implicitly part of server)")
    }
    localImplementation(libs.log4j.api)

    compileOnly(libs.vault) { isTransitive = false }
    compileOnly(libs.dummypermscompat) {
        exclude("com.github.MilkBowl", "VaultAPI")
    }
    implementation(libs.bstats.bukkit) { isTransitive = false }
    implementation(libs.bstats.base) { isTransitive = false }
    implementation(libs.fastutil)

    minecraftTargets.forEach {
        "adapters"(project(":worldedit-bukkit:adapters:adapter-${it.id}", configuration = "adapterElements"))
    }
    compileOnly(libs.worldguard) {
        exclude("com.sk89q.worldedit", "worldedit-bukkit")
        exclude("com.sk89q.worldedit", "worldedit-core")
        exclude("com.sk89q.worldedit.worldedit-libs", "bukkit")
        exclude("com.sk89q.worldedit.worldedit-libs", "core")
    }
    compileOnly(libs.griefprevention) { isTransitive = false }
    compileOnly(libs.griefdefender) { isTransitive = false }
    compileOnly(libs.residence) { isTransitive = false }
    compileOnly(libs.towny) { isTransitive = false }
    compileOnly(libs.plotsquared.bukkit) { isTransitive = false }
    compileOnly(libs.plotsquared.core) { isTransitive = false }
    compileOnly(libs.guice)

    // Third party
    implementation(libs.serverlib)
    implementation(libs.paster) { isTransitive = false }
    api(libs.lz4Java) { isTransitive = false }
    api(libs.sparsebitset) { isTransitive = false }
    api(libs.parallelgzip) { isTransitive = false }
    compileOnly(libs.adventureApi)
    compileOnlyApi(libs.checkerqual)

    // Tests
    testImplementation(libs.mockito.core)
    testImplementation(libs.adventureApi)
    testImplementation(libs.checkerqual)
}

tasks.named<Copy>("processResources") {
    val internalVersion = project.ext["internalVersion"]
    inputs.property("internalVersion", internalVersion)
    filesMatching("plugin.yml") {
        expand(mapOf("internalVersion" to internalVersion))
    }
    // The list of adapters for BukkitImplLoader
    from(rootProject.layout.projectDirectory.file(MinecraftTarget.MANIFEST)) {
        rename { "fawe-adapters.json" }
    }
}

tasks.named<ShadowJar>("shadowJar") {
    archiveFileName.set("${rootProject.name}-Paper-${project.version}.${archiveExtension.getOrElse("jar")}")
    // Set both: adding to the property would drop the runtime classpath, which is only its default
    configurations = listOf(project.configurations.runtimeClasspath.get(), adapters)
    manifest {
        attributes("paperweight-mappings-namespace" to "mojang")
    }
}

configurations.consumable("pluginJar") {
    description = "The plugin jar for the compatibility tests"
    outgoing.artifact(tasks.named("shadowJar"))
}

tasks.withType<ShadowJar>().configureEach {
    // In tandem with not bundling log4j, we shouldn't relocate base package here.
    // relocate("org.apache.logging", "com.sk89q.worldedit.log4j")
    relocate("org.antlr.v4", "com.sk89q.worldedit.antlr4")
    relocate("org.bstats", "com.sk89q.worldedit.bstats")
    relocate("net.royawesome.jlibnoise", "com.sk89q.worldedit.jlibnoise")
    relocate("org.incendo.serverlib", "com.fastasyncworldedit.serverlib")
    relocate("com.intellectualsites.paster", "com.fastasyncworldedit.paster")
    relocate("com.zaxxer", "com.fastasyncworldedit.core.math")
    relocate("org.anarres", "com.fastasyncworldedit.core.internal.io")

    val taskCoordinates = "$group:$name"
    dependencies {
        exclude(dependency(taskCoordinates))

        include(dependency(":worldedit-core"))
        include(dependency(":worldedit-libs:bukkit"))
        // Purposefully not included, we assume (even though no API exposes it) that Log4J will be present at runtime
        // If it turns out not to be true for Paper, our only official platform, this can be uncommented.
        // include(dependency("org.apache.logging.log4j:log4j-api"))
        include(dependency("org.antlr:antlr4-runtime"))

        exclude(dependency(taskCoordinates))
        // ZSTD does not work if relocated. https://github.com/luben/zstd-jni/issues/189 Use not latest as it can be difficult
        // to obtain latest ZSTD lib
        include(dependency(libs.zstd))
        include(dependency(libs.bstats.bukkit))
        include(dependency(libs.bstats.base))
        include(dependency("com.sk89q.lib:jlibnoise"))
        include(dependency(libs.serverlib))
        include(dependency(libs.paster))
        include(dependency(libs.lz4Java))
        include(dependency(libs.sparsebitset))
        include(dependency(libs.parallelgzip))
    }
    minecraftTargets.forEach {
        val adapter = "${rootProject.group}:adapter-${it.id}"
        dependencies {
            include(dependency(adapter))
        }
        minimize {
            exclude(dependency(adapter))
        }
    }
}

tasks.named("assemble").configure {
    dependsOn("shadowJar")
}

publishMods {
    displayName.set("${project.version}")
    version.set("${project.version}")
    type.set(ReleaseType.STABLE)
    changelog.set(System.getenv("RELEASE_CHANGELOG")
            ?: "The changelog is available on GitHub: https://github.com/IntellectualSites/FastAsyncWorldEdit/releases/tag/${project.version}")

    val common = modrinthOptions {
        accessToken = providers.environmentVariable("MODRINTH_TOKEN")
        projectId = "z4HZZnLr"
        projectDescription = providers.fileContents(rootProject.layout.projectDirectory.file("README.md")).asText
    }

    modrinth {
        from(common)
        file = tasks.named<ShadowJar>("shadowJar").flatMap { it.archiveFile }
        // Keep curseforge-game-versions in .github/workflows/upload-release-assets.yml in sync
        minecraftVersions = minecraftTargets.flatMap { it.minecraft }
        modLoaders = listOf("paper")
    }

    // dryRun.set(true) // For testing
}

configure<PublishingExtension> {
    publications.named<MavenPublication>("maven") {
        from(components["java"])
    }
}
