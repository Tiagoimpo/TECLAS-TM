package com.tiagomaia.teclastm

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object Sf2Storage {
    fun copyUriToLayerSf2(context: Context, uri: Uri, layer: Int): String? {
        val dir = File(context.filesDir, "sf2").apply { mkdirs() }
        val outFile = File(dir, "layer_${layer + 1}.sf2")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        return if (outFile.length() > 0L) outFile.absolutePath else null
    }
}
