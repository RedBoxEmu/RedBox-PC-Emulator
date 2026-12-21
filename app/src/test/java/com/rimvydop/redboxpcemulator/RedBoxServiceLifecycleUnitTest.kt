package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression checks verifying that RedBox 2.0 safely removed FOREGROUND_SERVICE_SPECIAL_USE
 * without introducing unrelated foreground service types or breaking VM service lifecycle,
 * status notifications, or screen-awake behavior.
 */
class RedBoxServiceLifecycleUnitTest {

    private fun locateAppFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val fromAppDir = File("app/$relativePath")
        if (fromAppDir.exists()) return fromAppDir
        val fromParent = File("../$relativePath")
        if (fromParent.exists()) return fromParent
        error("Could not locate $relativePath from working directory ${File(".").absolutePath}")
    }

    @Test
    fun appManifestHasNoSpecialUseOrUnrelatedForegroundServiceType() {
        val manifest = locateAppFile("src/main/AndroidManifest.xml").readText()

        assertFalse(
            "FOREGROUND_SERVICE_SPECIAL_USE permission must be removed",
            manifest.contains("FOREGROUND_SERVICE_SPECIAL_USE")
        )
        assertFalse(
            "App manifest should not request FOREGROUND_SERVICE directly",
            manifest.contains("android.permission.FOREGROUND_SERVICE")
        )
        assertFalse(
            "App manifest must not declare foregroundServiceType (neither specialUse nor unrelated types)",
            manifest.contains("android:foregroundServiceType")
        )
        assertFalse(
            "PROPERTY_SPECIAL_USE_FGS_SUBTYPE metadata must be removed",
            manifest.contains("PROPERTY_SPECIAL_USE_FGS_SUBTYPE")
        )

        // Existing RedBox VM service, notifications, and PiP capabilities must remain preserved.
        assertTrue(manifest.contains("android:name=\".QemuService\""))
        assertTrue(manifest.contains("android:process=\":qemu\""))
        assertTrue(manifest.contains("android:exported=\"false\""))
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(manifest.contains("android:supportsPictureInPicture=\"true\""))
    }

    @Test
    fun qemuServiceUsesBoundLifecycleAndBroadcastNotificationActionsWithoutStartForeground() {
        val source = locateAppFile("src/main/java/com/rimvydop/redboxpcemulator/QemuService.kt").readText()

        assertFalse(
            "QemuService must not call startForeground()",
            source.contains("startForeground(")
        )
        assertFalse(
            "QemuService must not call stopForeground()",
            source.contains("stopForeground(")
        )
        assertFalse(
            "QemuService must not reference FOREGROUND_SERVICE_TYPE_SPECIAL_USE",
            source.contains("FOREGROUND_SERVICE_TYPE_SPECIAL_USE")
        )
        assertFalse(
            "QemuService notification actions must not use PendingIntent.getService() without FGS",
            source.contains("PendingIntent.getService(")
        )

        // Preserve NotificationManager status notification + safe broadcast actions + cleanup.
        assertTrue(source.contains("PendingIntent.getBroadcast("))
        assertTrue(source.contains("Context.RECEIVER_NOT_EXPORTED"))
        assertTrue(source.contains("manager.notify(VM_NOTIFICATION_ID, notification)"))
        assertTrue(source.contains("manager?.cancel(VM_NOTIFICATION_ID)"))
        assertTrue(source.contains("override fun onTaskRemoved("))
        assertTrue(source.contains("unregisterNotificationActionReceiver()"))
    }

    @Test
    fun qemuServiceNotificationActionConstantsRemainValidAndDistinct() {
        assertTrue(QemuService.ACTION_NOTIF_PAUSE_RESUME.startsWith("com.rimvydop.redboxpcemulator."))
        assertTrue(QemuService.ACTION_NOTIF_STOP.startsWith("com.rimvydop.redboxpcemulator."))
        assertNotEquals(QemuService.ACTION_NOTIF_PAUSE_RESUME, QemuService.ACTION_NOTIF_STOP)
    }

    @Test
    fun vmScreenKeepsDisplayAwakeDuringActiveSessionAndCleansUp() {
        val vmScreen = locateAppFile("src/main/java/com/rimvydop/redboxpcemulator/VMScreen.kt").readText()

        assertTrue(vmScreen.contains("addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"))
        assertTrue(vmScreen.contains("clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"))
    }
}
