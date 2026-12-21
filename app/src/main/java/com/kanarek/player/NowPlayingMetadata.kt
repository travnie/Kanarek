package com.kanarek.player

import com.kanarek.data.Station
import java.net.URI

internal fun streamMetadataText(
    station: Station?,
    title: CharSequence?,
    artist: CharSequence?,
): String? {
    val normalizedTitle = title.normalizedMetadata()
    val normalizedArtist = artist.normalizedMetadata()
    val dynamicTitle =
        normalizedTitle?.takeUnless { value ->
            value.equals(station?.name, ignoreCase = true)
        }
    val dynamicArtist =
        normalizedArtist?.takeUnless { value ->
            value.equals(station?.groupTitle, ignoreCase = true) ||
                value.equals(station?.name, ignoreCase = true)
        }
    return listOfNotNull(dynamicArtist, dynamicTitle)
        .distinctBy(String::lowercase)
        .joinToString(" — ")
        .takeIf(String::isNotBlank)
}

private fun CharSequence?.normalizedMetadata(): String? =
    this
        ?.toString()
        ?.trim()
        ?.takeIf(String::isNotEmpty)

/**
 * Cover art from ICY `StreamUrl`. Many stations put their homepage there, and the value comes from
 * the stream, so only an HTTPS link to a raster image counts.
 */
internal fun icyArtworkUrl(value: String?): String? {
    val url = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (!"https".equals(uri.scheme, ignoreCase = true) || uri.host == null || uri.userInfo != null) return null
    val path = uri.path?.lowercase() ?: return null
    return url.takeIf { ICY_IMAGE_EXTENSIONS.any(path::endsWith) }
}

private val ICY_IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".png", ".webp")
