package com.hypercat.ai.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.DataOutputStream
import java.io.OutputStream
import java.io.BufferedOutputStream
import java.io.File
import kotlin.math.min

/**
 * Writes a layered, 8-bit RGBA PSD that can be opened by desktop PSD/Cubism workflows.
 * The original artwork is retained as a bottom reference layer; polygon cutouts are
 * separate transparent layers positioned in the original canvas coordinate system.
 */
object AvatarPsdExporter {
    private data class Layer(
        val name: String,
        val file: File,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int
    )

    fun export(context: Context, projectId: String, destination: OutputStream) {
        val project = AvatarWorkshopStore.list(context).firstOrNull { it.id == projectId }
            ?: throw IllegalArgumentException("找不到这个素材工程")
        val sourceFile = File(project.imagePath)
        val sourceOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, sourceOptions)
        val width = sourceOptions.outWidth
        val height = sourceOptions.outHeight
        require(width in 1..16384 && height in 1..16384 && width.toLong() * height <= 8_000_000L) {
            "PSD 画布尺寸超出手机端导出限制"
        }

        val layers = AvatarWorkshopStore.listLayers(context, projectId).map { layer ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(layer.imagePath, options)
            require(options.outWidth > 0 && options.outHeight > 0) { "图层图片损坏：${layer.name}" }
            require(layer.sourceWidth == width && layer.sourceHeight == height) { "图层与源图片尺寸不一致：${layer.name}" }
            require(layer.x >= 0 && layer.y >= 0 && layer.x + options.outWidth <= width && layer.y + options.outHeight <= height) {
                "图层位置超出源画布：${layer.name}"
            }
            Layer(layer.name, File(layer.imagePath), layer.x, layer.y, options.outWidth, options.outHeight)
        }
        require(layers.isNotEmpty()) { "请先至少拆分一个透明图层，再导出 PSD" }
        require(layers.size <= 80) { "单个 PSD 最多支持 80 个手工图层" }

        // Keep the original full illustration as the bottom reference layer.
        val allLayers = layers + Layer("原始立绘（参考）", sourceFile, 0, 0, width, height)
        val layerInfoLength = 2L +
            allLayers.sumOf { recordLength(it).toLong() } +
            allLayers.sumOf { layer -> 4L * (2L + layer.width.toLong() * layer.height) }
        val layerMaskLength = layerInfoLength + 8L
        val compositeLength = 2L + 4L * width.toLong() * height
        require(layerMaskLength <= Int.MAX_VALUE && compositeLength <= Int.MAX_VALUE) {
            "PSD 文件超过 2 GB，无法在手机端安全导出"
        }

        DataOutputStream(BufferedOutputStream(destination)).use { out ->
            // PSD file header: 4-channel, 8-bit RGB.
            out.writeBytes("8BPS")
            out.writeShort(1)
            out.write(ByteArray(6))
            out.writeShort(4)
            out.writeInt(height)
            out.writeInt(width)
            out.writeShort(8)
            out.writeShort(3)
            out.writeInt(0) // Color mode data
            out.writeInt(0) // Image resources
            out.writeInt(layerMaskLength.toInt())
            out.writeInt(layerInfoLength.toInt())
            out.writeShort(allLayers.size)
            allLayers.forEach { writeLayerRecord(out, it) }
            allLayers.forEach { writeLayerPixels(out, it) }
            out.writeInt(0) // Global layer mask info

            // Flattened composite preview; individual cutout layers remain editable above it.
            writeBitmapChannels(out, sourceFile, width, height, false)
        }
    }

    private fun recordLength(layer: Layer): Int {
        val nameBytes = layer.name.toByteArray(Charsets.UTF_8).take(255).toByteArray()
        val pascalLength = ((1 + nameBytes.size + 3) / 4) * 4
        val unicodeLength = layer.name.take(255).length
        val unicodeBlockLength = 12 + 4 + unicodeLength * 2
        val extraLength = 4 + 4 + pascalLength + unicodeBlockLength
        return 16 + 2 + 24 + 8 + 4 + extraLength
    }

    private fun writeLayerRecord(out: DataOutputStream, layer: Layer) {
        out.writeInt(layer.y)
        out.writeInt(layer.x)
        out.writeInt(layer.y + layer.height)
        out.writeInt(layer.x + layer.width)
        out.writeShort(4)
        listOf(0, 1, 2, -1).forEach { channel ->
            out.writeShort(channel)
            out.writeInt((2L + layer.width.toLong() * layer.height).toInt())
        }
        out.writeBytes("8BIM")
        out.writeBytes("norm")
        out.writeByte(255) // opacity
        out.writeByte(0)   // clipping
        out.writeByte(0)   // flags: visible
        out.writeByte(0)
        val name = "Layer".toByteArray(Charsets.US_ASCII)
        val paddedLength = ((1 + name.size + 3) / 4) * 4
        val unicodeName = layer.name.take(255)
        val unicodeBlockLength = 12 + 4 + unicodeName.length * 2
        val extraLength = 4 + 4 + paddedLength + unicodeBlockLength
        out.writeInt(extraLength)
        out.writeInt(0) // Layer mask data
        out.writeInt(0) // Blending ranges
        out.writeByte(name.size)
        out.write(name)
        repeat(paddedLength - 1 - name.size) { out.writeByte(0) }
        out.writeBytes("8BIM")
        out.writeBytes("luni")
        out.writeInt(4 + unicodeName.length * 2)
        out.writeInt(unicodeName.length)
        unicodeName.forEach { out.writeShort(it.code) }
    }

    private fun writeLayerPixels(out: DataOutputStream, layer: Layer) {
        val bitmap = BitmapFactory.decodeFile(layer.file.absolutePath)
            ?: throw IllegalArgumentException("无法读取图层：${layer.name}")
        try {
            require(bitmap.width == layer.width && bitmap.height == layer.height) { "图层尺寸发生变化：${layer.name}" }
            writeBitmapChannels(out, bitmap, true)
        } finally {
            bitmap.recycle()
        }
    }

    private fun writeBitmapChannels(out: DataOutputStream, file: File, width: Int, height: Int, perChannelCompression: Boolean) {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalArgumentException("源图片无法读取")
        try {
            require(bitmap.width == width && bitmap.height == height) { "源图片尺寸发生变化" }
            writeBitmapChannels(out, bitmap, perChannelCompression)
        } finally {
            bitmap.recycle()
        }
    }

    private fun writeBitmapChannels(out: DataOutputStream, bitmap: Bitmap, perChannelCompression: Boolean) {
        val row = IntArray(bitmap.width)
        // PSD channel order is planar R, G, B, A. Layer channels each carry a compression word;
        // the flattened composite carries exactly one compression word for the whole image.
        if (!perChannelCompression) out.writeShort(0)
        for (channel in 0..3) {
            if (perChannelCompression) out.writeShort(0)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (pixel in row) {
                    val value = when (channel) {
                        0 -> (pixel ushr 16) and 0xff
                        1 -> (pixel ushr 8) and 0xff
                        2 -> pixel and 0xff
                        else -> (pixel ushr 24) and 0xff
                    }
                    out.writeByte(value)
                }
            }
        }
    }
}
