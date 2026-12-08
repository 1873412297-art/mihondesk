package mihon.companion.ui.components

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.Path.Companion.toOkioPath
import java.util.concurrent.TimeUnit

private const val COVER_DISK_CACHE_BYTES = 100L * 1024L * 1024L
private const val COVER_MEMORY_CACHE_PERCENT = 0.25
private const val COVER_CONNECT_TIMEOUT_SECONDS = 20L
private const val COVER_READ_TIMEOUT_SECONDS = 30L

internal const val COVER_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
internal const val COVER_ACCEPT_HEADER = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

private val RETRY_WITHOUT_REFERER_CODES = setOf(400, 401, 403)

/** Normalizes a manga thumbnail URL so Coil can fetch protocol-relative and trimmed links cleanly. */
fun normalizeCoverUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
    val lower = normalized.lowercase()
    return normalized.takeIf {
        lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("content://")
    }
}

/** Builds an origin-level Referer matching desktop-app's cover fetcher for anti-hotlink CDNs. */
fun coverOriginReferer(url: HttpUrl): String {
    val defaultPort = (url.scheme == "http" && url.port == 80) || (url.scheme == "https" && url.port == 443)
    val portPart = if (defaultPort) "" else ":${url.port}"
    return "${url.scheme}://${url.host}$portPart/"
}

/**
 * Adds browser headers + origin Referer so manga image CDNs do not reject Coil with HTTP 403,
 * and falls back once without Referer for strict CDNs that reject cross-origin Referers.
 */
class CoverHeaderInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()
        if (original.header("User-Agent") == null) {
            builder.header("User-Agent", COVER_USER_AGENT)
        }
        if (original.header("Accept") == null) {
            builder.header("Accept", COVER_ACCEPT_HEADER)
        }
        val addedSyntheticReferer = original.header("Referer") == null
        if (addedSyntheticReferer) {
            builder.header("Referer", coverOriginReferer(original.url))
        }
        val withHeaders = builder.build()
        val response = chain.proceed(withHeaders)
        if (!addedSyntheticReferer || response.code !in RETRY_WITHOUT_REFERER_CODES) {
            return response
        }
        response.close()
        return chain.proceed(withHeaders.newBuilder().removeHeader("Referer").build())
    }
}

fun createCoverImageLoader(context: PlatformContext): ImageLoader {
    val client = OkHttpClient.Builder()
        .addInterceptor(CoverHeaderInterceptor())
        .connectTimeout(COVER_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(COVER_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    return ImageLoader.Builder(context)
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, COVER_MEMORY_CACHE_PERCENT)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("cover_cache").toOkioPath())
                .maxSizeBytes(COVER_DISK_CACHE_BYTES)
                .build()
        }
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
        }
        .crossfade(true)
        .build()
}
