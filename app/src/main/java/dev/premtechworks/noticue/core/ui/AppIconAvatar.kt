package dev.premtechworks.noticue.core.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * In-memory bounded cache of lazily resolved app icons (SPEC.md F-11 AC-11.3, PR-09, PR-13).
 * Never stores icons to disk. Uses a short miss TTL so newly installed or visible apps recover cleanly.
 */
object AppIconCache {
    private const val MISS_TTL_MS = 30_000L
    private val bitmapCache = LruCache<String, ImageBitmap>(120)
    private val missingTimestamps = mutableMapOf<String, Long>()

    fun getCached(packageName: String): ImageBitmap? = synchronized(this) {
        bitmapCache.get(packageName)
    }

    fun isKnownMissing(packageName: String): Boolean = synchronized(this) {
        val ts = missingTimestamps[packageName] ?: return@synchronized false
        if (System.currentTimeMillis() - ts > MISS_TTL_MS) {
            missingTimestamps.remove(packageName)
            false
        } else {
            true
        }
    }

    suspend fun loadIcon(context: Context, packageName: String, sizePx: Int = 120): ImageBitmap? {
        getCached(packageName)?.let { return it }
        if (isKnownMissing(packageName)) return null

        return withContext(Dispatchers.IO) {
            try {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val bitmap = drawable.toBitmap(width = sizePx, height = sizePx).asImageBitmap()
                synchronized(this@AppIconCache) {
                    missingTimestamps.remove(packageName)
                    bitmapCache.put(packageName, bitmap)
                }
                bitmap
            } catch (_: PackageManager.NameNotFoundException) {
                synchronized(this@AppIconCache) {
                    missingTimestamps[packageName] = System.currentTimeMillis()
                }
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            synchronized(this) {
                missingTimestamps.remove(packageName)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * 40 dp rounded (12 dp) app icon with a calm monogram fallback when the source app is uninstalled
 * or its icon cannot be resolved (SPEC.md F-11 AC-11.3, DESIGN.md D-02, D-05).
 */
@Composable
fun AppIconAvatar(
    packageName: String,
    appLabel: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(AppIconCache.getCached(packageName)) }

    LaunchedEffect(packageName) {
        if (iconBitmap == null && !AppIconCache.isKnownMissing(packageName)) {
            iconBitmap = AppIconCache.loadIcon(context, packageName)
        }
    }

    val shape = RoundedCornerShape(12.dp)
    val loaded = iconBitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = modifier
                .size(size)
                .clip(shape),
        )
    } else {
        val initial = appLabel.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        Surface(
            modifier = modifier.size(size),
            shape = shape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}
