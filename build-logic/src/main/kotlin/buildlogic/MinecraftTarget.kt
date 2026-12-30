package buildlogic

import groovy.json.JsonSlurper
import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.File

/**
 * One Minecraft release line FAWE ships a native adapter for. The list lives in `gradle/minecraft-versions.json`, which is the
 * single source of truth for the build, the run tasks, publishing, the compatibility tests and the adapter lookup at runtime.
 */
data class MinecraftTarget(
    /** Release line, for example `26.4`. Also the suffix of the adapter project. */
    val id: String,
    /** Exact Paper dev bundle version the adapter compiles against. */
    val devBundle: String,
    /** Minecraft version the run and compatibility test tasks start. */
    val server: String,
    /** Every Minecraft version this adapter supports. */
    val minecraft: List<String>,
    val minDataVersion: Int,
    val maxDataVersion: Int,
) : Comparable<MinecraftTarget> {

    /** Package segment the shared adapter classes are relocated into, for example `v26_4`. */
    val packageSegment: String = "v" + id.replace('.', '_')

    /** Paper build of the dev bundle. The compatibility tests run the same build. */
    val paperBuild: Int = Regex("""\.build\.(\d+)-""").find(devBundle)?.groupValues?.get(1)?.toInt()
        ?: throw GradleException("Dev bundle '$devBundle' has no build number")

    override fun compareTo(other: MinecraftTarget): Int = compareVersions(id, other.id)

    companion object {
        const val MANIFEST = "gradle/minecraft-versions.json"

        fun compareVersions(left: String, right: String): Int {
            val a = left.split('.').map(String::toInt)
            val b = right.split('.').map(String::toInt)
            for (i in 0 until maxOf(a.size, b.size)) {
                val result = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (result != 0) {
                    return result
                }
            }
            return 0
        }

        fun parse(json: String): List<MinecraftTarget> {
            @Suppress("UNCHECKED_CAST")
            val entries = JsonSlurper().parseText(json) as List<Map<String, Any>>
            return entries.map {
                val dataVersion = it.getValue("dataVersion") as Map<*, *>
                MinecraftTarget(
                    id = it.getValue("id") as String,
                    devBundle = it.getValue("devBundle") as String,
                    server = it.getValue("server") as String,
                    minecraft = (it.getValue("minecraft") as List<*>).map { version -> version as String },
                    minDataVersion = dataVersion["min"] as Int,
                    maxDataVersion = dataVersion["max"] as Int,
                )
            }.sorted()
        }

        /**
         * Pick the source directories of every compatibility seam for a target.
         *
         * Seams are laid out as `compat/<seam>/<since>/`. Each seam contributes the newest directory that is not newer than the
         * target, so an unchanged seam keeps working for new Minecraft versions without touching it.
         */
        fun seamDirectories(compatRoot: File, target: MinecraftTarget, all: List<MinecraftTarget>): List<File> {
            val known = all.map { it.id }.toSet()
            val seams = compatRoot.listFiles(File::isDirectory).orEmpty().sortedBy { it.name }
            return seams.map { seam ->
                val variants = seam.listFiles(File::isDirectory).orEmpty().toList()
                variants.firstOrNull { it.name !in known }?.let {
                    throw GradleException("$it is not named after a version in $MANIFEST")
                }
                variants
                    .filter { compareVersions(it.name, target.id) <= 0 }
                    .maxWithOrNull { a, b -> compareVersions(a.name, b.name) }
                    ?: throw GradleException("Seam '${seam.name}' has no implementation for Minecraft ${target.id}")
            }
        }
    }
}

val Project.minecraftTargets: List<MinecraftTarget>
    get() = MinecraftTarget.parse(
        providers.fileContents(rootProject.layout.projectDirectory.file(MinecraftTarget.MANIFEST)).asText.get()
    )
