package dev.premtechworks.noticue.core.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/**
 * Result of copying a one-time code to the device clipboard (SPEC.md F-27 AC-27.3).
 *
 * On Android 13+ (API 33+), the platform displays its own clipboard confirmation overlay,
 * so [shouldShowInAppConfirmation] is false to avoid showing a duplicate snackbar/toast.
 */
data class OtpCopyResult(
    val copied: Boolean,
    val shouldShowInAppConfirmation: Boolean,
)

/**
 * Abstraction over Android's ClipboardManager for background OTP auto-copy in CapturePipeline
 * so unit tests can verify opt-in behavior without Android framework dependencies (SPEC.md F-28, PR-12).
 */
fun interface OtpClipboardWriter {
    fun copyOtpDigits(digits: String): Boolean
}

/**
 * Single centralized clipboard call site for one-time codes (SPEC.md F-27, F-28, PR-11, PR-12).
 *
 * - Places ONLY digits on the clipboard (AC-27.2).
 * - Marks the clip as sensitive on API 24+/33+ so system clipboard previews mask the code.
 * - Never logs the code value (PR-11).
 */
object OtpClipboardHelper {

    private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"
    private const val CLIP_LABEL = "One-time code"

    /**
     * Extracts digits only from a candidate OTP string (AC-27.2, AC-27.5).
     * Returns null if no digits are present.
     */
    fun extractDigitsOnly(rawCode: String?): String? {
        if (rawCode.isNullOrBlank()) return null
        val digits = rawCode.filter { it.isDigit() }
        return digits.takeIf { it.isNotEmpty() }
    }

    /**
     * Android 13 (API 33) introduced a standard visual clipboard confirmation overlay.
     * In-app confirmation should only appear on API 32 and below (AC-27.3).
     */
    fun shouldShowInAppCopyConfirmation(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return sdkInt < Build.VERSION_CODES.TIRAMISU
    }

    /**
     * Pure gate deciding whether an arriving notification should auto-copy an OTP (SPEC.md F-28, D-18).
     */
    fun shouldAutoCopy(
        assistantEnabled: Boolean,
        autoCopyOtp: Boolean,
        rawOtpCode: String?,
    ): Boolean {
        if (!assistantEnabled || !autoCopyOtp) return false
        return extractDigitsOnly(rawOtpCode) != null
    }

    /**
     * Copies ONLY the digits of [rawCode] to the clipboard with sensitive metadata set.
     * Safe to invoke from the UI thread. Never logs [rawCode].
     */
    fun copyOtpCode(
        context: Context,
        rawCode: String?,
    ): OtpCopyResult {
        val digits = extractDigitsOnly(rawCode)
            ?: return OtpCopyResult(copied = false, shouldShowInAppConfirmation = false)

        val copied = writeSensitiveClip(context, digits)
        return OtpCopyResult(
            copied = copied,
            shouldShowInAppConfirmation = copied && shouldShowInAppCopyConfirmation(),
        )
    }

    /**
     * Creates an [OtpClipboardWriter] safe to call from background threads (e.g. CapturePipeline).
     * Dispatches to the main looper because some OEM ClipboardManager implementations require it.
     */
    fun createBackgroundWriter(context: Context): OtpClipboardWriter {
        val appContext = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())
        return OtpClipboardWriter { rawCode ->
            val digits = extractDigitsOnly(rawCode) ?: return@OtpClipboardWriter false
            if (Looper.myLooper() == Looper.getMainLooper()) {
                writeSensitiveClip(appContext, digits)
            } else {
                mainHandler.post {
                    writeSensitiveClip(appContext, digits)
                }
            }
        }
    }

    private fun writeSensitiveClip(context: Context, digits: String): Boolean {
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            val clip = ClipData.newPlainText(CLIP_LABEL, digits)
            val extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                } else {
                    putBoolean(EXTRA_IS_SENSITIVE_COMPAT, true)
                }
            }
            clip.description.extras = extras
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }
}
