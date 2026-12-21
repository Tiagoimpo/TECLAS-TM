package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

suspend fun loadSoundFontFromUri(
    context: Context,
    uri: Uri,
    onNativeLoad: (localPath: String) -> Boolean
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val cacheDir = File(context.cacheDir, "sf2").apply { mkdirs() }
        val targetFile = File(cacheDir, "active_layer.sf2")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile, false).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        } ?: error("Não foi possível abrir o stream do ficheiro .sf2")

        if (!targetFile.exists() || targetFile.length() == 0L) {
            error("Ficheiro .sf2 vazio após copiar para cache")
        }

        val ok = onNativeLoad(targetFile.absolutePath)
        if (!ok) error("Falha nativa ao carregar o SoundFont")
        targetFile.absolutePath
    }
}
