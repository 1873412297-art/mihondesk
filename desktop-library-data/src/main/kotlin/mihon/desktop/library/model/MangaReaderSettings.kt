package mihon.desktop.library.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import mihon.reader.layout.DualPageSplit
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode

/**
 * Per-manga reader settings override.
 *
 * Each field is nullable: `null` signifies "follow global settings", while a non-null
 * value represents an explicit override for this specific manga.
 */
@Serializable
data class MangaReaderSettingsOverride(
    val readingMode: ReadingMode? = null,
    val scaleMode: ScaleMode? = null,
    val dualPageSplit: DualPageSplit? = null,
    val dualPageRotateToFit: Boolean? = null,
    val dualPageSeamless: Boolean? = null,
    val coverOffset: Boolean? = null,
    val cropBorders: Boolean? = null,
    val cropBordersWebtoon: Boolean? = null,
    val webtoonMaxWidth: Int? = null,
    val webtoonSidePadding: Int? = null,
    val preloadPages: Int? = null,
) {
    val isEmpty: Boolean
        get() = readingMode == null &&
            scaleMode == null &&
            dualPageSplit == null &&
            dualPageRotateToFit == null &&
            dualPageSeamless == null &&
            coverOffset == null &&
            cropBorders == null &&
            cropBordersWebtoon == null &&
            webtoonMaxWidth == null &&
            webtoonSidePadding == null &&
            preloadPages == null
}

/**
 * Manages encoding and decoding of per-manga reader settings overrides.
 *
 * ReadingMode is aligned with Android Tachiyomi/Mihon `viewer_flags` (lower 3 bits 0x07),
 * ensuring bidirectional compatibility with Android backup imports/exports and sync.
 * Preload pages and extended desktop options are preserved in `memo_json` under the
 * `"readerSettings"` object key.
 */
object MangaReaderSettings {
    const val VIEWER_MASK: Long = 0x00000007L

    fun readingModeFromViewerFlags(flags: Long): ReadingMode? = when ((flags and VIEWER_MASK).toInt()) {
        1 -> ReadingMode.SINGLE_LTR
        2 -> ReadingMode.SINGLE_RTL
        3 -> ReadingMode.VERTICAL
        4, 5 -> ReadingMode.WEBTOON
        6 -> ReadingMode.DUAL_LTR
        7 -> ReadingMode.DUAL_RTL
        else -> null
    }

    fun encodeViewerFlags(currentFlags: Long, mode: ReadingMode?): Long {
        val cleared = currentFlags and VIEWER_MASK.inv()
        val flagValue = when (mode) {
            null -> 0L
            ReadingMode.SINGLE_LTR -> 1L
            ReadingMode.SINGLE_RTL -> 2L
            ReadingMode.VERTICAL -> 3L
            ReadingMode.WEBTOON -> 4L
            ReadingMode.DUAL_LTR -> 6L
            ReadingMode.DUAL_RTL -> 7L
        }
        return cleared or flagValue
    }

    fun parse(viewerFlags: Long, memoJson: String): MangaReaderSettingsOverride {
        val root = runCatching { Json.parseToJsonElement(memoJson) as? JsonObject }.getOrNull()
        val readerObj = root?.get("readerSettings") as? JsonObject
        val readingMode = readerObj.enumOrNull<ReadingMode>("readingMode")
            ?: readingModeFromViewerFlags(viewerFlags)
        return MangaReaderSettingsOverride(
            readingMode = readingMode,
            scaleMode = readerObj.enumOrNull<ScaleMode>("scaleMode"),
            dualPageSplit = readerObj.enumOrNull<DualPageSplit>("dualPageSplit"),
            dualPageRotateToFit = readerObj.boolOrNull("dualPageRotateToFit"),
            dualPageSeamless = readerObj.boolOrNull("dualPageSeamless"),
            coverOffset = readerObj.boolOrNull("coverOffset"),
            cropBorders = readerObj.boolOrNull("cropBorders"),
            cropBordersWebtoon = readerObj.boolOrNull("cropBordersWebtoon"),
            webtoonMaxWidth = readerObj.intOrNull("webtoonMaxWidth")?.coerceIn(0, 1600),
            webtoonSidePadding = readerObj.intOrNull("webtoonSidePadding")?.coerceIn(0, 30),
            preloadPages = readerObj.intOrNull("preloadPages")?.coerceIn(1, 10),
        )
    }

    fun encode(memoJson: String, override: MangaReaderSettingsOverride?): String {
        val root = when (val parsed = runCatching { Json.parseToJsonElement(memoJson) }.getOrNull()) {
            null -> JsonObject(emptyMap())
            is JsonObject -> parsed
            // Valid JSON but not an object (e.g. an array or primitive): there is no object to
            // merge the override into, so preserve the original content untouched.
            else -> return memoJson
        }
        if (override == null || override.isEmpty) {
            return Json.encodeToString(JsonObject(root - "readerSettings"))
        }
        val objMap = encodeOverrideFields(override)
        return Json.encodeToString(JsonObject(root + ("readerSettings" to JsonObject(objMap))))
    }

    private fun encodeOverrideFields(override: MangaReaderSettingsOverride): Map<String, JsonPrimitive> =
        buildMap {
            override.readingMode?.let { put("readingMode", JsonPrimitive(it.name)) }
            override.scaleMode?.let { put("scaleMode", JsonPrimitive(it.name)) }
            override.dualPageSplit?.let { put("dualPageSplit", JsonPrimitive(it.name)) }
            override.dualPageRotateToFit?.let { put("dualPageRotateToFit", JsonPrimitive(it)) }
            override.dualPageSeamless?.let { put("dualPageSeamless", JsonPrimitive(it)) }
            override.coverOffset?.let { put("coverOffset", JsonPrimitive(it)) }
            override.cropBorders?.let { put("cropBorders", JsonPrimitive(it)) }
            override.cropBordersWebtoon?.let { put("cropBordersWebtoon", JsonPrimitive(it)) }
            override.webtoonMaxWidth?.let { put("webtoonMaxWidth", JsonPrimitive(it)) }
            override.webtoonSidePadding?.let { put("webtoonSidePadding", JsonPrimitive(it)) }
            override.preloadPages?.let { put("preloadPages", JsonPrimitive(it)) }
        }

    private inline fun <reified T : Enum<T>> JsonObject?.enumOrNull(key: String): T? =
        this?.get(key)?.jsonPrimitive?.contentOrNull?.let { name ->
            runCatching { enumValueOf<T>(name) }.getOrNull()
        }

    private fun JsonObject?.boolOrNull(key: String): Boolean? =
        this?.get(key)?.jsonPrimitive?.booleanOrNull

    private fun JsonObject?.intOrNull(key: String): Int? =
        this?.get(key)?.jsonPrimitive?.intOrNull
}

val MangaDetails.readerSettingsOverride: MangaReaderSettingsOverride?
    get() = MangaReaderSettings.parse(viewerFlags, memoJson).takeUnless { it.isEmpty }
