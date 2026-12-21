package com.tiagomaia.teclastm

import android.content.Context
import android.os.Environment
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class SoundFontEntry(
    val id: String,
    val title: String,
    val filePath: String,
    val sizeBytes: Long,
    val favorite: Boolean = false,
    val lastUsedEpochMs: Long = 0L
)

class SoundFontLibrary(private val context: Context) {
    private val prefs = context.getSharedPreferences("teclas_tm_sf2_library", Context.MODE_PRIVATE)
    private val keyEntries = "entries_json"

    fun listAll(): List<SoundFontEntry> {
        return readEntries()
            .filter { File(it.filePath).exists() && File(it.filePath).length() > 0L }
            .sortedWith(
                compareByDescending<SoundFontEntry> { it.favorite }
                    .thenByDescending { it.lastUsedEpochMs }
                    .thenBy { it.title.lowercase() }
            )
    }

    fun scanDownloadsSf2(): Int {
        val current = readEntries().associateBy { it.filePath }.toMutableMap()
        val roots = buildList {
            add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
            add(File(context.filesDir, "sf2"))
        }.filterNotNull()

        var added = 0
        roots.forEach { root ->
            if (!root.exists()) return@forEach
            root.walkTopDown()
                .maxDepth(3)
                .filter { it.isFile && it.extension.equals("sf2", ignoreCase = true) && it.length() > 0L }
                .forEach { file ->
                    val path = file.absolutePath
                    if (!current.containsKey(path)) {
                        val id = path.hashCode().toString()
                        current[path] = SoundFontEntry(
                            id = id,
                            title = file.nameWithoutExtension,
                            filePath = path,
                            sizeBytes = file.length()
                        )
                        added++
                    } else {
                        val existing = current[path]!!
                        current[path] = existing.copy(sizeBytes = file.length())
                    }
                }
        }

        writeEntries(current.values.toList())
        return added
    }

    fun toggleFavorite(id: String) {
        val updated = readEntries().map { entry ->
            if (entry.id == id) entry.copy(favorite = !entry.favorite) else entry
        }
        writeEntries(updated)
    }

    fun markUsed(id: String) {
        val now = System.currentTimeMillis()
        val updated = readEntries().map { entry ->
            if (entry.id == id) entry.copy(lastUsedEpochMs = now) else entry
        }
        writeEntries(updated)
    }

    private fun readEntries(): List<SoundFontEntry> {
        val raw = prefs.getString(keyEntries, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("filePath", "")
                    if (path.isBlank()) continue
                    add(
                        SoundFontEntry(
                            id = obj.optString("id", path.hashCode().toString()),
                            title = obj.optString("title", File(path).nameWithoutExtension),
                            filePath = path,
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            favorite = obj.optBoolean("favorite", false),
                            lastUsedEpochMs = obj.optLong("lastUsedEpochMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeEntries(entries: List<SoundFontEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("title", entry.title)
                    put("filePath", entry.filePath)
                    put("sizeBytes", entry.sizeBytes)
                    put("favorite", entry.favorite)
                    put("lastUsedEpochMs", entry.lastUsedEpochMs)
                }
            )
        }
        prefs.edit().putString(keyEntries, arr.toString()).apply()
    }
}
