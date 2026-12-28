package com.aimessenger.app

import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Copies a selected GGUF file to app-private storage using a small fixed buffer.
 * The model bytes are never read into one large byte array.
 */
class GgufModelStore(context: Context) {
    private val modelDir = File(context.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelDir, "character-model.gguf")

    fun installedModel(): File? = modelFile.takeIf { it.isFile && it.length() > 4L }

    suspend fun import(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val temp = File(modelDir, "character-model.gguf.part")
        val finalFile = modelFile
        try {
            val available = StatFs(modelDir.absolutePath).availableBytes
            if (available < 64L * 1024L * 1024L) {
                throw IllegalStateException("Espace libre insuffisant pour importer le modèle.")
            }
            val raw = resolver.openInputStream(uri)
                ?: throw IllegalStateException("Impossible d'ouvrir le fichier choisi.")
            BufferedInputStream(raw, BUFFER_SIZE).use { input ->
                val magic = ByteArray(4)
                var offset = 0
                while (offset < magic.size) {
                    val count = input.read(magic, offset, magic.size - offset)
                    if (count < 0) throw IllegalArgumentException("Fichier trop court : GGUF invalide.")
                    offset += count
                }
                if (magic[0] != 'G'.code.toByte() ||
                    magic[1] != 'G'.code.toByte() ||
                    magic[2] != 'U'.code.toByte() ||
                    magic[3] != 'F'.code.toByte()) {
                    throw IllegalArgumentException("Ce fichier n'est pas un modèle GGUF valide.")
                }
                FileOutputStream(temp).use { output ->
                    output.write(magic)
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (temp.length() < MIN_MODEL_BYTES) {
                throw IllegalArgumentException("Le fichier GGUF est anormalement petit.")
            }
            if (finalFile.exists() && !finalFile.delete()) {
                throw IllegalStateException("Impossible de remplacer l'ancien modèle.")
            }
            if (!temp.renameTo(finalFile)) {
                throw IllegalStateException("Impossible de finaliser l'installation du modèle.")
            }
            finalFile
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    fun modelSizeLabel(): String {
        val file = installedModel() ?: return "Aucun modèle installé"
        val mb = file.length().toDouble() / (1024.0 * 1024.0)
        return "Modèle GGUF installé · ${"%.0f".format(java.util.Locale.ROOT, mb)} Mo"
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val MIN_MODEL_BYTES = 32L * 1024L * 1024L
    }
}
