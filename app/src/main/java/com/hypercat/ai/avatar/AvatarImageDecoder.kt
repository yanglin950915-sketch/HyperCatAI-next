package com.hypercat.ai.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Bounds memory use when users import large camera images or remote image-generation results.
 * The workshop stores a normalized PNG, not the original unbounded bitmap.
 */
object AvatarImageDecoder {
    const val MAX_INPUT_BYTES = 20 * 1024 * 1024
    private const val MAX_DIMENSION = 16_384
    private const val MAX_DECODED_PIXELS = 8_000_000

    fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_INPUT_BYTES) { "图片不能超过 20 MB" }
            output.write(buffer, 0, count)
        }
        require(total > 0) { "图片文件为空" }
        return output.toByteArray()
    }

    fun normalizePng(bytes: ByteArray): ByteArray {
        require(bytes.isNotEmpty() && bytes.size <= MAX_INPUT_BYTES) { "图片为空或超过 20 MB" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION) { "图片尺寸无效或过大" }

        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_DECODED_PIXELS) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IllegalArgumentException("不支持的图片格式或图片数据损坏")
        try {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "图片转换失败" }
            val normalized = output.toByteArray()
            require(normalized.size <= MAX_INPUT_BYTES) { "处理后的图片超过 20 MB" }
            return normalized
        } finally {
            bitmap.recycle()
        }
    }
}
