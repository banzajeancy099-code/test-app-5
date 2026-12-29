package com.aimessenger.app

import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Keeps one GGUF model in app-private storage. Downloads are streamed to a
 * temporary file and verified before replacing the installed model.
 */
class GgufModelStore(context: Context) {
    private val modelDir = File(context.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelDir, "character-model.gguf")

    fun installedModel(): File? = modelFile.takeIf { it.isFile && it.length() > 4L }

    suspend fun import(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val temp = File(modelDir, "character-model.gguf.part")
        try {
            val available = StatFs(modelDir.absolutePath).availableBytes
            if (available < MIN_FREE_BYTES) {
                throw IllegalStateException("Espace libre insuffisant pour importer le modèle.")
            }
            val raw = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Impossible d'ouvrir le fichier choisi.")
            BufferedInputStream(raw, BUFFER_SIZE).use { input ->
                val magic = ByteArray(4)
                readMagic(input, magic)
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
            promoteVerifiedFile(temp, null)
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    suspend fun downloadRecommended(onProgress: (Long, Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val temp = File(modelDir, "character-model.gguf.part")
            var connection: HttpURLConnection? = null
            try {
                val available = StatFs(modelDir.absolutePath).availableBytes
                if (available < MIN_FREE_BYTES) {
                    throw IllegalStateException("Il faut au moins 600 Mo d'espace libre pour installer ce modèle.")
                }
                connection = (URL(RECOMMENDED_MODEL_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "AI-Messenger-Android")
                }
                connection.connect()
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("Le serveur du modèle a répondu : HTTP ${connection.responseCode}.")
                }
                val total = connection.contentLengthLong
                if (total > 0L && available < total + 64L * 1024L * 1024L) {
                    throw IllegalStateException("Espace libre insuffisant : libère de la mémoire puis réessaie.")
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                BufferedInputStream(connection.inputStream, BUFFER_SIZE).use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            downloaded += count
                            onProgress(downloaded, total)
                        }
                        output.fd.sync()
                    }
                }
                if (total > 0L && downloaded != total) {
                    throw IllegalStateException("Téléchargement incomplet : ${downloaded} / ${total} octets.")
                }
                val actualHash = digest.digest().joinToString("") {
                    "%02x".format(it.toInt() and 0xff)
                }
                if (!actualHash.equals(RECOMMENDED_SHA256, ignoreCase = true)) {
                    throw IllegalArgumentException("Vérification SHA-256 échouée : fichier rejeté.")
                }
                promoteVerifiedFile(temp, RECOMMENDED_SHA256)
            } catch (error: Exception) {
                temp.delete()
                throw error
            } finally {
                connection?.disconnect()
            }
        }

    private fun promoteVerifiedFile(temp: File, expectedSha256: String?): File {
        if (temp.length() < MIN_MODEL_BYTES) {
            throw IllegalArgumentException("Le fichier GGUF est anormalement petit.")
        }
        temp.inputStream().use { input ->
            val magic = ByteArray(4)
            readMagic(input, magic)
        }
        if (expectedSha256 != null) {
            val digest = MessageDigest.getInstance("SHA-256")
            temp.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") {
                "%02x".format(it.toInt() and 0xff)
            }
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                throw IllegalArgumentException("La signature du modèle ne correspond pas.")
            }
        }
        if (modelFile.exists() && !modelFile.delete()) {
            throw IllegalStateException("Impossible de remplacer l'ancien modèle.")
        }
        if (!temp.renameTo(modelFile)) {
            throw IllegalStateException("Impossible de finaliser l'installation du modèle.")
        }
        return modelFile
    }

    private fun readMagic(input: java.io.InputStream, magic: ByteArray) {
        var offset = 0
        while (offset < 4) {
            val count = input.read(magic, offset, 4 - offset)
            if (count < 0) throw IllegalArgumentException("Fichier GGUF incomplet.")
            offset += count
        }
        if (magic[0] != 'G'.code.toByte() || magic[1] != 'G'.code.toByte() ||
            magic[2] != 'U'.code.toByte() || magic[3] != 'F'.code.toByte()) {
            throw IllegalArgumentException("Signature GGUF invalide.")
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
        private const val MIN_FREE_BYTES = 600L * 1024L * 1024L
        private const val RECOMMENDED_MODEL_URL =
            "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/670ba89b1e5970fed5d4618eb3e5f6b64c4dc12c/SmolLM2-360M-Instruct-Q4_K_M.gguf"
        private const val RECOMMENDED_SHA256 =
            "2fa3f013dcdd7b99f9b237717fa0b12d75bbb89984cc1274be1471a465bac9c2"
    }
}
