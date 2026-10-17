/**
 * 高德地图品牌元素/水印控制。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import com.gtapp.gtmap.core.GtLog
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.amap.api.maps.UiSettings
import java.util.Locale
import java.util.WeakHashMap

internal object AmapBrandingController {
    private const val TAG = "AmapBranding"
    private val reportedRoots = WeakHashMap<View, Boolean>()
    private val setLogoEnableMethod = runCatching {
        UiSettings::class.java.getDeclaredMethod("setLogoEnable", java.lang.Boolean.TYPE).apply {
            isAccessible = true
        }
    }.getOrNull()

    fun hideAuthorizedLogo(uiSettings: UiSettings, root: View, owner: String) {
        val sdkHidden = hideViaSdk(uiSettings)
        val viewHidden = hideMatchingLogoViews(root)
        if ((sdkHidden || viewHidden > 0) && reportedRoots[root] != true) {
            reportedRoots[root] = true
            GtLog.i(TAG, "authorized AMap logo hidden owner=$owner sdk=$sdkHidden views=$viewHidden")
        }
    }

    private fun hideViaSdk(uiSettings: UiSettings): Boolean {
        val method = setLogoEnableMethod ?: return false
        return runCatching {
            // 已取得高德授权：仅在二级投屏/异显场景关闭 SDK 自带 logo，避免水印遮挡导航信息。
            method.invoke(uiSettings, false)
            true
        }.getOrElse { error ->
            GtLog.w(TAG, "setLogoEnable(false) failed: ${error.javaClass.simpleName}")
            false
        }
    }

    private fun hideMatchingLogoViews(view: View): Int {
        var hidden = 0
        if (isLogoLikeView(view)) {
            view.visibility = View.GONE
            view.alpha = 0f
            hidden++
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                hidden += hideMatchingLogoViews(view.getChildAt(index))
            }
        }
        return hidden
    }

    private fun isLogoLikeView(view: View): Boolean {
        val resourceName = view.resourceEntryName()?.lowercase(Locale.US)
        if (resourceName != null && LOGO_ID_KEYWORDS.any { resourceName.contains(it) }) {
            return true
        }
        val labelText = (view as? TextView)?.text?.toString()
        val description = view.contentDescription?.toString()
        return listOfNotNull(labelText, description).any { label ->
            val lower = label.lowercase(Locale.US)
            label.contains("高德") ||
                lower.contains("amap") ||
                lower.contains("autonavi") ||
                lower.contains("copyright")
        }
    }

    private fun View.resourceEntryName(): String? {
        if (id == View.NO_ID) return null
        return runCatching { resources.getResourceEntryName(id) }.getOrNull()
    }

    private val LOGO_ID_KEYWORDS = listOf("logo", "copyright", "watermark")
}
