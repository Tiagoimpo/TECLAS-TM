package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.DocumentsContract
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

    fun listAll(): List<SoundFontEntry> {
        val raw = prefs.getString("entries_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<SoundFontEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val path = obj.optString("filePath", "")
            val file = File(path)
            if (!isValidSf2File(file)) continue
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
            val extRoot = Environment.getExternalStorageDirectory()
            if (extRoot != null) {
                add(File(extRoot, "Download"))
                add(File(extRoot, "Downloads"))
                add(File(extRoot, "Download/TECLAS-TM-SF2"))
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
        val safeName = sanitizeSf2Name(displayName)
        val staging = File(storageDir, "tmp_${System.nanoTime()}_$safeName")
        val bytesCopied = context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(staging).use { output -> input.copyTo(output) }
        } ?: return null

        if (bytesCopied <= 0L || !isValidSf2File(staging)) {
            runCatching { staging.delete() }
            return null
        }

        val dest = uniqueDestFile(safeName, staging.length())
        if (dest.canonicalPath != staging.canonicalPath) {
            if (dest.exists() && isValidSf2File(dest)) {
                runCatching { staging.delete() }
            } else {
                if (dest.exists()) runCatching { dest.delete() }
                staging.renameTo(dest)
            }
        }
        if (!isValidSf2File(dest)) return null
        return upsertEntry(
            title = dest.nameWithoutExtension.replace('_', ' ').trim().ifBlank { "SoundFont" },
            file = dest
        )
    }

    
    /**
     * Importa todos os SF2 de uma pasta escolhida pelo seletor SAF do Android.
     * Não depende de acesso direto a /storage/emulated/0/Download, bloqueado
     * pelo Scoped Storage nas versões atuais do Android.
     */
    fun importFromTreeUri(treeUri: Uri): Int {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val found = mutableListOf<Uri>()

        fun scan(parentId: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val children = mutableListOf<Triple<String, String, String>>()
            val cursor = context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null, null, null
            ) ?: throw IllegalStateException("Não foi possível ler esta pasta. Escolha a pasta novamente.")

            cursor.use {
                val idCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                require(idCol >= 0 && nameCol >= 0 && mimeCol >= 0) {
                    "O gerenciador de arquivos não forneceu os dados da pasta."
                }
                while (it.moveToNext()) {
                    val id = it.getString(idCol) ?: continue
                    val name = it.getString(nameCol).orEmpty()
                    val mime = it.getString(mimeCol).orEmpty()
                    children.add(Triple(id, name, mime))
                }
            }

            children.forEach { (id, name, mime) ->
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    scan(id)
                } else if (name.endsWith(".sf2", ignoreCase = true)) {
                    found.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
                }
            }
        }

        scan(rootId)
        var imported = 0
        found.forEach { uri ->
            runCatching { importFromUri(uri) }.getOrNull()?.let { imported++ }
        }
        return imported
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
            if (!isValidSf2File(file)) continue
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
