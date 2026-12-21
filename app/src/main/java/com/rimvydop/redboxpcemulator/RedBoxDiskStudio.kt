package com.rimvydop.redboxpcemulator

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

enum class RedBoxDiskFormat(
    val id: String,
    val label: String,
    val extension: String,
    val supportsSnapshots: Boolean
) {
    QCOW2("qcow2", "QCOW2 (Dynamic + Snapshots)", ".qcow2", true),
    RAW("raw", "Raw Disk (.img)", ".img", false),
    VHD("vpc", "Virtual Hard Disk (.vhd)", ".vhd", false),
    VDI("vdi", "VirtualBox Disk (.vdi)", ".vdi", false),
    ISO("iso", "Optical ISO Image (.iso)", ".iso", false),
    UNKNOWN("unknown", "Unknown Format", "", false)
}

data class RedBoxDiskInspection(
    val fileName: String,
    val format: RedBoxDiskFormat,
    val virtualSizeBytes: Long,
    val actualSizeBytes: Long,
    val qcow2Version: Int = 0,
    val clusterSizeBytes: Int = 0,
    val snapshotCount: Int = 0,
    val supportsSnapshots: Boolean = false
) {
    val virtualSizeLabel: String
        get() = formatDiskBytes(virtualSizeBytes)

    val actualSizeLabel: String
        get() = formatDiskBytes(actualSizeBytes)
}

fun formatDiskBytes(bytes: Long): String {
    if (bytes <= 0L) return "Unknown"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/**
 * RedBox v2.0.0 Native Disk Studio:
 * - Spec-compliant QCOW2 Version 3 sparse disk creator (starts at 256 KB on any filesystem,
 *   supports internal QEMU snapshots via savevm/loadvm/delvm and 8 MB L2 metadata cache).
 * - Multi-format disk header inspector (QCOW2, VDI, VHD, Raw, ISO).
 * - Safe virtual disk size calculation and filename normalization.
 */
object RedBoxDiskStudio {
    const val QCOW2_MAGIC: Int = 0x514649FB // "QFI\xfb"
    const val QCOW2_VERSION_3: Int = 3
    const val QCOW2_CLUSTER_BITS: Int = 16 // 64 KB clusters (QEMU default)
    const val QCOW2_CLUSTER_SIZE: Int = 1 shl QCOW2_CLUSTER_BITS // 65536
    const val QCOW2_REFCOUNT_ORDER: Int = 4 // 16-bit refcounts
    const val QCOW2_HEADER_LENGTH: Int = 104

    const val MIN_DISK_SIZE_GB: Int = 1
    const val MAX_DISK_SIZE_GB: Int = 2048

    private const val L2_ENTRIES_PER_CLUSTER: Long = (QCOW2_CLUSTER_SIZE / 8).toLong() // 8192
    private const val L2_COVERAGE_BYTES: Long = L2_ENTRIES_PER_CLUSTER * QCOW2_CLUSTER_SIZE.toLong() // 512 MB

    fun normalizeDiskFileName(rawName: String, format: RedBoxDiskFormat): String {
        val ext = if (format == RedBoxDiskFormat.QCOW2) ".qcow2" else ".img"
        val base = rawName.trim()
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .ifBlank { if (format == RedBoxDiskFormat.QCOW2) "RedBoxDisk.qcow2" else "RedBoxDisk.img" }
        val stripped = base
            .removeSuffix(".qcow2").removeSuffix(".QCOW2")
            .removeSuffix(".img").removeSuffix(".IMG")
            .removeSuffix(".raw").removeSuffix(".RAW")
            .ifBlank { "RedBoxDisk" }
        return "$stripped$ext"
    }

    /**
     * Generates a valid, zero-corruption QCOW2 Version 3 image skeleton in memory (256 KB
     * for all disks <= 4 TB), ready to write directly to an Android SAF OutputStream or File.
     *
     * Cluster map:
     *   Cluster 0 (0x00000): 104-byte QCOW2 v3 header
     *   Cluster 1 (0x10000): Refcount table (entry 0 -> 0x20000)
     *   Cluster 2 (0x20000): Refcount block 0 (16-bit refcounts = 1 for clusters 0..3)
     *   Cluster 3 (0x30000): L1 table (zeroed)
     */
    fun buildEmptyQcow2V3Bytes(sizeGb: Int): ByteArray {
        val clampedGb = sizeGb.coerceIn(MIN_DISK_SIZE_GB, MAX_DISK_SIZE_GB)
        val virtualSizeBytes = clampedGb.toLong() * 1024L * 1024L * 1024L
        return buildEmptyQcow2V3BytesExact(virtualSizeBytes)
    }

    fun buildEmptyQcow2V3BytesExact(virtualSizeBytes: Long): ByteArray {
        require(virtualSizeBytes >= 512L && virtualSizeBytes % 512L == 0L) {
            "QCOW2 virtual size must be >= 512 bytes and a multiple of 512"
        }

        val l1SizeLong = (virtualSizeBytes + L2_COVERAGE_BYTES - 1L) / L2_COVERAGE_BYTES
        val l1Size = l1SizeLong.coerceAtLeast(1L).toInt()
        val l1Bytes = l1Size.toLong() * 8L
        val l1Clusters = ((l1Bytes + QCOW2_CLUSTER_SIZE - 1L) / QCOW2_CLUSTER_SIZE).toInt().coerceAtLeast(1)

        val totalMetaClusters = 3 + l1Clusters // 4 clusters = 256 KB for any disk <= 4 TB
        require(totalMetaClusters <= 32) { "Unsupported L1 table size for single-refblock skeleton" }

        val refcountTableOffset = 1L * QCOW2_CLUSTER_SIZE
        val refcountBlockOffset = 2L * QCOW2_CLUSTER_SIZE
        val l1TableOffset = 3L * QCOW2_CLUSTER_SIZE

        val image = ByteArray(totalMetaClusters * QCOW2_CLUSTER_SIZE)
        val buf = ByteBuffer.wrap(image).order(ByteOrder.BIG_ENDIAN)

        // Cluster 0: QCOW2 v3 Header (104 bytes)
        buf.position(0)
        buf.putInt(QCOW2_MAGIC)                     // 0..3   magic
        buf.putInt(QCOW2_VERSION_3)                 // 4..7   version
        buf.putLong(0L)                             // 8..15  backing_file_offset
        buf.putInt(0)                               // 16..19 backing_file_size
        buf.putInt(QCOW2_CLUSTER_BITS)              // 20..23 cluster_bits
        buf.putLong(virtualSizeBytes)               // 24..31 size
        buf.putInt(0)                               // 32..35 crypt_method
        buf.putInt(l1Size)                          // 36..39 l1_size
        buf.putLong(l1TableOffset)                  // 40..47 l1_table_offset
        buf.putLong(refcountTableOffset)            // 48..55 refcount_table_offset
        buf.putInt(1)                               // 56..59 refcount_table_clusters
        buf.putInt(0)                               // 60..63 nb_snapshots
        buf.putLong(0L)                             // 64..71 snapshots_offset
        buf.putLong(0L)                             // 72..79 incompatible_features
        buf.putLong(0L)                             // 80..87 compatible_features
        buf.putLong(0L)                             // 88..95 autoclear_features
        buf.putInt(QCOW2_REFCOUNT_ORDER)            // 96..99 refcount_order (16-bit)
        buf.putInt(QCOW2_HEADER_LENGTH)             // 100..103 header_length

        // Cluster 1: Refcount Table -> entry[0] points to Refcount Block 0 at Cluster 2
        buf.position(refcountTableOffset.toInt())
        buf.putLong(refcountBlockOffset)

        // Cluster 2: Refcount Block 0 -> mark clusters 0..(totalMetaClusters-1) as refcount=1
        buf.position(refcountBlockOffset.toInt())
        for (clusterIdx in 0 until totalMetaClusters) {
            buf.putShort(1)
        }

        // Cluster 3..: L1 Table already zero-initialized
        return image
    }

    /**
     * Writes an empty QCOW2 v3 image to [outputStream].
     * MUST be called from a background thread (Dispatchers.IO).
     */
    fun writeEmptyQcow2V3(outputStream: OutputStream, sizeGb: Int): Long {
        val bytes = buildEmptyQcow2V3Bytes(sizeGb)
        outputStream.write(bytes)
        outputStream.flush()
        return bytes.size.toLong()
    }

    /**
     * Creates either a dynamic QCOW2 v3 disk (~256 KB) or a sparse Raw .img disk via SAF URI.
     * MUST be called from Dispatchers.IO.
     */
    fun createBlankDiskAtUri(
        context: Context,
        uri: Uri,
        sizeGb: Int,
        format: RedBoxDiskFormat
    ) {
        if (format == RedBoxDiskFormat.QCOW2) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                writeEmptyQcow2V3(out, sizeGb)
            } ?: context.contentResolver.openOutputStream(uri)?.use { out ->
                writeEmptyQcow2V3(out, sizeGb)
            } ?: throw IllegalStateException("Could not open new QCOW2 disk file")
        } else {
            val sizeBytes = sizeGb.coerceIn(MIN_DISK_SIZE_GB, MAX_DISK_SIZE_GB).toLong() *
                1024L * 1024L * 1024L
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                Os.ftruncate(pfd.fileDescriptor, sizeBytes)
            } ?: throw IllegalStateException("Could not open new Raw disk file")
        }
    }

    /**
     * Pure JVM header inspector (reads first 512 bytes) for QCOW2, VDI, VHD, ISO, and Raw disks.
     */
    fun inspectDiskHeader(
        headerBytes: ByteArray,
        actualSizeBytes: Long,
        fileName: String
    ): RedBoxDiskInspection {
        val lower = fileName.lowercase(Locale.US)

        // 1. QCOW2 ("QFI\xfb")
        if (headerBytes.size >= 72) {
            val be = ByteBuffer.wrap(headerBytes).order(ByteOrder.BIG_ENDIAN)
            val magic = be.getInt(0)
            if (magic == QCOW2_MAGIC) {
                val version = be.getInt(4)
                val clusterBits = be.getInt(20).coerceIn(9, 21)
                val virtualSize = be.getLong(24).coerceAtLeast(0L)
                val nbSnapshots = be.getInt(60).coerceAtLeast(0)
                return RedBoxDiskInspection(
                    fileName = fileName,
                    format = RedBoxDiskFormat.QCOW2,
                    virtualSizeBytes = virtualSize,
                    actualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
                    qcow2Version = version,
                    clusterSizeBytes = 1 shl clusterBits,
                    snapshotCount = nbSnapshots,
                    supportsSnapshots = version >= 2
                )
            }
        }

        // 2. VirtualBox VDI (magic 0xBEDA107F at offset 64, LE virtual size at offset 368 / 0x170)
        if (headerBytes.size >= 384) {
            val le = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            if (le.getInt(64) == 0xBEDA107F.toInt()) {
                val virtualSize = le.getLong(0x170).coerceAtLeast(0L)
                return RedBoxDiskInspection(
                    fileName = fileName,
                    format = RedBoxDiskFormat.VDI,
                    virtualSizeBytes = virtualSize,
                    actualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
                    supportsSnapshots = false
                )
            }
        }

        // 3. VHD / VPC ("conectix" at offset 0 for dynamic VHD header copy)
        if (headerBytes.size >= 64) {
            val ascii8 = String(headerBytes, 0, 8, Charsets.US_ASCII)
            if (ascii8 == "conectix" || lower.endsWith(".vhd") || lower.endsWith(".vpc")) {
                val be = ByteBuffer.wrap(headerBytes).order(ByteOrder.BIG_ENDIAN)
                val virtualSize = if (ascii8 == "conectix") be.getLong(48).coerceAtLeast(0L) else actualSizeBytes
                return RedBoxDiskInspection(
                    fileName = fileName,
                    format = RedBoxDiskFormat.VHD,
                    virtualSizeBytes = virtualSize.coerceAtLeast(0L),
                    actualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
                    supportsSnapshots = false
                )
            }
        }

        // 4. ISO
        if (lower.endsWith(".iso")) {
            return RedBoxDiskInspection(
                fileName = fileName,
                format = RedBoxDiskFormat.ISO,
                virtualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
                actualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
                supportsSnapshots = false
            )
        }

        // 5. Fallback Raw (.img/.raw)
        return RedBoxDiskInspection(
            fileName = fileName,
            format = if (lower.endsWith(".qcow2")) RedBoxDiskFormat.QCOW2 else RedBoxDiskFormat.RAW,
            virtualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
            actualSizeBytes = actualSizeBytes.coerceAtLeast(0L),
            supportsSnapshots = false
        )
    }

    /**
     * Inspects a VM disk image URI safely on Dispatchers.IO (reads at most 512 bytes!).
     */
    fun inspectDiskUri(context: Context, uriString: String, fallbackName: String): RedBoxDiskInspection? {
        if (uriString.isBlank()) return null
        return try {
            val uri = Uri.parse(uriString)
            val meta = if (uriString.startsWith("content://")) {
                RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = fallbackName.ifBlank { "Disk Image" })
            } else {
                val f = java.io.File(uriString)
                SafDocumentMeta(f.name.ifBlank { fallbackName }, if (f.exists()) f.length() else null)
            }

            val header = ByteArray(512)
            var bytesRead = 0
            val stream = if (uriString.startsWith("content://")) {
                context.contentResolver.openInputStream(uri)
            } else {
                val f = java.io.File(uriString)
                if (f.exists() && f.isFile) f.inputStream() else null
            }
            stream?.use { inp ->
                while (bytesRead < header.size) {
                    val n = inp.read(header, bytesRead, header.size - bytesRead)
                    if (n < 0) break
                    bytesRead += n
                }
            }
            val slice = if (bytesRead == header.size) header else header.copyOf(bytesRead)
            inspectDiskHeader(
                headerBytes = slice,
                actualSizeBytes = meta.sizeBytes ?: 0L,
                fileName = meta.displayName.ifBlank { fallbackName }
            )
        } catch (_: Throwable) {
            null
        }
    }
}
