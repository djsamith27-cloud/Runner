package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class CustomAssetsState(
    val hasCustomBackground: Boolean = false,
    val hasCustomCharacter: Boolean = false,
    val bgVersion: Int = 0,
    val charVersion: Int = 0,
    val statusMessage: String? = null
)

class CustomAssetsRepository(private val context: Context) {
    private val bgFile = File(context.filesDir, "custom_background.jpg")
    private val glbFile = File(context.filesDir, "custom_character.glb")

    private val _state = MutableStateFlow(
        CustomAssetsState(
            hasCustomBackground = bgFile.exists() && bgFile.length() > 0L,
            hasCustomCharacter = glbFile.exists() && glbFile.length() > 12L
        )
    )
    val state: StateFlow<CustomAssetsState> = _state.asStateFlow()

    fun getCustomBackgroundFile(): File? = if (bgFile.exists() && bgFile.length() > 0L) bgFile else null

    fun getCustomCharacterFile(): File? = if (glbFile.exists() && glbFile.length() > 12L) glbFile else null

    suspend fun saveCustomBackground(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext false

            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > 2048) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                ?: return@withContext false

            FileOutputStream(bgFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            bmp.recycle()

            val prev = _state.value
            _state.value = prev.copy(
                hasCustomBackground = true,
                bgVersion = prev.bgVersion + 1,
                statusMessage = null
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun saveCustomCharacterGlb(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext false
            if (bytes.size < 12) return@withContext false
            val magic = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (magic != 0x46546C67) return@withContext false // Not a binary .glb file

            FileOutputStream(glbFile).use { out ->
                out.write(bytes)
            }
            val prev = _state.value
            _state.value = prev.copy(
                hasCustomCharacter = true,
                charVersion = prev.charVersion + 1,
                statusMessage = null
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun clearCustomBackground() = withContext(Dispatchers.IO) {
        if (bgFile.exists()) bgFile.delete()
        val prev = _state.value
        _state.value = prev.copy(
            hasCustomBackground = false,
            bgVersion = prev.bgVersion + 1,
            statusMessage = null
        )
    }

    suspend fun clearCustomCharacter() = withContext(Dispatchers.IO) {
        if (glbFile.exists()) glbFile.delete()
        val prev = _state.value
        _state.value = prev.copy(
            hasCustomCharacter = false,
            charVersion = prev.charVersion + 1,
            statusMessage = null
        )
    }
}
