package com.stride.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import com.stride.core.ImageBlock
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Private copies of note pictures, so a note survives the original being deleted. */
class ImageStore(private val context: Context) {
    val dir = File(context.filesDir, "images").apply { mkdirs() }

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    /** Returns file name and width/height ratio, or null if the picture cannot be read. */
    suspend fun import(uri: Uri): Pair<String, Float>? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }!!
            val orientation = resolver.openInputStream(uri)!!.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
            val m = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            }
            val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val name = "${UUID.randomUUID()}.jpg"
            File(dir, name).outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            name to upright.width.toFloat() / upright.height
        }.getOrNull()
    }

    /** The picture with the block's rotation and, unless [cropped] is false, crop applied. */
    suspend fun load(block: ImageBlock, cropped: Boolean = true): Bitmap? = withContext(Dispatchers.IO) {
        val c = block.crop
        val key = "${block.file}|${block.rotation}|" + if (cropped) "$c" else "full"
        cache.get(key) ?: runCatching {
            val raw = BitmapFactory.decodeFile(File(dir, block.file).path) ?: return@runCatching null
            val m = Matrix().apply { postRotate(block.rotation.toFloat()) }
            var b = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (cropped) {
                val x = (c.left * b.width).toInt().coerceIn(0, b.width - 1)
                val y = (c.top * b.height).toInt().coerceIn(0, b.height - 1)
                val w = ((c.right - c.left) * b.width).toInt().coerceIn(1, b.width - x)
                val h = ((c.bottom - c.top) * b.height).toInt().coerceIn(1, b.height - y)
                b = Bitmap.createBitmap(b, x, y, w, h)
            }
            cache.put(key, b)
            b
        }.getOrNull()
    }

    /** Run only at start-up: during a session undo may still need a removed picture. */
    fun deleteUnused(used: Set<String>) {
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.filter { it.name !in used && it.lastModified() < cutoff }?.forEach { it.delete() }
    }
}
