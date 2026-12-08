package android.graphics

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.extension.compat.TachiyomiCatalogueSourceAdapter
import mihon.extension.host.ExtensionAndroidApiAudit
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.imageio.ImageIO
import mihon.extension.source.model.Page as SdkPage

class GraphicsPipelineCompatibilityTest {

    @Test
    fun `JMComic-style vertical slice descrambling via decodeStream and Canvas succeeds pixel-exact`() {
        val original = createFourBandImage(width = 8, height = 16)
        val scrambled = scrambleVerticalSlices(original, rows = 4)
        val scrambledBytes = encodePng(scrambled)

        val unscrambledBytes = descrambleStreamLikeJmComic(ByteArrayInputStream(scrambledBytes), rows = 4)
        val result = ImageIO.read(ByteArrayInputStream(unscrambledBytes))

        result.width shouldBe 8
        result.height shouldBe 16
        for (y in 0 until 16) {
            for (x in 0 until 8) {
                result.getRGB(x, y) shouldBe original.getRGB(x, y)
            }
        }
    }

    @Test
    fun `HttpSource getImage with OkHttp descrambling interceptor returns unscrambled image bytes`(): Unit =
        runBlocking {
            val original = createFourBandImage(width = 8, height = 16)
            val scrambledBytes = encodePng(scrambleVerticalSlices(original, rows = 4))

            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    val unscrambled = response.body.byteStream().use { stream ->
                        descrambleStreamLikeJmComic(stream, rows = 4)
                    }
                    response.newBuilder()
                        .body(unscrambled.toResponseBody("image/png".toMediaType()))
                        .build()
                }
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(scrambledBytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }
                .build()

            val source = object : HttpSource() {
                override val name = "JMComic Test"
                override val baseUrl = "https://example.test"
                override val lang = "zh"
                override val supportsLatest = false
                override val client: OkHttpClient = client
                override fun headersBuilder() = Headers.Builder()
                override fun popularMangaRequest(page: Int) = throw UnsupportedOperationException()
                override fun popularMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()
                override fun searchMangaRequest(
                    page: Int,
                    query: String,
                    filters: eu.kanade.tachiyomi.source.model.FilterList,
                ) = throw UnsupportedOperationException()
                override fun searchMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()
                override fun mangaDetailsParse(response: Response): SManga = throw UnsupportedOperationException()
                override fun chapterListParse(
                    response: Response,
                ): List<SChapter> = throw UnsupportedOperationException()
                override fun pageListParse(response: Response): List<Page> = throw UnsupportedOperationException()
            }

            val adapter = TachiyomiCatalogueSourceAdapter(source)
            val bytes = adapter.getImage(SdkPage(index = 0, url = "/p/0", imageUrl = "https://example.test/p/0.png"))
            val decoded = ImageIO.read(ByteArrayInputStream(bytes))

            decoded.width shouldBe 8
            decoded.height shouldBe 16
            decoded.getRGB(0, 0) shouldBe original.getRGB(0, 0)
            decoded.getRGB(0, 12) shouldBe original.getRGB(0, 12)
        }

    @Test
    fun `BitmapRegionDecoder decodes tiles and Canvas stitches them accurately`() {
        val original = createFourBandImage(width = 8, height = 16)
        val bytes = encodePng(original)

        val decoder = BitmapRegionDecoder.newInstance(ByteArrayInputStream(bytes), false)
        decoder.getWidth() shouldBe 8
        decoder.getHeight() shouldBe 16

        val stitched = Bitmap.createBitmap(8, 16, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(stitched)
        val topHalf = decoder.decodeRegion(Rect(0, 0, 8, 8), null)
        val bottomHalf = decoder.decodeRegion(Rect(0, 8, 8, 16), null)
        canvas.drawBitmap(topHalf, 0f, 0f, null)
        canvas.drawBitmap(bottomHalf, 0f, 8f, null)
        topHalf.recycle()
        bottomHalf.recycle()
        decoder.recycle()
        decoder.isRecycled() shouldBe true

        for (y in 0 until 16) {
            stitched.getPixel(3, y) shouldBe original.getRGB(3, y)
        }
        stitched.recycle()
    }

    @Test
    fun `BitmapFactory options, Matrix transforms, and indexed PNG normalization work cleanly`() {
        // Indexed PNG (palette color model) normalized cleanly for mutation.
        val indexed = BufferedImage(4, 4, BufferedImage.TYPE_BYTE_INDEXED).apply {
            setRGB(0, 0, Color.RED)
            setRGB(3, 3, Color.BLUE)
        }
        val pngBytes = encodePng(indexed)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(ByteArrayInputStream(pngBytes), null, boundsOpts) shouldBe null
        boundsOpts.outWidth shouldBe 4
        boundsOpts.outHeight shouldBe 4
        boundsOpts.outMimeType shouldBe "image/png"

        val mutableOpts = BitmapFactory.Options().apply { inMutable = true }
        val decoded = requireNotNull(BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size, mutableOpts))
        decoded.isMutable() shouldBe true
        decoded.setPixel(1, 1, Color.GREEN)
        decoded.getPixel(1, 1) shouldBe Color.GREEN

        // 180-degree rotation via Matrix + Bitmap.createBitmap
        val matrix = Matrix().apply { postRotate(180f) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, 4, 4, matrix, false)
        rotated.getWidth() shouldBe 4
        rotated.getHeight() shouldBe 4

        val scaled = Bitmap.createScaledBitmap(decoded, 8, 8, true)
        scaled.getWidth() shouldBe 8
        scaled.getHeight() shouldBe 8

        decoded.recycle()
        rotated.recycle()
        scaled.recycle()
    }

    @Test
    fun `ExtensionAndroidApiAudit passes clean graphics bytecode and flags missing Android symbols`() {
        val cleanClassBytes = GraphicsPipelineCompatibilityTest::class.java
            .getResourceAsStream("GraphicsPipelineCompatibilityTest.class")!!
            .use { it.readBytes() }
        val cleanReport = ExtensionAndroidApiAudit.auditClasses(listOf(cleanClassBytes))
        cleanReport.isClean shouldBe true

        val brokenBytes = buildSyntheticBrokenClass()
        val brokenReport = ExtensionAndroidApiAudit.auditClasses(listOf(brokenBytes))
        brokenReport.isClean shouldBe false
        brokenReport.missingClasses shouldContain "android/graphics/MissingStubClass"
        brokenReport.missingMethods shouldContain "android/graphics/BitmapFactory.nonExistentDecode()V"
    }

    private fun descrambleStreamLikeJmComic(inputStream: InputStream, rows: Int): ByteArray {
        val input = requireNotNull(BitmapFactory.decodeStream(inputStream))
        val width = input.getWidth()
        val height = input.getHeight()
        val resultBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(resultBitmap)
        val sliceHeight = height / rows
        val remainder = height % rows
        for (i in 0 until rows) {
            val h = if (i == 0) sliceHeight + remainder else sliceHeight
            val srcTop = height - (i + 1) * sliceHeight - if (i == 0) remainder else 0
            val dstTop = if (i == 0) 0 else remainder + i * sliceHeight
            canvas.drawBitmap(
                input,
                Rect(0, srcTop, width, srcTop + h),
                Rect(0, dstTop, width, dstTop + h),
                null,
            )
        }
        val out = ByteArrayOutputStream()
        resultBitmap.compress(Bitmap.CompressFormat.PNG, 100, out) shouldBe true
        input.recycle()
        resultBitmap.recycle()
        return out.toByteArray()
    }

    private fun createFourBandImage(width: Int, height: Int): BufferedImage {
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val bandHeight = height / colors.size
        return BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply {
            for (y in 0 until height) {
                val color = colors[(y / bandHeight).coerceAtMost(colors.lastIndex)]
                for (x in 0 until width) setRGB(x, y, color)
            }
        }
    }

    private fun scrambleVerticalSlices(source: BufferedImage, rows: Int): BufferedImage {
        val width = source.width
        val height = source.height
        val sliceHeight = height / rows
        val target = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = target.createGraphics()
        try {
            for (i in 0 until rows) {
                val srcTop = i * sliceHeight
                val dstTop = height - (i + 1) * sliceHeight
                g.drawImage(
                    source,
                    0,
                    dstTop,
                    width,
                    dstTop + sliceHeight,
                    0,
                    srcTop,
                    width,
                    srcTop + sliceHeight,
                    null,
                )
            }
        } finally {
            g.dispose()
        }
        return target
    }

    private fun encodePng(image: BufferedImage): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()

    private fun buildSyntheticBrokenClass(): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/SyntheticExtension", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "probe", "()V", null, null)
        mv.visitCode()
        mv.visitMethodInsn(
            Opcodes.INVOKESTATIC,
            "android/graphics/BitmapFactory",
            "nonExistentDecode",
            "()V",
            false,
        )
        mv.visitTypeInsn(Opcodes.NEW, "android/graphics/MissingStubClass")
        mv.visitInsn(Opcodes.POP)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(2, 0)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }
}
