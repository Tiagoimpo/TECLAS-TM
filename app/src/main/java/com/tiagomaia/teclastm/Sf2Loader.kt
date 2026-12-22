package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object Sf2Storage {
    fun copyUriToLayerSf2(context: Context, uri: Uri, layer: Int): String? {
        val dir = File(context.filesDir, "sf2_layers").apply { mkdirs() }
        val safeLayer = layer.coerceAtLeast(0)
        val targetFile = File(dir, "layer_${safeLayer}.sf2")
        val tempFile = File(dir, "layer_${safeLayer}.tmp")

        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile, false).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return null

            if (!tempFile.exists() || tempFile.length() == 0L) {
                tempFile.delete()
                return null
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile.absolutePath
        }.getOrElse {
            tempFile.delete()
            null
        }
    }
}

suspend fun loadSoundFontFromUri(
    context: Context,
    uri: Uri,
    onNativeLoad: (localPath: String) -> Boolean
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val cacheDir = File(context.cacheDir, "sf2").apply { mkdirs() }
        val targetFile = File(cacheDir, "active_layer.sf2")
        val tempFile = File(cacheDir, "active_layer.tmp")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile, false).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        } ?: error("Não foi possível abrir o stream do ficheiro .sf2")

        if (!tempFile.exists() || tempFile.length() == 0L) {
            tempFile.delete()
            error("Ficheiro .sf2 vazio após copiar para cache")
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }

        val ok = onNativeLoad(targetFile.absolutePath)
        if (!ok) error("Falha nativa ao carregar o SoundFont")
        targetFile.absolutePath
    }
}
