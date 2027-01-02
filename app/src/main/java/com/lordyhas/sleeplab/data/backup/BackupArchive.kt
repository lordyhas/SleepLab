package com.lordyhas.sleeplab.data.backup

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Describes a backup, and carries the app's settings. */
data class BackupManifest(val nights: Int, val settings: Map<String, Any>)

enum class RestoreProblem { INVALID, NEWER_VERSION, RECORDING }

class RestoreException(val problem: RestoreProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * The backup file: a zip holding `manifest.json`, `database.db` and, when the user wants them,
 * `clips/<night>/<start>.m4a`.
 */
object BackupArchive {
    private const val FORMAT = 1
    private const val MANIFEST = "manifest.json"
    private const val DATABASE = "database.db"
    private const val CLIPS = "clips/"

    /** Path of a clip below the clips folder. Strict, so an archive can never write elsewhere. */
    private val clipPath = Regex("""\d+/\d+\.m4a""")

    fun isClipPath(path: String): Boolean = clipPath.matches(path)

    fun write(out: OutputStream, manifest: BackupManifest, database: File, clipsRoot: File, clips: List<String>) {
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            val json = JSONObject()
                .put("format", FORMAT)
                .put("nights", manifest.nights)
                .put("settings", JSONObject(manifest.settings))
            zip.write(json.toString().toByteArray())
            zip.closeEntry()

            zip.putFile(DATABASE, database)
            clips.forEach { path -> zip.putFile(CLIPS + path, File(clipsRoot, path)) }
        }
    }

    private fun ZipOutputStream.putFile(name: String, file: File) {
        putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(this) }
        closeEntry()
    }

    /** Unpacks a backup into [database] and [clipsDir]; anything unexpected in it is ignored. */
    fun read(input: InputStream, database: File, clipsDir: File): BackupManifest {
        var manifest: BackupManifest? = null
        var hasDatabase = false
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val clip = entry.name.removePrefix(CLIPS)
                    when {
                        entry.name == MANIFEST -> manifest = parseManifest(zip.readBytes().decodeToString())
                        entry.name == DATABASE -> {
                            zip.extractTo(database)
                            hasDatabase = true
                        }
                        entry.name.startsWith(CLIPS) && isClipPath(clip) -> zip.extractTo(File(clipsDir, clip))
                    }
                }
            }
        } catch (e: IOException) {
            throw RestoreException(RestoreProblem.INVALID, e)
        } catch (e: JSONException) {
            throw RestoreException(RestoreProblem.INVALID, e)
        }
        return manifest?.takeIf { hasDatabase } ?: throw RestoreException(RestoreProblem.INVALID)
    }

    private fun parseManifest(text: String): BackupManifest {
        val json = JSONObject(text)
        if (json.getInt("format") > FORMAT) throw RestoreException(RestoreProblem.NEWER_VERSION)
        val settings = json.getJSONObject("settings")
        return BackupManifest(
            nights = json.getInt("nights"),
            settings = settings.keys().asSequence().associateWith { settings.get(it) }
        )
    }

    private fun ZipInputStream.extractTo(file: File) {
        file.parentFile?.mkdirs()
        file.outputStream().use { copyTo(it) }
    }
}
