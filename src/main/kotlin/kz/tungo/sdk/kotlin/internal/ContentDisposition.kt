package kz.tungo.sdk.kotlin.internal

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * The file name a `Content-Disposition` header suggests, or null when the header is absent or
 * names no file. `filename*` (RFC 5987, UTF-8) wins over `filename` in any order; a `filename*`
 * in another charset or with bad encoding is ignored. The name is returned as sent: it is not a
 * safe path.
 */
internal fun contentDispositionFilename(header: String?): String? {
    if (header == null) return null
    val params = dispositionParams(header)
    val extended = params["filename*"]
    if (extended != null) {
        val first = extended.indexOf('\'')
        if (first >= 0 && extended.substring(0, first).equals("utf-8", ignoreCase = true)) {
            val second = extended.indexOf('\'', first + 1)
            if (second >= 0) {
                val decoded = percentDecodeUtf8(extended.substring(second + 1))
                if (!decoded.isNullOrEmpty()) return decoded
            }
        }
    }
    return params["filename"]?.takeIf { it.isNotEmpty() }
}

/** The parameters after the disposition type: lower-case names, unquoted values, the first wins. */
private fun dispositionParams(header: String): Map<String, String> {
    val parts = ArrayList<String>()
    val current = StringBuilder()
    var quoted = false
    var escaped = false
    for (c in header) {
        when {
            escaped -> escaped = false
            quoted && c == '\\' -> escaped = true
            c == '"' -> quoted = !quoted
            c == ';' && !quoted -> {
                parts.add(current.toString())
                current.setLength(0)
                continue
            }
        }
        current.append(c)
    }
    parts.add(current.toString())
    val out = HashMap<String, String>()
    for (part in parts.drop(1)) {
        val eq = part.indexOf('=')
        if (eq < 0) continue
        val name = part.substring(0, eq).trim().lowercase(Locale.ROOT)
        var value = part.substring(eq + 1).trim()
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            val unquoted = StringBuilder()
            var escape = false
            for (c in value.substring(1, value.length - 1)) {
                if (!escape && c == '\\') {
                    escape = true
                    continue
                }
                escape = false
                unquoted.append(c)
            }
            value = unquoted.toString()
        }
        if (name !in out) out[name] = value
    }
    return out
}

/** Decodes percent-encoded UTF-8; null when an escape is malformed or the bytes are not UTF-8. */
private fun percentDecodeUtf8(encoded: String): String? {
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < encoded.length) {
        val c = encoded[i]
        if (c == '%') {
            if (i + 2 >= encoded.length) return null
            val hi = Character.digit(encoded[i + 1], 16)
            val lo = Character.digit(encoded[i + 2], 16)
            if (hi < 0 || lo < 0) return null
            bytes.write(hi * 16 + lo)
            i += 3
        } else {
            val end = if (Character.isHighSurrogate(c) && i + 1 < encoded.length) i + 2 else i + 1
            val utf8 = encoded.substring(i, end).toByteArray(Charsets.UTF_8)
            bytes.write(utf8, 0, utf8.size)
            i = end
        }
    }
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes.toByteArray()))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
