package com.kanarek.player

/**
 * Cover art from ICY `StreamUrl`. Many stations put their homepage there, and the value comes from
 * the stream, so only an HTTPS link to a raster image counts.
 */
fun icyArtworkUrl(value: String?): String? {
    val url = value?.trim()?.takeIf { it.startsWith(HTTPS_PREFIX, ignoreCase = true) } ?: return null
    if (url.any(Char::isWhitespace)) return null
    val location = url.drop(HTTPS_PREFIX.length).substringBefore('#').substringBefore('?')
    val authority = location.substringBefore('/')
    if (authority.isEmpty() || '@' in authority) return null
    val path = location.drop(authority.length).lowercase()
    return url.takeIf { ICY_IMAGE_EXTENSIONS.any(path::endsWith) }
}

private const val HTTPS_PREFIX = "https://"
private val ICY_IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".png", ".webp")
