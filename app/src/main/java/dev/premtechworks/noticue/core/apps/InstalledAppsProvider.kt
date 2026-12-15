package dev.premtechworks.noticue.core.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.service.NotificationExtractor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Discovers user-launchable installed apps using the narrow ACTION_MAIN / CATEGORY_LAUNCHER
 * <queries> declaration in AndroidManifest.xml (SPEC.md §5.2, F-21, PR-13).
 *
 * Uses a short-lived in-memory TTL cache so opening App Rules or Groups does not repeat expensive
 * PackageManager Binder queries on every visit. Never requires QUERY_ALL_PACKAGES and excludes NotiCue itself.
 */
class InstalledAppsProvider(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var cachedApps: List<AppProfileItem>? = null

    @Volatile
    private var cachedAtMillis: Long = 0L

    private val packageInstalledCache = ConcurrentHashMap<String, Boolean>()

    /**
     * Returns the most recently cached launchable apps synchronously, or null if not yet loaded.
     */
    fun getCachedLaunchableApps(): List<AppProfileItem>? = cachedApps

    /**
     * Returns the cached installation check result for [packageName], or null if not yet checked.
     * Safe to call on the main thread without Binder I/O.
     */
    fun getCachedPackageInstalled(packageName: String): Boolean? = packageInstalledCache[packageName]

    fun clearCache() {
        cachedApps = null
        cachedAtMillis = 0L
        packageInstalledCache.clear()
    }

    /**
     * Checks whether [packageName] is currently installed for the active user via
     * [PackageManager.getApplicationInfo] with flags = 0 (excluding uninstalled packages).
     * Catches [PackageManager.NameNotFoundException] so uninstalled packages return false.
     */
    fun isPackageInstalled(packageName: String): Boolean {
        val now = clock()
        if (cachedApps != null && now - cachedAtMillis >= CACHE_TTL_MS) {
            packageInstalledCache.clear()
        }
        packageInstalledCache[packageName]?.let { return it }

        val installed = try {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            (appInfo.flags and ApplicationInfo.FLAG_INSTALLED) != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
        packageInstalledCache[packageName] = installed
        return installed
    }

    suspend fun loadLaunchableApps(forceRefresh: Boolean = false): List<AppProfileItem> {
        if (!forceRefresh) {
            val snapshot = cachedApps
            if (snapshot != null && clock() - cachedAtMillis < CACHE_TTL_MS) {
                return snapshot
            }
        }

        val fresh = withContext(ioDispatcher) {
            val pm = context.packageManager
            val selfPackage = context.packageName
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

            val resolveInfos = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        launcherIntent,
                        PackageManager.ResolveInfoFlags.of(0L),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(launcherIntent, 0)
                }
            } catch (_: Exception) {
                emptyList()
            }

            val byPackage = LinkedHashMap<String, AppProfileItem>()
            for (resolveInfo in resolveInfos) {
                val activityInfo = resolveInfo.activityInfo ?: continue
                val pkg = activityInfo.packageName ?: continue
                if (pkg == selfPackage || byPackage.containsKey(pkg)) continue

                val appInfo = activityInfo.applicationInfo
                val label = runCatching {
                    appInfo?.let { pm.getApplicationLabel(it)?.toString()?.trim() }
                        ?.takeIf { it.isNotEmpty() }
                        ?: resolveInfo.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                }.getOrNull() ?: pkg

                val (derivedCategory, isContent) = if (appInfo != null) {
                    NotificationExtractor.mapPlatformCategory(appInfo.category)
                } else {
                    "Other" to false
                }

                byPackage[pkg] = AppProfileItem(
                    packageName = pkg,
                    label = label,
                    derivedCategory = derivedCategory,
                    isSuppressed = false,
                    isContent = isContent,
                    firstSeenAt = 0L,
                    lastSeenAt = 0L,
                )
            }

            byPackage.values.sortedBy { it.label.lowercase() }
        }

        packageInstalledCache.clear()
        for (app in fresh) {
            packageInstalledCache[app.packageName] = true
        }
        cachedApps = fresh
        cachedAtMillis = clock()
        return fresh
    }

    companion object {
        private const val CACHE_TTL_MS = 60_000L
    }
}
