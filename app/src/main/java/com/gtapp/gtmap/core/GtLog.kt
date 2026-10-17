/**
 * 统一日志封装，屏蔽直接 Log 调用。
 *
 * 边界：通用基础设施；不含业务。
 */
package com.gtapp.gtmap.core

import android.util.Log
import com.gtapp.gtmap.BuildConfig

/**
 * Central logging facade.
 *
 * - d/i are debug-only and become no-ops in release builds.
 * - w/e always go to logcat, but callers must not pass tokens, phone numbers,
 *   passwords or full MAC addresses.
 */
object GtLog {
    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) Log.d(tag, message)
    }

    fun d(tag: String, message: String, throwable: Throwable?) {
        if (BuildConfig.DEBUG) Log.d(tag, message, throwable)
    }

    fun i(tag: String, message: String) {
        if (BuildConfig.DEBUG) Log.i(tag, message)
    }

    fun i(tag: String, message: String, throwable: Throwable?) {
        if (BuildConfig.DEBUG) Log.i(tag, message, throwable)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
    }

    fun w(tag: String, message: String, throwable: Throwable?) {
        Log.w(tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        Log.e(tag, message, throwable)
    }
}
