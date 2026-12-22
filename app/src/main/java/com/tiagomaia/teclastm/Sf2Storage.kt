package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object Sf2Storage {
    fun copyUriToLayerSf2(context: Context, uri: Uri, layer: Int): String? {
        val safeLayer = layer.coerceAtLeast(0)
        val dir = File(context.filesDir, "sf2_layers").apply { mkdirs() }
        val targetFile = File(dir, "layer_$safeLayer.sf2")
        val tempFile = File(dir, "layer_$safeLayer.tmp")

        return runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
            input.use { stream ->
                FileOutputStream(tempFile, false).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                tempFile.delete()
                return@runCatching null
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
    layer: Int = 0,
    onNativeLoad: (localPath: String) -> Boolean
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val savedPath = Sf2Storage.copyUriToLayerSf2(context, uri, layer)
            ?: error("Não foi possível copiar o arquivo .sf2")
        val ok = onNativeLoad(savedPath)
        if (!ok) error("Falha nativa ao carregar o SoundFont")
        savedPath
    }
}
