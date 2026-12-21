package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RedBoxV200Milestone1UnitTest {

    // =========================================================================
    // 1. NATIVE QCOW2 v3 SPARSE DISK STUDIO TESTS
    // =========================================================================

    @Test
    fun qcow2V3Builder_producesSpecCompliant256KbHeaderAndMetadataFor32Gb() {
        val image = RedBoxDiskStudio.buildEmptyQcow2V3Bytes(32)
        val expectedVirtualSize = 32L * 1024L * 1024L * 1024L

        // 4 clusters x 64 KB = 256 KB
        assertEquals(4 * 65536, image.size)

        val be = ByteBuffer.wrap(image).order(ByteOrder.BIG_ENDIAN)
        assertEquals(RedBoxDiskStudio.QCOW2_MAGIC, be.getInt(0))
        assertEquals(3, be.getInt(4)) // version 3
        assertEquals(0L, be.getLong(8)) // backing_file_offset
        assertEquals(0, be.getInt(16)) // backing_file_size
        assertEquals(16, be.getInt(20)) // cluster_bits = 16 -> 64 KB
        assertEquals(expectedVirtualSize, be.getLong(24)) // virtual size
        assertEquals(0, be.getInt(32)) // crypt_method
        assertEquals(64, be.getInt(36)) // l1_size = 32 GiB / 512 MiB = 64
        assertEquals(0x30000L, be.getLong(40)) // l1_table_offset = cluster 3
        assertEquals(0x10000L, be.getLong(48)) // refcount_table_offset = cluster 1
        assertEquals(1, be.getInt(56)) // refcount_table_clusters
        assertEquals(0, be.getInt(60)) // nb_snapshots
        assertEquals(0L, be.getLong(64)) // snapshots_offset
        assertEquals(4, be.getInt(96)) // refcount_order = 4 (16-bit)
        assertEquals(104, be.getInt(100)) // header_length = 104

        // Cluster 1: Refcount Table entry 0 -> Cluster 2 (0x20000)
        assertEquals(0x20000L, be.getLong(0x10000))

        // Cluster 2: Refcount Block -> clusters 0..3 marked with refcount 1, cluster 4 is 0
        assertEquals(1.toShort(), be.getShort(0x20000))
        assertEquals(1.toShort(), be.getShort(0x20002))
        assertEquals(1.toShort(), be.getShort(0x20004))
        assertEquals(1.toShort(), be.getShort(0x20006))
        assertEquals(0.toShort(), be.getShort(0x20008))
    }

    @Test
    fun qcow2V3Builder_scalesL1SizeCorrectlyFor128GbAndStreamsCleanly() {
        val out = ByteArrayOutputStream()
        val written = RedBoxDiskStudio.writeEmptyQcow2V3(out, 128)
        val bytes = out.toByteArray()

        assertEquals(262144L, written)
        assertEquals(262144, bytes.size)

        val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        assertEquals(128L * 1024L * 1024L * 1024L, be.getLong(24))
        assertEquals(256, be.getInt(36)) // 128 GiB / 512 MiB = 256 L1 entries
    }

    @Test
    fun diskStudio_normalizesDiskFileNamesAcrossFormats() {
        assertEquals(
            "Windows11.qcow2",
            RedBoxDiskStudio.normalizeDiskFileName("Windows11.img", RedBoxDiskFormat.QCOW2)
        )
        assertEquals(
            "Windows11.img",
            RedBoxDiskStudio.normalizeDiskFileName("Windows11.qcow2", RedBoxDiskFormat.RAW)
        )
        assertEquals(
            "RedBoxDisk.qcow2",
            RedBoxDiskStudio.normalizeDiskFileName("   ", RedBoxDiskFormat.QCOW2)
        )
        assertEquals(
            "My_Disk_01.qcow2",
            RedBoxDiskStudio.normalizeDiskFileName("My/Disk:01", RedBoxDiskFormat.QCOW2)
        )
    }

    // =========================================================================
    // 2. MULTI-FORMAT DISK HEADER INSPECTOR TESTS
    // =========================================================================

    @Test
    fun diskInspector_detectsQcow2V3HeaderAndSnapshotCapability() {
        val qcow2 = RedBoxDiskStudio.buildEmptyQcow2V3Bytes(64)
        // Simulate 2 internal snapshots recorded in header offset 60
        ByteBuffer.wrap(qcow2).order(ByteOrder.BIG_ENDIAN).putInt(60, 2)

        val inspection = RedBoxDiskStudio.inspectDiskHeader(
            headerBytes = qcow2.copyOf(512),
            actualSizeBytes = 262144L,
            fileName = "Win10.qcow2"
        )

        assertEquals(RedBoxDiskFormat.QCOW2, inspection.format)
        assertEquals(3, inspection.qcow2Version)
        assertEquals(65536, inspection.clusterSizeBytes)
        assertEquals(64L * 1024L * 1024L * 1024L, inspection.virtualSizeBytes)
        assertEquals(262144L, inspection.actualSizeBytes)
        assertEquals(2, inspection.snapshotCount)
        assertTrue(inspection.supportsSnapshots)
    }

    @Test
    fun diskInspector_detectsVdiVhdIsoAndRawDisks() {
        // VDI header
        val vdiHeader = ByteArray(512)
        val le = ByteBuffer.wrap(vdiHeader).order(ByteOrder.LITTLE_ENDIAN)
        le.putInt(64, 0xBEDA107F.toInt())
        le.putLong(0x170, 20L * 1024L * 1024L * 1024L)
        val vdiInfo = RedBoxDiskStudio.inspectDiskHeader(vdiHeader, 1024L * 1024L, "Ubuntu.vdi")
        assertEquals(RedBoxDiskFormat.VDI, vdiInfo.format)
        assertEquals(20L * 1024L * 1024L * 1024L, vdiInfo.virtualSizeBytes)
        assertFalse(vdiInfo.supportsSnapshots)

        // VHD header ("conectix" + virtual size BE at offset 48)
        val vhdHeader = ByteArray(512)
        "conectix".toByteArray(Charsets.US_ASCII).copyInto(vhdHeader, 0)
        ByteBuffer.wrap(vhdHeader).order(ByteOrder.BIG_ENDIAN)
            .putLong(48, 16L * 1024L * 1024L * 1024L)
        val vhdInfo = RedBoxDiskStudio.inspectDiskHeader(vhdHeader, 512L * 1024L, "WinXP.vhd")
        assertEquals(RedBoxDiskFormat.VHD, vhdInfo.format)
        assertEquals(16L * 1024L * 1024L * 1024L, vhdInfo.virtualSizeBytes)

        // ISO
        val isoInfo = RedBoxDiskStudio.inspectDiskHeader(ByteArray(512), 4_700_000_000L, "win10.iso")
        assertEquals(RedBoxDiskFormat.ISO, isoInfo.format)

        // Raw .img
        val rawInfo = RedBoxDiskStudio.inspectDiskHeader(ByteArray(512), 32L * 1024L * 1024L * 1024L, "disk.img")
        assertEquals(RedBoxDiskFormat.RAW, rawInfo.format)
        assertFalse(rawInfo.supportsSnapshots)
    }

    // =========================================================================
    // 3. QMP PROTOCOL & SNAPSHOT TABLE PARSER TESTS
    // =========================================================================

    @Test
    fun qmpProtocol_sanitizesSnapshotTagsAndBuildsSafeJsonCommands() {
        assertEquals("clean_win10_boot", RedBoxQmpProtocol.sanitizeSnapshotTag("  clean win10; boot\"\n "))
        assertTrue(RedBoxQmpProtocol.sanitizeSnapshotTag("   ").startsWith("snap_"))
        assertEquals(32, RedBoxQmpProtocol.sanitizeSnapshotTag("a".repeat(80)).length)

        assertEquals("""{"execute":"qmp_capabilities"}""", RedBoxQmpProtocol.buildCapabilitiesJson())
        assertEquals(
            """{"execute":"human-monitor-command","arguments":{"command-line":"savevm fresh_install"}}""",
            RedBoxQmpProtocol.buildSaveSnapshotJson("fresh install")
        )
        assertEquals(
            """{"execute":"human-monitor-command","arguments":{"command-line":"loadvm fresh_install"}}""",
            RedBoxQmpProtocol.buildLoadSnapshotJson("fresh_install")
        )
        assertEquals(
            """{"execute":"human-monitor-command","arguments":{"command-line":"delvm old_snap"}}""",
            RedBoxQmpProtocol.buildDeleteSnapshotJson("old_snap")
        )
        assertEquals(
            """{"execute":"add-fd","arguments":{"fdset-id":25}}""",
            RedBoxQmpProtocol.buildAddFdJson(25)
        )
        assertEquals(
            """{"execute":"blockdev-change-medium","arguments":{"id":"redbox_cd0","filename":"/dev/fdset/25","format":"raw","read-only-mode":"retain"}}""",
            RedBoxQmpProtocol.buildChangeMediumJson("redbox_cd0", 25, "raw")
        )
    }

    @Test
    fun qmpProtocol_parsesQemu11SnapshotsTableAndRoundTripsIpc() {
        val sampleHmp = """
            List of snapshots present on all disks:
            ID        TAG               VM SIZE                DATE     VM CLOCK     ICOUNT
            --        clean_win10       412 MiB 2026-12-15 13:10:02 00:02:14.512
            1         after_drivers     1.2 GiB 2026-12-15 13:25:44 00:18:05.004
        """.trimIndent()

        val parsed = RedBoxQmpProtocol.parseSnapshotsTable(sampleHmp)
        assertEquals(2, parsed.size)
        assertEquals("clean_win10", parsed[0].tag)
        assertEquals("412 MiB", parsed[0].vmSize)
        assertEquals("2026-12-15 13:10:02", parsed[0].date)
        assertEquals("00:02:14.512", parsed[0].vmClock)
        assertEquals("after_drivers", parsed[1].tag)
        assertEquals("1.2 GiB", parsed[1].vmSize)

        val encoded = RedBoxQmpProtocol.encodeSnapshotsForIpc(parsed)
        val decoded = RedBoxQmpProtocol.decodeSnapshotsFromIpc(encoded)
        assertEquals(parsed, decoded)

        assertTrue(RedBoxQmpProtocol.parseSnapshotsTable("There is no snapshot available.").isEmpty())
        assertTrue(RedBoxQmpProtocol.decodeSnapshotsFromIpc(null).isEmpty())
    }

    // =========================================================================
    // 4. V2.0.0 MODEL BACKWARD COMPATIBILITY, BACKUP & TOOLBAR TESTS
    // =========================================================================

    @Test
    fun vmModelAndBackup_preserveV200FieldsAndStripContentUris() {
        val defaultVm = VMModel(
            name = "Legacy VM",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = ""
        )
        assertEquals("", defaultVm.floppyImage)
        assertEquals("", defaultVm.floppyImageName)
        assertFalse(defaultVm.sandboxMode)
        assertEquals("VVFAT", defaultVm.sharedFolderMode)

        val v20Vm = VMModel(
            name = "Modern Studio VM",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "content://com.android.externalstorage/document/primary%3Adisk.qcow2",
            diskImageName = "disk.qcow2",
            isoImage = "",
            isoImageName = "",
            diskInterface = "NVMe",
            soundCard = "Ensoniq ES1370",
            floppyImage = "content://com.android.externalstorage/document/primary%3Aboot.img",
            floppyImageName = "boot.img",
            sandboxMode = true,
            sharedFolderMode = "VirtIO-9P"
        )
        val sanitized = RedBoxFullBackupCodec.sanitizeVmForBackup(v20Vm)
        assertEquals("", sanitized.diskImage)
        assertEquals("", sanitized.floppyImage)
        assertEquals("boot.img", sanitized.floppyImageName)
        assertTrue(sanitized.sandboxMode)
        assertEquals("VirtIO-9P", sanitized.sharedFolderMode)
        assertEquals("NVMe", sanitized.diskInterface)
    }

    @Test
    fun toolbarUpgrade_appendsV200ActionsWithoutLosingUserOrder() {
        // Legacy v1.5.1 saved toolbar string (missing pause, snapshots, monitor)
        val legacySaved = "keys:1,mouse:1,cdrom:1,stop:1"
        val upgraded = VmToolbarConfigStore.deserialize(legacySaved)
        val ids = upgraded.map { it.action }

        assertEquals(VmToolbarAction.KEYS, ids[0])
        assertEquals(VmToolbarAction.MOUSE, ids[1])
        assertTrue(VmToolbarAction.PAUSE in ids)
        assertTrue(VmToolbarAction.SNAPSHOTS in ids)
        assertTrue(VmToolbarAction.MONITOR in ids)
        // v2.0.0 streamlined default bar enables ONLY Keys, HUD, Settings, Logs, Rec, Stop, Hide
        assertTrue(upgraded.first { it.action == VmToolbarAction.HUD }.enabled)
        assertTrue(upgraded.first { it.action == VmToolbarAction.RECORD }.enabled)
        assertFalse(upgraded.first { it.action == VmToolbarAction.MONITOR }.enabled)
    }
}
