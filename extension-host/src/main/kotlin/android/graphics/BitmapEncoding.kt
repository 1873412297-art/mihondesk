package android.graphics

import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

internal fun findExternalCodecExecutable(): File? =
    System.getProperty("mihon.reader.codec")?.let(::File)
        ?: System.getProperty("compose.application.resources.dir")?.let { File(it, "codec/magick.exe") }
        ?: System.getenv("APPDIR")?.let { File(it, "resources/codec/magick.exe") }

internal fun normalizeBufferedImage(
    image: BufferedImage,
    preferredConfig: Bitmap.Config? = null,
    forceCopy: Boolean = false,
): BufferedImage {
    val targetType = when (preferredConfig) {
        Bitmap.Config.RGB_565 -> BufferedImage.TYPE_INT_RGB
        else -> BufferedImage.TYPE_INT_ARGB
    }
    val needsConversion = forceCopy ||
        image.type == BufferedImage.TYPE_CUSTOM ||
        image.type == BufferedImage.TYPE_BYTE_INDEXED ||
        image.type == BufferedImage.TYPE_BYTE_BINARY ||
        (preferredConfig != null && image.type != targetType)
    if (!needsConversion) return image
    return BufferedImage(image.width, image.height, targetType).also { target ->
        val graphics = target.createGraphics()
        try {
            graphics.drawImage(image, 0, 0, null)
        } finally {
            graphics.dispose()
        }
    }
}

internal fun decodeWithExternalCodec(bytes: ByteArray): BufferedImage? {
    val executable = findExternalCodecExecutable()?.takeIf { it.isFile } ?: return null
    return runCatching {
        val directory = Files.createTempDirectory("mihon-bitmap-dec-").toFile()
        try {
            val input = File(directory, "input.bin").apply { writeBytes(bytes) }
            val output = File(directory, "output.png")
            val process = ProcessBuilder(
                executable.absolutePath,
                "-limit",
                "memory",
                "256MiB",
                "-limit",
                "map",
                "0",
                "-limit",
                "disk",
                "256MiB",
                "-limit",
                "thread",
                "2",
                "-limit",
                "time",
                "30",
                input.absolutePath + "[0]",
                output.absolutePath,
            ).redirectErrorStream(true).redirectOutput(File(directory, "codec.log")).start()
            try {
                if (!process.waitFor(35, TimeUnit.SECONDS)) return@runCatching null
                if (process.exitValue() != 0 || !output.isFile) return@runCatching null
                ImageIO.read(output)
            } finally {
                if (process.isAlive) process.destroyForcibly().waitFor()
            }
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }.getOrNull()
}

internal fun compressBitmap(
    image: BufferedImage,
    format: Bitmap.CompressFormat,
    quality: Int,
    stream: OutputStream,
): Boolean {
    require(quality in 0..100)
    if (format == Bitmap.CompressFormat.PNG) return writeFastPng(image, stream)
    if (format == Bitmap.CompressFormat.JPEG) return writeJpeg(image, quality, stream)
    if (encodeWebpWithCodec(image, format, quality, stream)) return true
    return if (format != Bitmap.CompressFormat.WEBP_LOSSLESS && quality < 100 && !image.colorModel.hasAlpha()) {
        writeJpeg(image, maxOf(quality, 90), stream)
    } else {
        writeFastPng(image, stream)
    }
}

private fun encodeWebpWithCodec(
    image: BufferedImage,
    format: Bitmap.CompressFormat,
    quality: Int,
    stream: OutputStream,
): Boolean {
    val executable = findExternalCodecExecutable()?.takeIf { it.isFile } ?: return false
    return runCatching {
        val directory = Files.createTempDirectory("mihon-bitmap-").toFile()
        try {
            val input = File(directory, "input.png")
            val output = File(directory, "output.webp")
            input.outputStream().buffered().use { out -> check(writeFastPng(image, out)) }
            val process = ProcessBuilder(
                executable.absolutePath,
                "-limit",
                "memory",
                "256MiB",
                "-limit",
                "map",
                "0",
                "-limit",
                "disk",
                "256MiB",
                "-limit",
                "thread",
                "2",
                "-limit",
                "time",
                "30",
                input.absolutePath,
                "-quality",
                quality.toString(),
                "-define",
                "webp:lossless=${format == Bitmap.CompressFormat.WEBP_LOSSLESS}",
                output.absolutePath,
            ).redirectErrorStream(true).redirectOutput(File(directory, "codec.log")).start()
            try {
                check(process.waitFor(35, TimeUnit.SECONDS)) { "WebP encoding timed out" }
                check(process.exitValue() == 0 && output.isFile) { "WebP encoding failed" }
                output.inputStream().use { it.copyTo(stream) }
                true
            } finally {
                if (process.isAlive) process.destroyForcibly().waitFor()
            }
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }.getOrDefault(false)
}

private fun writeJpeg(image: BufferedImage, quality: Int, stream: OutputStream): Boolean {
    val rgb = if (image.type == BufferedImage.TYPE_INT_RGB) {
        image
    } else {
        BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB).also { target ->
            val graphics = target.createGraphics()
            try {
                graphics.drawImage(image, 0, 0, null)
            } finally {
                graphics.dispose()
            }
        }
    }
    val written = runCatching {
        val writers = ImageIO.getImageWritersByFormatName("jpeg")
        if (!writers.hasNext()) return@runCatching false
        val writer = writers.next()
        try {
            val param = writer.defaultWriteParam
            if (param.canWriteCompressed()) {
                param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                param.compressionQuality = (quality / 100f).coerceIn(0.01f, 1.0f)
            }
            ImageIO.createImageOutputStream(stream).use { output ->
                writer.output = output
                writer.write(null, IIOImage(rgb, null, null), param)
            }
            true
        } finally {
            writer.dispose()
        }
    }.getOrDefault(false)
    return written || ImageIO.write(rgb, "jpeg", stream)
}

private fun writeFastPng(image: BufferedImage, stream: OutputStream): Boolean {
    val written = runCatching {
        val writers = ImageIO.getImageWritersByFormatName("png")
        if (!writers.hasNext()) return@runCatching false
        val writer = writers.next()
        try {
            val param = writer.defaultWriteParam
            if (param.canWriteCompressed()) {
                param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                param.compressionQuality = 0.85f
            }
            ImageIO.createImageOutputStream(stream).use { output ->
                writer.output = output
                writer.write(null, IIOImage(image, null, null), param)
            }
            true
        } finally {
            writer.dispose()
        }
    }.getOrDefault(false)
    return written || ImageIO.write(image, "png", stream)
}
