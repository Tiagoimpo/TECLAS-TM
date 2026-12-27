package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class SoundFontEntry(
    val id: String,
    val title: String,
    val filePath: String,
    val sizeBytes: Long,
    val favorite: Boolean = false,
    val lastUsedMs: Long = 0L
)

class SoundFontLibrary(private val context: Context) {
    private val prefs = context.getSharedPreferences("teclas_tm_sf2_library_v1", Context.MODE_PRIVATE)
    private val storageDir: File by lazy {
        File(context.filesDir, "soundfonts").apply { mkdirs() }
    }

    /**
     * Installs the small factory GM bank from APK assets on first launch and
     * registers it in the same library used by user-imported SoundFonts.
     */
    fun ensureFactorySoundFont(): SoundFontEntry? {
        val target = File(storageDir, "TECLAS-TM Factory GM.sf2")
        if (!isValidSf2File(target)) {
            val temp = File(storageDir, "factory_gm.tmp")
            runCatching {
                context.assets.open("soundfonts/TimGM6mb.sf2").use { input ->
                    FileOutputStream(temp, false).use { output -> input.copyTo(output) }
                }
                if (!isValidSf2File(temp)) error("Factory SoundFont asset is invalid")
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }.onFailure {
                runCatching { temp.delete() }
                return null
            }
        }
        return registerFile(target)
    }

    fun listAll(): List<SoundFontEntry> {
        val raw = prefs.getString("entries_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<SoundFontEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val path = obj.optString("filePath", "")
            val file = File(path)
            if (!isValidLibraryFile(file)) continue
            list.add(
                SoundFontEntry(
                    id = obj.optString("id", sha256(path)),
                    title = obj.optString("title", file.nameWithoutExtension),
                    filePath = path,
                    sizeBytes = file.length(),
                    favorite = obj.optBoolean("favorite", false),
                    lastUsedMs = obj.optLong("lastUsedMs", 0L)
                )
            )
        }
        return list.sortedWith(
            compareByDescending<SoundFontEntry> { it.favorite }
                .thenByDescending { it.lastUsedMs }
                .thenBy { it.title.lowercase() }
        )
    }

    fun scanDownloadsSf2(): Int {
        val candidates = mutableListOf<File>()
        val roots = buildList {
            add(storageDir)
            add(File(context.filesDir, "sf2_layers"))
            add(File(context.filesDir, "importados"))
            add(File(context.filesDir, "Importados"))
            add(File(context.filesDir, "timbres"))
            add(File(context.filesDir, "Timbres sf2"))
            context.getExternalFilesDir(null)?.let { appExternal ->
                add(File(appExternal, "soundfonts"))
                add(File(appExternal, "sf2"))
                add(File(appExternal, "importados"))
            }
            val extRoot = Environment.getExternalStorageDirectory()
            if (extRoot != null) {
                add(File(extRoot, "Download"))
                add(File(extRoot, "Downloads"))
                add(File(extRoot, "Download/TECLAS-TM-SF2"))
                add(File(extRoot, "TECLAS-TM/Importados"))
                add(File(extRoot, "TECLAS-TM/Timbres sf2"))
            }
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
        }

        roots.distinct().forEach { dir ->
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.walkTopDown()
                .maxDepth(2)
                .filter { it.isFile && it.extension.equals("sf2", ignoreCase = true) && isValidSf2File(it) }
                .forEach { candidates.add(it) }
        }

        var imported = 0
        candidates.forEach { file ->
            if (registerFile(file) != null) imported++
        }
        return imported
    }

    /**
     * Recursively imports supported media from a persisted Storage Access Framework tree.
     * Files are copied into app-private storage so the unified library remains usable
     * after the picker closes and across process restarts.
     */
    data class TreeImportResult(
        val imported: Int,
        val discovered: Int,
        val failures: List<String>
    )

    fun importFromTreeUri(treeUri: Uri, onProgress: (Int) -> Unit = {}): TreeImportResult {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("O Android não conseguiu abrir a pasta selecionada.")
        if (!root.isDirectory || !root.canRead()) {
            throw SecurityException("A pasta selecionada não permite leitura.")
        }

        var imported = 0
        var discovered = 0
        val failures = mutableListOf<String>()
        val visited = HashSet<String>()

        fun walk(directory: DocumentFile) {
            val key = directory.uri.toString()
            if (!visited.add(key)) return
            val children = try {
                directory.listFiles()
            } catch (error: Exception) {
                Log.e("TECLAS-TM-Library", "Falha ao listar diretório SAF: $key", error)
                failures += "Não foi possível ler ${directory.name ?: "uma subpasta"}"
                return
            }

            children.forEach { child ->
                if (child.isDirectory) {
                    walk(child)
                } else if (child.isFile) {
                    val name = child.name ?: return@forEach
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (extension != "sf2" && extension != "wav") return@forEach

                    discovered++
                    onProgress(discovered)
                    var temp: File? = null
                    try {
                        val safeName = sanitizeMediaName(name, extension)
                        val staging = File(storageDir, "tree_${System.nanoTime()}_${safeName}.tmp")
                        temp = staging
                        val copied = context.contentResolver.openInputStream(child.uri)?.use { input ->
                            FileOutputStream(staging, false).use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("O Android não conseguiu abrir o arquivo.")

                        if (copied <= 0L || !isValidLibraryFile(staging, extension)) {
                            throw IllegalArgumentException("Arquivo vazio ou inválido.")
                        }

                        val destination = uniqueMediaDestFile(safeName, copied)
                        if (destination.exists() && isValidLibraryFile(destination, extension) &&
                            filesHaveSameContent(staging, destination)) {
                            temp.delete()
                            if (registerMediaFile(destination) == null) {
                                throw IllegalStateException("Não foi possível registrar o arquivo existente.")
                            }
                        } else {
                            val finalDestination = if (destination.exists()) {
                                val stem = destination.nameWithoutExtension
                                File(storageDir, "${stem}_${sha256File(staging).take(10)}.${destination.extension}")
                            } else destination
                            if (!staging.renameTo(finalDestination)) {
                                staging.copyTo(finalDestination, overwrite = false)
                                staging.delete()
                            }
                            if (registerMediaFile(finalDestination) == null) {
                                throw IllegalStateException("Não foi possível adicionar o arquivo à Biblioteca.")
                            }
                        }
                        imported++
                    } catch (error: Exception) {
                        Log.e("TECLAS-TM-Library", "Falha ao importar arquivo SAF: ${child.uri} ($name)", error)
                        failures += "$name: ${error.localizedMessage ?: error.javaClass.simpleName}"
                    } finally {
                        temp?.let { if (it.exists()) runCatching { it.delete() } }
                    }
                }
            }
        }

        walk(root)
        Log.i(
            "TECLAS-TM-Library",
            "Importação SAF concluída: $imported importado(s), $discovered encontrado(s), ${failures.size} falha(s)."
        )
        if (discovered == 0 && failures.isNotEmpty()) {
            throw IllegalStateException(failures.first())
        }
        return TreeImportResult(imported, discovered, failures)
    }

    private fun filesHaveSameContent(first: File, second: File): Boolean {
        if (!first.exists() || !second.exists() || first.length() != second.length()) return false
        return sha256File(first) == sha256File(second)
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeMediaName(raw: String, extension: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .substringBeforeLast('.', raw)
        return "${base.ifBlank { "timbre" }}.$extension"
    }

    private fun uniqueMediaDestFile(fileName: String, sizeBytes: Long): File {
        val base = File(storageDir, fileName)
        if (!base.exists() || base.length() == sizeBytes) return base
        val stem = base.nameWithoutExtension
        val ext = base.extension
        return File(storageDir, "${stem}_$sizeBytes.$ext")
    }

    private fun registerMediaFile(file: File): SoundFontEntry? {
        if (!isValidLibraryFile(file)) return null
        val title = file.nameWithoutExtension.replace('_', ' ').trim().ifBlank { "Timbre" }
        return upsertEntry(title, file)
    }

    fun registerFile(source: File): SoundFontEntry? {
        if (!isValidSf2File(source)) return null
        val target = if (source.parentFile?.canonicalPath == storageDir.canonicalPath) {
            source
        } else {
            val safeName = sanitizeSf2Name(source.name)
            val dest = uniqueDestFile(safeName, source.length())
            if (!dest.exists()) {
                val tmp = File(storageDir, "copy_${System.nanoTime()}_$safeName")
                source.inputStream().use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                if (!isValidSf2File(tmp)) {
                    runCatching { tmp.delete() }
                    return null
                }
                tmp.renameTo(dest)
            }
            dest
        }
        if (!isValidSf2File(target)) return null
        return upsertEntry(
            title = target.nameWithoutExtension.replace('_', ' ').trim().ifBlank { "SoundFont" },
            file = target
        )
    }

    fun importFromUri(uri: Uri): SoundFontEntry? {
        val displayName = queryDisplayName(uri) ?: "imported.sf2"
        val extension = displayName.substringAfterLast('.', "").lowercase()
        if (extension != "sf2" && extension != "wav") {
            throw IllegalArgumentException("Formato não suportado. Selecione um arquivo SF2 ou WAV.")
        }
        val safeName = sanitizeMediaName(displayName, extension)
        val staging = File(storageDir, "tmp_${System.nanoTime()}_$safeName")
        val bytesCopied = context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(staging, false).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("O Android não conseguiu abrir o arquivo selecionado.")
        if (bytesCopied <= 0L || !isValidLibraryFile(staging, extension)) {
            staging.delete()
            throw IllegalArgumentException("O arquivo selecionado está vazio ou inválido.")
        }
        val destination = uniqueMediaDestFile(safeName, bytesCopied)
        if (destination.exists() && isValidLibraryFile(destination, extension)) {
            staging.delete()
        } else {
            if (destination.exists()) destination.delete()
            if (!staging.renameTo(destination)) {
                staging.copyTo(destination, overwrite = true)
                staging.delete()
            }
        }
        return registerMediaFile(destination)
            ?: throw IllegalStateException("Não foi possível registrar o arquivo na Biblioteca.")
    }

    fun toggleFavorite(id: String) {
        val current = readRawMap().toMutableMap()
        val entry = current[id] ?: return
        current[id] = entry.copy(favorite = !entry.favorite)
        writeRawMap(current.values)
    }

    fun markUsed(id: String) {
        val current = readRawMap().toMutableMap()
        val entry = current[id] ?: return
        current[id] = entry.copy(lastUsedMs = System.currentTimeMillis())
        writeRawMap(current.values)
    }

    private fun isValidLibraryFile(file: File, extension: String = file.extension.lowercase()): Boolean {
        if (extension == "wav") return isValidWavFile(file)
        return extension == "sf2" && isValidSf2File(file)
    }

    private fun isValidWavFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 44L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(12)
                val read = input.read(header)
                read == 12 && String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
            }
        }.getOrDefault(false)
    }

    private fun isValidSf2File(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 128L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read == 4 &&
                    header[0] == 'R'.code.toByte() &&
                    header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun upsertEntry(title: String, file: File): SoundFontEntry {
        val current = readRawMap().toMutableMap()
        val id = sha256(file.canonicalPath)
        val existing = current[id]
        val entry = SoundFontEntry(
            id = id,
            title = existing?.title?.ifBlank { title } ?: title,
            filePath = file.canonicalPath,
            sizeBytes = file.length(),
            favorite = existing?.favorite ?: false,
            lastUsedMs = existing?.lastUsedMs ?: System.currentTimeMillis()
        )
        current[id] = entry
        writeRawMap(current.values)
        return entry
    }

    private fun uniqueDestFile(fileName: String, sizeBytes: Long): File {
        val base = File(storageDir, fileName)
        if (!base.exists()) return base
        if (base.length() == sizeBytes) return base
        val stem = base.nameWithoutExtension
        val ext = base.extension.ifBlank { "sf2" }
        return File(storageDir, "${stem}_${sizeBytes}.$ext")
    }

    private fun sanitizeSf2Name(raw: String): String {
        val clean = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (clean.endsWith(".sf2", ignoreCase = true)) clean else "$clean.sf2"
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun readRawMap(): Map<String, SoundFontEntry> {
        val raw = prefs.getString("entries_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val map = LinkedHashMap<String, SoundFontEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val path = obj.optString("filePath", "")
            val file = File(path)
            if (!isValidLibraryFile(file)) continue
            val id = obj.optString("id", sha256(path))
            map[id] = SoundFontEntry(
                id = id,
                title = obj.optString("title", file.nameWithoutExtension),
                filePath = path,
                sizeBytes = file.length(),
                favorite = obj.optBoolean("favorite", false),
                lastUsedMs = obj.optLong("lastUsedMs", 0L)
            )
        }
        return map
    }

    private fun writeRawMap(entries: Collection<SoundFontEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("filePath", e.filePath)
                    .put("sizeBytes", e.sizeBytes)
                    .put("favorite", e.favorite)
                    .put("lastUsedMs", e.lastUsedMs)
            )
        }
        prefs.edit().putString("entries_json", arr.toString()).commit()
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
