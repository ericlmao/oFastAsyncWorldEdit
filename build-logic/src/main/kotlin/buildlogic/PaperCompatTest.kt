package buildlogic

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit

/** Limits how many servers run at the same time. */
abstract class ServerSlot : BuildService<BuildServiceParameters.None>

/**
 * Boots a real Paper server twice with FAWE and the compatibility test plugin. The first boot edits worlds, the second one checks
 * what was saved and runs with the vector API. Running this task accepts the Minecraft EULA for the test server.
 */
@DisableCachingByDefault(because = "Runs a server")
abstract class PaperCompatTest : DefaultTask() {

    @get:Input
    abstract val minecraftVersion: Property<String>

    @get:Input
    abstract val paperBuild: Property<Int>

    /** Package segment of the adapter FAWE must choose. */
    @get:Input
    abstract val adapterPackage: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val plugins: ConfigurableFileCollection

    @get:Nested
    abstract val launcher: Property<JavaLauncher>

    /** Server jars and the libraries they unpack, shared by all runs. */
    @get:Internal
    abstract val cache: DirectoryProperty

    @get:Internal
    abstract val serverDirectory: DirectoryProperty

    @get:Internal
    abstract val offline: Property<Boolean>

    @get:OutputDirectory
    abstract val reports: DirectoryProperty

    @TaskAction
    fun run() {
        val jar = serverJar()
        val directory = serverDirectory.get().asFile
        directory.deleteRecursively()
        writeConfiguration(directory)
        val problems = boot(directory, jar, "edit") + boot(directory, jar, "verify")
        if (problems.isNotEmpty()) {
            throw GradleException("Paper ${minecraftVersion.get()}:\n" + problems.joinToString("\n") { "- $it" })
        }
    }

    private fun writeConfiguration(directory: File) {
        directory.mkdirs()
        File(directory, "server.properties").writeText(
            """
            server-ip=127.0.0.1
            server-port=0
            online-mode=false
            level-type=minecraft\:flat
            level-seed=1
            view-distance=3
            simulation-distance=3
            spawn-protection=0
            sync-chunk-writes=false
            pause-when-empty-seconds=-1
            max-tick-time=-1
            """.trimIndent()
        )
        File(directory, "plugins/bStats").mkdirs()
        File(directory, "plugins/bStats/config.yml").writeText("enabled: false\n")
        File(directory, "plugins/FastAsyncWorldEdit").mkdirs()
        writeFaweConfiguration(directory, vector = false)
    }

    private fun writeFaweConfiguration(directory: File, vector: Boolean) {
        File(directory, "plugins/FastAsyncWorldEdit/config.yml").writeText(
            """
            enabled-components:
              snapshot-update-notifications: false
              release-update-notifications: false
            experimental:
              use-vector-api: $vector
            """.trimIndent()
        )
    }

    private fun boot(directory: File, jar: File, phase: String): List<String> {
        val vector = phase == "verify"
        writeFaweConfiguration(directory, vector)
        val report = reports.file("TEST-${minecraftVersion.get()}-$phase.xml").get().asFile
        report.delete()
        val log = File(directory, "$phase.log")
        val java = launcher.get().executablePath.asFile
        val command = buildList {
            add(java.path)
            addAll(listOf("-Xms512M", "-Xmx1536M", "-XX:ActiveProcessorCount=3"))
            if (vector) {
                add("--add-modules=jdk.incubator.vector")
            }
            add("-Dcom.mojang.eula.agree=true")
            add("-Ddisable.watchdog=true")
            add("-Dpaper.disableStartupVersionCheck=true")
            add("-Dterminal.jline=false")
            add("-Dterminal.ansi=false")
            add("-DbundlerRepoDir=${cache.dir("server-${minecraftVersion.get()}-${paperBuild.get()}").get().asFile}")
            add("-Dfawe.compat.phase=$phase")
            add("-Dfawe.compat.result=$report")
            add("-Dfawe.compat.adapter=${adapterPackage.get()}")
            addAll(listOf("-jar", jar.path, "--nogui"))
            plugins.forEach { add("--add-plugin=$it") }
        }
        val problems = mutableListOf<String>()
        val process = ProcessBuilder(command).directory(directory).redirectErrorStream(true).redirectOutput(log).start()
        process.outputStream.close()
        try {
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                val threads = File(directory, "$phase-threads.txt")
                ProcessBuilder("${java.parent}/jcmd", "${process.pid()}", "Thread.print")
                    .redirectErrorStream(true).redirectOutput(threads).start().waitFor(20, TimeUnit.SECONDS)
                problems += "$phase did not finish within $TIMEOUT_MINUTES minutes, see $threads"
            }
        } finally {
            process.descendants().forEach(ProcessHandle::destroyForcibly)
            process.destroyForcibly()
        }
        if (!report.exists()) {
            problems += "$phase wrote no report, see $log"
        } else {
            FAILURE.findAll(report.readText()).forEach { problems += "$phase: ${it.groupValues[1]}, see $report" }
        }
        log.useLines { lines -> lines.filter(BAD_LOG_LINE::containsMatchIn).take(20).forEach { problems += "$phase log: $it" } }
        return problems
    }

    private fun serverJar(): File {
        val version = minecraftVersion.get()
        val build = paperBuild.get()
        val jar = cache.file("paper-$version-$build.jar").get().asFile
        if (jar.exists()) {
            return jar
        }
        if (offline.get()) {
            throw GradleException("Paper $version build $build is not cached and Gradle is offline")
        }
        jar.parentFile.mkdirs()
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
        val metadata = client.send(
            request("https://fill.papermc.io/v3/projects/paper/versions/$version/builds/$build"),
            HttpResponse.BodyHandlers.ofString()
        )
        if (metadata.statusCode() != 200) {
            throw GradleException("Could not find Paper $version build $build: ${metadata.body()}")
        }
        val downloads = (JsonSlurper().parseText(metadata.body()) as Map<*, *>)["downloads"] as Map<*, *>
        val download = downloads["server:default"] as Map<*, *>
        val expected = (download["checksums"] as Map<*, *>)["sha256"] as String
        val temporary = Files.createTempFile(jar.parentFile.toPath(), "paper", ".tmp")
        try {
            val response = client.send(request(download["url"] as String), HttpResponse.BodyHandlers.ofFile(temporary))
            val actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(temporary)))
            if (response.statusCode() != 200 || actual != expected) {
                throw GradleException("Download of Paper $version build $build failed: ${response.statusCode()}, SHA-256 $actual")
            }
            Files.move(temporary, jar.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return jar
    }

    private fun request(url: String): HttpRequest =
        HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "gradle-paper-compat-test").build()

    private companion object {
        const val TIMEOUT_MINUTES = 10L
        val FAILURE = Regex("""<testcase [^>]*name="([^"]*)"[^>]*><failure""")

        // Problems FAWE or the server only log
        val BAD_LOG_LINE = Regex(
            listOf(
                "NoSuchMethodError",
                "NoSuchFieldError",
                "NoClassDefFoundError",
                "AbstractMethodError",
                "IncompatibleClassChangeError",
                "IllegalAccessError",
                "Regeneration via adapter failed",
                "Error occurred on relighting",
                "Could not load a Bukkit adapter",
            ).joinToString("|")
        )
    }

}
