package dev.soundboard.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Sounds are copied into the app's private storage when added, so they keep
 * working even if the original file is moved or its permission expires.
 * The list itself is a small JSON file; settings live in SharedPreferences.
 */
class Repository(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "sounds").apply { mkdirs() }
    private val index = File(ctx.filesDir, "sounds.json")
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun file(s: Sound) = File(dir, s.fileName)

    fun loadSounds(): List<Sound> = try {
        val arr = JSONArray(index.readText())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toSound() }.filter { file(it).exists() }
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized
    fun saveSounds(list: List<Sound>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val tmp = File(index.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(index)
    }

    fun delete(s: Sound) {
        file(s).delete()
    }

    suspend fun importUris(uris: List<Uri>, firstIndex: Int): Pair<List<Sound>, Int> = withContext(Dispatchers.IO) {
        val added = mutableListOf<Sound>()
        var failed = 0
        for (uri in uris) {
            val name = displayName(uri) ?: "Sound"
            val s = runCatching {
                ctx.contentResolver.openInputStream(uri)!!.use { addStream(it, name, firstIndex + added.size) }
            }.getOrNull()
            if (s != null) added += s else failed++
        }
        added to failed
    }

    suspend fun createDemos(firstIndex: Int): List<Sound> = withContext(Dispatchers.IO) {
        Demo.list.mapNotNull { spec ->
            addStream(Demo.render(spec).inputStream(), spec.name + ".wav", firstIndex + Demo.list.indexOf(spec))
                ?.let { if (spec.loop) it.copy(loop = true) else it }
        }
    }

    private fun addStream(input: InputStream, displayName: String, index: Int): Sound? {
        val id = UUID.randomUUID().toString()
        val ext = displayName.substringAfterLast('.', "").lowercase()
            .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) } ?: "audio"
        val f = File(dir, "$id.$ext")
        f.outputStream().use { input.copyTo(it) }
        val dur = probeDuration(f)
        if (dur == null || dur <= 0) {
            f.delete()
            return null
        }
        return Sound(
            id = id,
            name = prettyName(displayName),
            fileName = f.name,
            color = PALETTE[index % 6],
            durationMs = dur,
            sizeBytes = f.length(),
        )
    }

    private fun probeDuration(f: File): Long? {
        runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(f.path)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                r.release()
            }
        }.getOrNull()?.let { if (it > 0) return it }
        return runCatching {
            val p = MediaPlayer()
            try {
                p.setDataSource(f.path)
                p.prepare()
                p.duration.toLong()
            } finally {
                p.release()
            }
        }.getOrNull()
    }

    private fun displayName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun prettyName(n: String) = n.replace(Regex("\\.[A-Za-z0-9]{2,5}$"), "")
        .replace(Regex("[_-]+"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifBlank { "Sound" }

    fun loadSettings() = AppSettings(
        mode = enumOr(prefs.getString("mode", null), RepressMode.TOGGLE),
        exclusive = prefs.getBoolean("exclusive", false),
        fade = enumOr(prefs.getString("fade", null), Fade.SHORT),
        masterVolume = prefs.getFloat("master", 0.9f),
        padSize = enumOr(prefs.getString("pad", null), PadSize.M),
        playOnTouchDown = prefs.getBoolean("touchDown", false),
        haptics = prefs.getBoolean("haptics", true),
        keepScreenOn = prefs.getBoolean("screenOn", false),
        lowLatency = prefs.getBoolean("lowLatency", true),
    )

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putString("mode", s.mode.name)
            .putBoolean("exclusive", s.exclusive)
            .putString("fade", s.fade.name)
            .putFloat("master", s.masterVolume)
            .putString("pad", s.padSize.name)
            .putBoolean("touchDown", s.playOnTouchDown)
            .putBoolean("haptics", s.haptics)
            .putBoolean("screenOn", s.keepScreenOn)
            .putBoolean("lowLatency", s.lowLatency)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(v: String?, d: E): E =
        enumValues<E>().firstOrNull { it.name == v } ?: d

    private fun Sound.toJson() = JSONObject()
        .put("id", id).put("name", name).put("file", fileName).put("color", color)
        .put("mode", mode?.name ?: JSONObject.NULL).put("vol", volume.toDouble()).put("loop", loop)
        .put("dur", durationMs).put("size", sizeBytes)
        .put("ts", trimStartMs).put("te", trimEndMs)

    private fun JSONObject.toSound() = Sound(
        id = getString("id"),
        name = optString("name", "Sound"),
        fileName = getString("file"),
        color = optLong("color", PALETTE[0]),
        mode = optString("mode").let { m -> RepressMode.entries.firstOrNull { it.name == m } },
        volume = optDouble("vol", 1.0).toFloat(),
        loop = optBoolean("loop"),
        durationMs = optLong("dur"),
        sizeBytes = optLong("size"),
        trimStartMs = optLong("ts"),
        trimEndMs = optLong("te"),
    )
}
