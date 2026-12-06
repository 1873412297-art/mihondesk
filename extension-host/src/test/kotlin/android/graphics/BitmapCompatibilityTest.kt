package android.graphics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class BitmapCompatibilityTest {
    @Test
    fun `source interceptors can decode mutable pixels and encode image without losing replacements`() {
        val original = BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB)
        val encoded = ByteArrayOutputStream().also { ImageIO.write(original, "png", it) }.toByteArray()
        val options = BitmapFactory.Options().apply { inMutable = true }
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(encoded, 0, encoded.size, options))
        bitmap.getWidth() shouldBe 3
        bitmap.getHeight() shouldBe 2
        bitmap.setPixels(intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt()), 0, 2, 1, 0, 2, 1)
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) shouldBe true
        val result = ImageIO.read(output.toByteArray().inputStream())
        result.getRGB(1, 0) shouldBe 0xffff0000.toInt()
        result.getRGB(2, 0) shouldBe 0xff00ff00.toInt()
        bitmap.recycle()
    }

    @Test
    fun `webp compress falls back cleanly when packaged encoder is unavailable`() {
        val original = BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB).apply {
            setRGB(0, 0, 0xff112233.toInt())
            setRGB(1, 1, 0xff445566.toInt())
        }
        listOf(
            Bitmap.CompressFormat.WEBP,
            Bitmap.CompressFormat.WEBP_LOSSY,
            Bitmap.CompressFormat.WEBP_LOSSLESS,
        ).forEach { format ->
            val bitmap = Bitmap(original)
            val output = ByteArrayOutputStream()
            bitmap.compress(format, 90, output) shouldBe true
            val decoded = ImageIO.read(output.toByteArray().inputStream())
            decoded.getRGB(0, 0) shouldBe 0xff112233.toInt()
            decoded.getRGB(1, 1) shouldBe 0xff445566.toInt()
        }
    }

    @Test
    fun `jpeg compress and opaque webp fallback produce valid images`() {
        val opaque = BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB).apply {
            setRGB(0, 0, 0x00ff0000)
            setRGB(3, 3, 0x000000ff)
        }
        val jpegOut = ByteArrayOutputStream()
        Bitmap(opaque).compress(Bitmap.CompressFormat.JPEG, 92, jpegOut) shouldBe true
        val jpegBytes = jpegOut.toByteArray()
        (jpegBytes[0] == 0xff.toByte() && jpegBytes[1] == 0xd8.toByte()) shouldBe true
        ImageIO.read(jpegBytes.inputStream()).let { img ->
            img.width shouldBe 4
            img.height shouldBe 4
        }

        val webpFallbackOut = ByteArrayOutputStream()
        Bitmap(opaque).compress(Bitmap.CompressFormat.WEBP, 90, webpFallbackOut) shouldBe true
        val fallbackBytes = webpFallbackOut.toByteArray()
        (fallbackBytes[0] == 0xff.toByte() && fallbackBytes[1] == 0xd8.toByte()) shouldBe true
        ImageIO.read(fallbackBytes.inputStream()).let { img ->
            img.width shouldBe 4
            img.height shouldBe 4
        }
    }
}
