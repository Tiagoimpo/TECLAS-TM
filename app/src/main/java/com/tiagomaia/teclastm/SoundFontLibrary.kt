package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class SoundFontEntry(
    val id: String,
    val title: String,
    val filePath: String,
    val sizeBytes: Long,
    val favorite: Boolean = false,
    val lastUsedAt: Long = 0L
)

class SoundFontLibrary(private val context: Context) {
    private val rootDir: File = File(context.filesDir, "soundfonts").apply { mkdirs() }
    private val indexFile: File = File(rootDir, "library.json")
    private val ioMutex = Mutex()

    suspend fun listAll(): List<SoundFontEntry> = withContext(Dispatchers.IO) {
        ioMutex.withLock { readIndexLocked() }
    }

    suspend fun importFromUri(uri: Uri, displayName: String? = null): Result<SoundFontEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseName = (displayName ?: "timbre_${System.currentTimeMillis()}.sf2")
                    .substringAfterLast('/')
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .let { if (it.endsWith(".sf2", ignoreCase = true)) it else "$it.sf2" }

                val dest = File(rootDir, baseName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest, false).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                        }
                        output.flush()
                    }
                } ?: error("Não foi possível ler o .sf2 selecionado")

                if (!dest.exists() || dest.length() == 0L) error("Arquivo .sf2 vazio")

                ioMutex.withLock {
                    val current = readIndexLocked().toMutableList()
                    val entry = SoundFontEntry(
                        id = dest.name,
                        title = dest.nameWithoutExtension.replace('_', ' '),
                        filePath = dest.absolutePath,
                        sizeBytes = dest.length(),
                        favorite = current.firstOrNull { it.id == dest.name }?.favorite ?: false,
                        lastUsedAt = System.currentTimeMillis()
                    )
                    current.removeAll { it.id == entry.id }
                    current.add(entry)
                    writeIndexLocked(current)
                    entry
                }
            }
        }

    suspend fun scanDownloadsSf2(): Int = withContext(Dispatchers.IO) {
        val dl = File("/sdcard/Download")
        if (!dl.exists() || !dl.isDirectory || !dl.canRead()) return@withContext 0
        ioMutex.withLock {
            var imported = 0
            runCatching {
                dl.walkTopDown().maxDepth(3)
                    .filter { it.isFile && it.extension.equals("sf2", ignoreCase = true) }
                    .forEach { file ->
                        val dest = File(rootDir, file.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                        if (!dest.exists() || dest.length() != file.length()) {
                            file.copyTo(dest, overwrite = true)
                            imported++
                        }
                    }
            }
            if (imported > 0) {
                val existing = readIndexLocked().associateBy { it.id }.toMutableMap()
                rootDir.listFiles { f -> f.isFile && f.extension.equals("sf2", true) }?.forEach { f ->
                    val prev = existing[f.name]
                    existing[f.name] = SoundFontEntry(
                        id = f.name,
                        title = prev?.title ?: f.nameWithoutExtension.replace('_', ' '),
                        filePath = f.absolutePath,
                        sizeBytes = f.length(),
                        favorite = prev?.favorite ?: false,
                        lastUsedAt = prev?.lastUsedAt ?: 0L
                    )
                }
                writeIndexLocked(existing.values.toList())
            }
            imported
        }
    }

    suspend fun markUsed(id: String) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = readIndexLocked().map {
                if (it.id == id) it.copy(lastUsedAt = System.currentTimeMillis()) else it
            }
            writeIndexLocked(updated)
        }
    }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = readIndexLocked().map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            writeIndexLocked(updated)
        }
    }

    private fun readIndexLocked(): List<SoundFontEntry> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("filePath")
                    val file = File(path)
                    if (file.exists()) {
                        add(
                            SoundFontEntry(
                                id = obj.optString("id"),
                                title = obj.optString("title", file.nameWithoutExtension),
                                filePath = file.absolutePath,
                                sizeBytes = file.length(),
                                favorite = obj.optBoolean("favorite", false),
                                lastUsedAt = obj.optLong("lastUsedAt", 0L)
                            )
                        )
                    }
                }
            }.sortedWith(compareByDescending<SoundFontEntry> { it.favorite }.thenByDescending { it.lastUsedAt })
        }.getOrElse { emptyList() }
    }

    private fun writeIndexLocked(items: List<SoundFontEntry>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("filePath", item.filePath)
                    .put("sizeBytes", item.sizeBytes)
                    .put("favorite", item.favorite)
                    .put("lastUsedAt", item.lastUsedAt)
            )
        }
        indexFile.writeText(arr.toString(2))
    }
}
