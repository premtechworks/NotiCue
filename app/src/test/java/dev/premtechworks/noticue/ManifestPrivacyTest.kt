package dev.premtechworks.noticue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Privacy & security manifest audit test (SPEC.md F-41 AC-41.1..AC-41.4, PR-01, PR-04).
 * Parses the source AndroidManifest.xml (and merged debug manifest when present) with a real XML
 * DOM parser so XML comments cannot cause false positives or hide real <uses-permission> tags.
 */
class ManifestPrivacyTest {

    private fun resolveFile(relativeToApp: String): File? {
        return listOf(
            File(relativeToApp),
            File("app/$relativeToApp"),
        ).firstOrNull { it.exists() }
    }

    private fun parseManifest(file: File): ManifestInfo {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val permissions = mutableSetOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                val name = el.getAttributeNS(ANDROID_NS, "name").ifEmpty { el.getAttribute("android:name") }
                if (name.isNotEmpty()) permissions.add(name)
            }
        }

        val appEl = doc.getElementsByTagName("application").item(0) as? Element
        val allowBackup = appEl?.getAttributeNS(ANDROID_NS, "allowBackup")
            ?.ifEmpty { appEl.getAttribute("android:allowBackup") }

        val servicePermissions = mutableMapOf<String, String>()
        val services = doc.getElementsByTagName("service")
        for (i in 0 until services.length) {
            val el = services.item(i) as? Element ?: continue
            val name = el.getAttributeNS(ANDROID_NS, "name").ifEmpty { el.getAttribute("android:name") }
            val perm = el.getAttributeNS(ANDROID_NS, "permission").ifEmpty { el.getAttribute("android:permission") }
            if (name.isNotEmpty()) servicePermissions[name] = perm
        }

        return ManifestInfo(
            permissions = permissions,
            allowBackup = allowBackup,
            servicePermissions = servicePermissions,
        )
    }

    @Test
    fun F41_sourceManifest_forbidsInternetAndQueryAllPackagesAndDisablesBackup() {
        val manifestFile = resolveFile("src/main/AndroidManifest.xml")
            ?: error("Could not locate app/src/main/AndroidManifest.xml")
        val info = parseManifest(manifestFile)

        assertFalse(
            "SPEC.md PR-01 / F-41: INTERNET permission must NEVER be declared in AndroidManifest.xml",
            "android.permission.INTERNET" in info.permissions,
        )
        assertFalse(
            "SPEC.md F-41 / §5.2: QUERY_ALL_PACKAGES permission must NEVER be declared in AndroidManifest.xml",
            "android.permission.QUERY_ALL_PACKAGES" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2: REQUEST_IGNORE_BATTERY_OPTIMIZATIONS must NOT be declared",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2 / F-31: SCHEDULE_EXACT_ALARM must NOT be declared (inexact WorkManager reminders)",
            "android.permission.SCHEDULE_EXACT_ALARM" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2 / F-31: USE_EXACT_ALARM must NOT be declared (inexact WorkManager reminders)",
            "android.permission.USE_EXACT_ALARM" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2: RECEIVE_BOOT_COMPLETED must NOT be declared (WorkManager handles reboot persistence)",
            "android.permission.RECEIVE_BOOT_COMPLETED" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2: READ_EXTERNAL_STORAGE must NOT be declared (Scoped Storage SAF + MediaStore fallback)",
            "android.permission.READ_EXTERNAL_STORAGE" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2: WRITE_EXTERNAL_STORAGE must NOT be declared (Scoped Storage SAF + MediaStore fallback)",
            "android.permission.WRITE_EXTERNAL_STORAGE" in info.permissions,
        )
        assertFalse(
            "SPEC.md §5.2: MANAGE_EXTERNAL_STORAGE must NOT be declared",
            "android.permission.MANAGE_EXTERNAL_STORAGE" in info.permissions,
        )
        assertEquals(
            "SPEC.md PR-04: android:allowBackup must be false",
            "false",
            info.allowBackup,
        )

        val listenerPermission = info.servicePermissions.entries
            .firstOrNull { (name, _) -> name.endsWith("NotiCueListenerService") }
            ?.value
        assertNotNull("NotiCueListenerService must be declared in AndroidManifest.xml", listenerPermission)
        assertEquals(
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
            listenerPermission,
        )
    }

    @Test
    fun F41_mergedDebugManifest_whenBuilt_containsNoInternetOrQueryAllPackages() {
        val mergedManifest = resolveFile(
            "build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml",
        ) ?: return

        val info = parseManifest(mergedManifest)
        assertFalse(
            "Merged APK manifest must NEVER declare android.permission.INTERNET",
            "android.permission.INTERNET" in info.permissions,
        )
        assertFalse(
            "Merged APK manifest must NEVER declare android.permission.QUERY_ALL_PACKAGES",
            "android.permission.QUERY_ALL_PACKAGES" in info.permissions,
        )
        assertEquals(
            "Merged APK manifest must preserve android:allowBackup=\"false\"",
            "false",
            info.allowBackup,
        )
        assertTrue(
            "Merged APK manifest must include NotiCueListenerService with BIND_NOTIFICATION_LISTENER_SERVICE",
            info.servicePermissions.values.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"),
        )
    }

    private data class ManifestInfo(
        val permissions: Set<String>,
        val allowBackup: String?,
        val servicePermissions: Map<String, String>,
    )

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
