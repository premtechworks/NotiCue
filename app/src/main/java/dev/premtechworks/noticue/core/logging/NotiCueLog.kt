package dev.premtechworks.noticue.core.logging

import android.util.Log
import dev.premtechworks.noticue.BuildConfig

/**
 * Privacy-safe logging facade (SPEC.md C-4, PR-11, DESIGN.md §9).
 * Never log notification titles, bodies, OTP codes, or package inventories.
 * Release builds suppress all operational debug logs.
 */
object NotiCueLog {
    private const val TAG_PREFIX = "NotiCue/"

    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG_PREFIX + tag, message)
        }
    }

    fun w(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            Log.w(TAG_PREFIX + tag, message)
        }
    }
}
