/**
 * Application 入口，初始化日志与 AppContainer。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.app.Application
import android.util.Log
import com.amap.api.location.AMapLocationClient
import com.amap.api.maps.MapsInitializer
import com.amap.api.navi.NaviSetting
import com.gtapp.gtmap.core.GtLog
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class GtMapApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        container = AppContainer(this)
        MapsInitializer.updatePrivacyShow(this, true, true)
        MapsInitializer.updatePrivacyAgree(this, true)
        NaviSetting.updatePrivacyShow(this, true, true)
        NaviSetting.updatePrivacyAgree(this, true)
        AMapLocationClient.updatePrivacyShow(this, true, true)
        AMapLocationClient.updatePrivacyAgree(this, true)
    }

    /**
     * 概率闪退现场记录器：把未捕获异常的堆栈写到应用私有目录
     * `files/last_crash.txt`，随后仍交给系统默认处理（进程照常退出）。
     * 不改变崩溃行为，只为定位问题留下证据。
     */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val stack = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString()
                val record = buildString {
                    appendLine("time=${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                    appendLine("thread=${thread.name}")
                    appendLine(stack)
                }
                Log.e("GtCrash", record)
                File(filesDir, "last_crash.txt").writeText(record)
            }
            previous?.uncaughtException(thread, throwable) ?: GtLog.w("GtCrash", "uncaught: ${throwable.message}")
        }
    }
}
