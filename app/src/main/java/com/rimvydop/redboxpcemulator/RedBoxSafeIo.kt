package com.rimvydop.redboxpcemulator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.Charset

/**
 * Memory-safe bounded I/O, log reading, and bitmap decoding utilities (v1.5.1).
 *
 * Eliminates OutOfMemoryError crashes caused by unbounded StringBuilder allocations
 * (e.g. calling BufferedReader.readText() on large binary files, huge logcat dumps,
 * or full-resolution camera images).
 */
sealed class BoundedTextReadResult {
    data class Success(val text: String, val bytesRead: Long, val truncated: Boolean = false) : BoundedTextReadResult()
    data class TooLarge(val limitBytes: Long, val reportedSizeBytes: Long? = null) : BoundedTextReadResult()
    data class Error(val message: String) : BoundedTextReadResult()
}

data class SafDocumentMeta(
    val displayName: String,
    val sizeBytes: Long?
)

object RedBoxSafeIo {
    /** Max allowed single VM configuration JSON file (256 KB). */
    const val MAX_VM_CONFIG_JSON_BYTES: Long = 256L * 1024L

    /** Max allowed full RedBox backup JSON file (2 MB). */
    const val MAX_FULL_BACKUP_JSON_BYTES: Long = 2L * 1024L * 1024L

    /** Max allowed HTTP JSON response read (512 KB). */
    const val MAX_HTTP_RESPONSE_BYTES: Long = 512L * 1024L

    /** Max allowed live logcat output captured into memory (64 KB / 120 lines). */
    const val MAX_LOGCAT_BYTES: Int = 64 * 1024
    const val MAX_LOGCAT_LINES: Int = 120

    /** Defensive bounds on serialized VM metadata to prevent SharedPreferences/JSON bloat. */
    const val MAX_BACKUP_VM_COUNT: Int = 200
    const val MAX_VM_NAME_CHARS: Int = 120
    const val MAX_VM_NOTES_CHARS: Int = 8192
    const val MAX_QEMU_PARAMS_CHARS: Int = 4096
    const val MAX_PORT_FORWARDS_CHARS: Int = 1024

    /** Max target edge length in pixels for circular profile avatar thumbnails. */
    const val MAX_AVATAR_DIMENSION_PX: Int = 256

    /**
     * Reads UTF-8 text from [inputStream] strictly capped at [maxBytes].
     *
     * Never allows StringBuilder to grow unbounded: aborts immediately with
     * [BoundedTextReadResult.TooLarge] if input exceeds [maxBytes].
     */
    fun readUtf8Strict(
        inputStream: InputStream,
        maxBytes: Long,
        charset: Charset = Charsets.UTF_8
    ): BoundedTextReadResult {
        if (maxBytes <= 0L) {
            return BoundedTextReadResult.TooLarge(maxBytes)
        }
        return try {
            val maxInt = maxBytes.coerceAtMost(8L * 1024L * 1024L).toInt()
            val buffer = ByteArray(8192)
            val collected = java.io.ByteArrayOutputStream(minOf(4096, maxInt))
            var total = 0L

            while (true) {
                val read = inputStream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    return BoundedTextReadResult.TooLarge(limitBytes = maxBytes, reportedSizeBytes = total)
                }
                collected.write(buffer, 0, read)
            }

            BoundedTextReadResult.Success(
                text = collected.toString(charset.name()),
                bytesRead = total,
                truncated = false
            )
        } catch (_: OutOfMemoryError) {
            BoundedTextReadResult.TooLarge(limitBytes = maxBytes)
        } catch (error: Throwable) {
            BoundedTextReadResult.Error(error.message ?: error.javaClass.simpleName)
        }
    }

    /**
     * Reads UTF-8 text from [inputStream], truncating cleanly at [maxBytes] instead of failing.
     * Ideal for bounded HTTP error bodies or diagnostic streams.
     */
    fun readUtf8Truncated(
        inputStream: InputStream,
        maxBytes: Long,
        charset: Charset = Charsets.UTF_8
    ): BoundedTextReadResult {
        if (maxBytes <= 0L) {
            return BoundedTextReadResult.Success("", 0L, truncated = true)
        }
        return try {
            val cap = maxBytes.coerceAtMost(4L * 1024L * 1024L).toInt()
            val buffer = ByteArray(8192)
            val collected = java.io.ByteArrayOutputStream(minOf(4096, cap))
            var total = 0
            var truncated = false

            while (true) {
                val remaining = cap - total
                if (remaining <= 0) {
                    if (inputStream.read() != -1) {
                        truncated = true
                    }
                    break
                }
                val read = inputStream.read(buffer, 0, minOf(buffer.size, remaining))
                if (read < 0) break
                collected.write(buffer, 0, read)
                total += read
            }

            BoundedTextReadResult.Success(
                text = collected.toString(charset.name()),
                bytesRead = total.toLong(),
                truncated = truncated
            )
        } catch (_: OutOfMemoryError) {
            BoundedTextReadResult.TooLarge(limitBytes = maxBytes)
        } catch (error: Throwable) {
            BoundedTextReadResult.Error(error.message ?: error.javaClass.simpleName)
        }
    }

    /**
     * Reads at most the tail [maxLines] lines and at most [maxBytes] total characters from
     * a log stream (such as `logcat`) without ever letting a StringBuilder grow unbounded.
     */
    fun readTailLogLinesBounded(
        inputStream: InputStream,
        maxBytes: Int = MAX_LOGCAT_BYTES,
        maxLines: Int = MAX_LOGCAT_LINES,
        maxLineChars: Int = 512
    ): String {
        return try {
            val ring = ArrayDeque<String>(minOf(maxLines, 256))
            var currentChars = 0
            var wasTruncated = false

            BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 4096).use { reader ->
                while (true) {
                    val rawLine = reader.readLine() ?: break
                    val line = if (rawLine.length > maxLineChars) {
                        wasTruncated = true
                        rawLine.substring(0, maxLineChars) + "… [truncated]"
                    } else {
                        rawLine
                    }

                    if (ring.size >= maxLines) {
                        val dropped = ring.removeFirst()
                        currentChars = (currentChars - (dropped.length + 1)).coerceAtLeast(0)
                        wasTruncated = true
                    }

                    val lineCost = line.length + 1
                    while (ring.isNotEmpty() && currentChars + lineCost > maxBytes) {
                        val dropped = ring.removeFirst()
                        currentChars = (currentChars - (dropped.length + 1)).coerceAtLeast(0)
                        wasTruncated = true
                    }

                    if (lineCost <= maxBytes) {
                        ring.addLast(line)
                        currentChars += lineCost
                    }
                }
            }

            val estimated = (currentChars + if (wasTruncated) 48 else 0).coerceAtLeast(32)
            buildString(estimated) {
                if (wasTruncated) {
                    appendLine("[Older or oversized log lines trimmed for memory safety]")
                }
                for (i in 0 until ring.size) {
                    if (i > 0) append('\n')
                    append(ring[i])
                }
            }.trim()
        } catch (_: OutOfMemoryError) {
            "(Log output exceeded memory safety limit and was omitted)"
        } catch (error: Throwable) {
            "(Log read unavailable: ${error.message ?: "restricted"})"
        }
    }

    /**
     * Writes UTF-8 text directly to [outputStream] via a streaming BufferedWriter,
     * avoiding an intermediate `String.toByteArray()` full-size copy.
     */
    fun writeUtf8Streaming(outputStream: OutputStream, text: String) {
        BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8), 8192).use { writer ->
            writer.write(text)
            writer.flush()
        }
    }

    /**
     * Copies [input] to [output] in fixed 64 KB chunks without buffering the file in memory.
     */
    fun copyStreamBuffered(input: InputStream, output: OutputStream, bufferSize: Int = 64 * 1024): Long {
        val buf = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            total += n
        }
        output.flush()
        return total
    }

    /**
     * Queries display name and file size for a SAF content URI.
     * MUST be called from a background thread (Dispatchers.IO).
     */
    fun queryDocumentMeta(
        context: Context,
        uri: Uri,
        fallbackName: String = "Selected file"
    ): SafDocumentMeta {
        var displayName = fallbackName
        var sizeBytes: Long? = null
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        val candidate = cursor.getString(nameIdx)
                        if (!candidate.isNullOrBlank()) {
                            displayName = candidate
                        }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        val size = cursor.getLong(sizeIdx)
                        if (size >= 0L) {
                            sizeBytes = size
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            val seg = uri.lastPathSegment
            if (!seg.isNullOrBlank()) {
                displayName = seg
            }
        }
        return SafDocumentMeta(displayName = displayName, sizeBytes = sizeBytes)
    }

    /**
     * Pre-checks SAF document size BEFORE reading, then reads UTF-8 text bounded by [maxBytes].
     * MUST be called from a background thread (Dispatchers.IO).
     */
    fun readUtf8FromUriStrict(
        context: Context,
        uri: Uri,
        maxBytes: Long
    ): BoundedTextReadResult {
        val meta = queryDocumentMeta(context, uri)
        val reported = meta.sizeBytes
        if (reported != null && reported > maxBytes) {
            return BoundedTextReadResult.TooLarge(limitBytes = maxBytes, reportedSizeBytes = reported)
        }
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readUtf8Strict(stream, maxBytes)
            } ?: BoundedTextReadResult.Error("Could not open selected file")
        } catch (_: OutOfMemoryError) {
            BoundedTextReadResult.TooLarge(limitBytes = maxBytes, reportedSizeBytes = reported)
        } catch (error: Throwable) {
            BoundedTextReadResult.Error(error.message ?: "Could not read selected file")
        }
    }

    /**
     * Decodes a profile avatar URI with two-pass `inSampleSize` downsampling so a 12-50 MP
     * camera image never causes an OOM or main-thread stall.
     * MUST be called from a background thread (Dispatchers.IO).
     */
    fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        maxDimPx: Int = MAX_AVATAR_DIMENSION_PX
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            val sampleSize = computeInSampleSize(srcW, srcH, maxDimPx, maxDimPx)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Computes power-of-two BitmapFactory inSampleSize (pure JVM, unit-testable).
     */
    fun computeInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun formatByteLimit(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "${bytes / (1024L * 1024L)} MB"
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}
