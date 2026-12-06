package android.graphics

import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** JVM implementation of the pixel operations used by source image interceptors. */
class Bitmap internal constructor(private var image: BufferedImage?) {
    enum class CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }
    private fun pixels() = checkNotNull(image) { "Bitmap has been recycled" }
    fun getWidth(): Int = pixels().width
    fun getHeight(): Int = pixels().height
    fun setPixels(colors: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        pixels().setRGB(x, y, width, height, colors, offset, stride)
    }
    fun getPixels(colors: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        pixels().getRGB(x, y, width, height, colors, offset, stride)
    }
    fun recycle() {
        image?.flush()
        image = null
    }
    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean {
        require(quality in 0..100)
        if (format == CompressFormat.PNG) return writeFastPng(pixels(), stream)
        if (format == CompressFormat.JPEG) return writeJpeg(pixels(), quality, stream)
        val executable = System.getProperty("mihon.reader.codec")?.let(::File)
            ?: System.getProperty("compose.application.resources.dir")?.let { File(it, "codec/magick.exe") }
            ?: System.getenv("APPDIR")?.let { File(it, "resources/codec/magick.exe") }
        if (executable != null && executable.isFile) {
            val encodedWithCodec = runCatching {
                val directory = java.nio.file.Files.createTempDirectory("mihon-bitmap-").toFile()
                try {
                    val input = File(directory, "input.png")
                    val output = File(directory, "output.webp")
                    writeFastPng(pixels(), input.outputStream().buffered()).also { ok -> check(ok) }
                    val process = ProcessBuilder(
                        executable.absolutePath, "-limit", "memory", "256MiB", "-limit", "map", "0",
                        "-limit", "disk", "256MiB", "-limit", "thread", "2", "-limit", "time", "30",
                        input.absolutePath, "-quality", quality.toString(),
                        "-define", "webp:lossless=${format == CompressFormat.WEBP_LOSSLESS}", output.absolutePath,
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
            if (encodedWithCodec) return true
        }
        val current = pixels()
        return if (format != CompressFormat.WEBP_LOSSLESS && quality < 100 && !current.colorModel.hasAlpha()) {
            writeJpeg(current, maxOf(quality, 90), stream)
        } else {
            writeFastPng(current, stream)
        }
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
}
