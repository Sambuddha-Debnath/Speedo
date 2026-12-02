package com.speedo.core

import java.net.URLDecoder

/** What the iPhone sent, before any network lookup. */
sealed interface DestinationRequest {
    /** Coordinates were in the input. */
    data class Resolved(val destination: Destination) : DestinationRequest

    /** Free text, such as an address or a place name: needs a search. */
    data class Search(val query: String) : DestinationRequest

    /** A short or unknown link: follow its redirects, then parse again. */
    data class FollowLink(val url: String, val nameHint: String?) : DestinationRequest
}

/**
 * Turns what an iOS Shortcut or the share sheet sends into a destination: plain coordinates,
 * a geo: URI, Apple Maps and Google Maps links (long or short), or plain text to search for.
 */
object DestinationParser {
    private val COORDS = Regex("""^\s*\(?\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*\)?\s*$""")
    private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val GOOGLE_PLACE = Regex("""!3d(-?\d{1,2}\.\d+)!4d(-?\d{1,3}\.\d+)""")
    private val GOOGLE_AT = Regex("""@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)""")
    private val GOOGLE_PLACE_NAME = Regex("""/maps/place/([^/@?]+)""")
    private val ANY_COORDS_IN_PAGE = listOf(
        Regex("""(?:coordinate|ll|center|destination|daddr|query|q)=(-?\d{1,2}\.\d+)(?:,|%2C)(-?\d{1,3}\.\d+)""", RegexOption.IGNORE_CASE),
        Regex(""""latitude"\s*:\s*(-?\d{1,2}\.\d+)\s*,\s*"longitude"\s*:\s*(-?\d{1,3}\.\d+)"""),
        GOOGLE_PLACE,
        GOOGLE_AT,
    )
    private val SHORT_HOSTS = setOf("maps.app.goo.gl", "goo.gl", "g.co", "maps.apple", "apple.co", "bit.ly")

    fun parse(input: String?): DestinationRequest? {
        val text = input?.trim().orEmpty()
        if (text.isEmpty()) return null
        coords(text, null)?.let { return DestinationRequest.Resolved(it) }
        if (text.startsWith("geo:", ignoreCase = true)) return parseGeo(text)
        val match = URL.find(text)
        if (match != null) {
            val url = match.value.trimEnd('.', ',', ')', '>', '"', '\'')
            val hint = text.replace(match.value, "\n").lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            return parseUrl(url, hint)
        }
        return DestinationRequest.Search(text)
    }

    fun parseUrl(url: String, nameHint: String? = null): DestinationRequest? {
        val host = hostOf(url) ?: return null
        val path = pathOf(url)
        val params = queryParams(url)
        if (host in SHORT_HOSTS || (host.endsWith("apple.com") && path.startsWith("/p/"))) {
            return DestinationRequest.FollowLink(url, nameHint)
        }
        if (host == "maps.apple.com" || host.endsWith(".apple.com") && path.contains("map")) {
            val name = params["name"] ?: params["q"]?.takeIf { coords(it, null) == null } ?: params["address"] ?: nameHint
            for (key in listOf("coordinate", "ll", "daddr", "sll", "q")) {
                coords(params[key], name)?.let { return DestinationRequest.Resolved(it) }
            }
            val text = params["daddr"] ?: params["address"] ?: params["q"] ?: params["name"]
            return text?.let { DestinationRequest.Search(it) } ?: DestinationRequest.FollowLink(url, nameHint)
        }
        if (isGoogleMaps(host, path)) {
            val placeName = GOOGLE_PLACE_NAME.find(path)?.groupValues?.get(1)?.let { decode(it) }
            val name = placeName ?: nameHint
            GOOGLE_PLACE.find(url)?.let { m -> pair(m, name)?.let { return DestinationRequest.Resolved(it) } }
            for (key in listOf("destination", "daddr", "query", "q", "ll")) {
                coords(params[key], name)?.let { return DestinationRequest.Resolved(it) }
            }
            GOOGLE_AT.find(url)?.let { m -> pair(m, name)?.let { return DestinationRequest.Resolved(it) } }
            val text = params["destination"] ?: params["daddr"] ?: params["query"] ?: params["q"] ?: placeName
            return text?.let { DestinationRequest.Search(it) }
        }
        return DestinationRequest.FollowLink(url, nameHint)
    }

    /** Last resort for a page that a short link led to: any coordinates written in it. */
    fun findCoordinatesInPage(page: String, name: String?): Destination? {
        for (pattern in ANY_COORDS_IN_PAGE) {
            pattern.find(page)?.let { m -> pair(m, name)?.let { return it } }
        }
        return null
    }

    private fun parseGeo(text: String): DestinationRequest? {
        val body = text.substringAfter(':')
        val point = body.substringBefore('?').substringBefore(';')
        val label = queryParams(text)["q"]
        coords(point, null)?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let {
            val name = label?.substringAfter('(', "")?.substringBefore(')')?.ifBlank { null }
            return DestinationRequest.Resolved(it.copy(name = name))
        }
        if (label != null) {
            coords(label.substringBefore('('), label.substringAfter('(', "").substringBefore(')').ifBlank { null })
                ?.let { return DestinationRequest.Resolved(it) }
            return DestinationRequest.Search(label)
        }
        return null
    }

    private fun isGoogleMaps(host: String, path: String): Boolean =
        host.startsWith("maps.google.") || (host.contains("google.") && path.startsWith("/maps"))

    private fun pair(m: MatchResult, name: String?): Destination? =
        coords("${m.groupValues[1]},${m.groupValues[2]}", name)

    private fun coords(text: String?, name: String?): Destination? {
        val m = COORDS.matchEntire(text ?: return null) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return Destination(lat, lon, name?.trim()?.ifBlank { null })
    }

    private fun hostOf(url: String): String? =
        url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfter('@').substringBefore(':').lowercase().ifBlank { null }

    private fun pathOf(url: String): String {
        val rest = url.substringAfter("://", "")
        val slash = rest.indexOf('/')
        if (slash < 0) return ""
        return rest.substring(slash).substringBefore('?').substringBefore('#')
    }

    internal fun queryParams(url: String): Map<String, String> {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val key = decode(part.substringBefore('='))
            val value = decode(part.substringAfter('=', ""))
            if (key !in out) out[key] = value
        }
        return out
    }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}
