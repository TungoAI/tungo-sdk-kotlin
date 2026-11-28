package kz.tungo.sdk.kotlin

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.OpenOption
import java.nio.file.Path
import kz.tungo.sdk.kotlin.internal.contentDispositionFilename

/**
 * A file downloaded from the API (a chat file, a proposal or batch export): its bytes, read whole
 * into memory, the file name the server suggests, the media type, and the HTTP details of the
 * response.
 *
 * The file name comes from `Content-Disposition`: the UTF-8 `filename*` when present, otherwise
 * `filename`. It is the server's suggestion, not a safe path: do not build a path from it unchecked.
 */
public class DownloadedFile internal constructor(
    /** The bytes of the file exactly as received. */
    public val content: ByteArray,
    /** HTTP status code. */
    public val status: Int,
    /** Response headers. */
    public val headers: ResponseHeaders,
) {
    /** The file name from `Content-Disposition` as sent (not a safe path); null when the server sent none. */
    public val filename: String? = contentDispositionFilename(headers["Content-Disposition"])

    /** The `Content-Type` of the response as sent, parameters included; null when it is absent. */
    public val contentType: String? get() = headers["Content-Type"]

    /** The number of bytes. */
    public val size: Int get() = content.size

    /** Request id assigned by the API (header x-request-id). */
    public val requestId: String? get() = headers["x-request-id"]

    /** Rate-limit state reported by this response; null when the headers are absent. */
    public val rateLimit: RateLimit? get() = RateLimit.from(headers)

    /** A stream over the bytes of the file, without copying them. */
    public fun inputStream(): InputStream = ByteArrayInputStream(content)

    /** Writes the bytes to [path] (as [Files.write] with [options]) and returns the path. */
    public fun writeTo(path: Path, vararg options: OpenOption): Path = Files.write(path, content, *options)

    override fun toString(): String = "DownloadedFile(filename=$filename, contentType=$contentType, size=$size, requestId=$requestId)"
}
