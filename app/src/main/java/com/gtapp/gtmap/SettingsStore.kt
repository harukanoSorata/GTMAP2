/**
 * 设置兼容门面，委托到各 Settings 模块。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.content.Context
import com.gtapp.gtmap.data.settings.AccountStore
import com.gtapp.gtmap.data.settings.CastSettings
import com.gtapp.gtmap.data.settings.GeneralSettings
import com.gtapp.gtmap.data.settings.PlaceSettings
import com.gtapp.gtmap.data.settings.ThemeSettings
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.screencast.TransportMode

data class LocalAccountState(
    val accountId: String = "",
    val username: String = "",
    val phone: String = "",
    val loggedIn: Boolean = false,
    val lastLoginAtMillis: Long = 0L
)

data class LocalAccountAuthResult(
    val success: Boolean,
    val message: String,
    val account: LocalAccountState
)

object SettingsStore {
    const val MAX_CAST_JPEG_QUALITY = 50

    fun isDarkModeEnabled(context: Context): Boolean =
        ThemeSettings.isDarkModeEnabled(context)

    fun setDarkModeEnabled(context: Context, enabled: Boolean) =
        ThemeSettings.setDarkModeEnabled(context, enabled)

    fun getRemoteThemeMode(context: Context): RemoteThemeMode =
        ThemeSettings.getRemoteThemeMode(context)

    fun setRemoteThemeMode(context: Context, mode: RemoteThemeMode, effectiveNight: Boolean) =
        ThemeSettings.setRemoteThemeMode(context, mode, effectiveNight)

    fun syncAmapNaviDayNightMode(context: Context, enabled: Boolean) =
        ThemeSettings.syncAmapNaviDayNightMode(context, enabled)

    fun isShowGpsInfo(context: Context): Boolean =
        GeneralSettings.isShowGpsInfo(context)

    fun setShowGpsInfo(context: Context, enabled: Boolean) =
        GeneralSettings.setShowGpsInfo(context, enabled)

    fun isOpenLastVehicleOnLaunchEnabled(context: Context): Boolean =
        GeneralSettings.isOpenLastVehicleOnLaunchEnabled(context)

    fun setOpenLastVehicleOnLaunchEnabled(context: Context, enabled: Boolean) =
        GeneralSettings.setOpenLastVehicleOnLaunchEnabled(context, enabled)

    fun isDevSimEnabled(context: Context): Boolean =
        GeneralSettings.isDevSimEnabled(context)

    fun setDevSimEnabled(context: Context, enabled: Boolean) =
        GeneralSettings.setDevSimEnabled(context, enabled)

    fun isCastEnabled(context: Context) : Boolean = CastSettings.isCastEnabled(context)
    fun setCastEnabled(context: Context, enabled: Boolean) = CastSettings.setCastEnabled(context, enabled)
    fun isStreamModeSelected(context: Context) : Boolean = CastSettings.isStreamModeSelected(context)
    fun setStreamModeSelected(context: Context, selected: Boolean) = CastSettings.setStreamModeSelected(context, selected)
    fun getCastTargetIp(context: Context) : String = CastSettings.getCastTargetIp(context)
    fun setCastTargetIp(context: Context, ip: String) = CastSettings.setCastTargetIp(context, ip)
    fun getCastTargetPort(context: Context) : Int = CastSettings.getCastTargetPort(context)
    fun setCastTargetPort(context: Context, port: Int) = CastSettings.setCastTargetPort(context, port)
    fun getCastJpegQuality(context: Context) : Int = CastSettings.getCastJpegQuality(context)
    fun setCastJpegQuality(context: Context, quality: Int) = CastSettings.setCastJpegQuality(context, quality)
    fun normalizeCastJpegQuality(quality: Int) : Int = CastSettings.normalizeCastJpegQuality(quality)
    fun getCastResolutionPercent(context: Context) : Int = CastSettings.getCastResolutionPercent(context)
    fun setCastResolutionPercent(context: Context, percent: Int) = CastSettings.setCastResolutionPercent(context, percent)
    fun normalizeCastResolutionPercent(percent: Int) : Int = CastSettings.normalizeCastResolutionPercent(percent)
    fun isCastGrayscale(context: Context) : Boolean = CastSettings.isCastGrayscale(context)
    fun setCastGrayscale(context: Context, enabled: Boolean) = CastSettings.setCastGrayscale(context, enabled)
    fun isCastRoiEnabled(context: Context) : Boolean = CastSettings.isCastRoiEnabled(context)
    fun setCastRoiEnabled(context: Context, enabled: Boolean) = CastSettings.setCastRoiEnabled(context, enabled)
    fun getCastRoiBlockWidth(context: Context) : Int = CastSettings.getCastRoiBlockWidth(context)
    fun setCastRoiBlockWidth(context: Context, value: Int) = CastSettings.setCastRoiBlockWidth(context, value)
    fun getCastRoiBlockHeight(context: Context) : Int = CastSettings.getCastRoiBlockHeight(context)
    fun setCastRoiBlockHeight(context: Context, value: Int) = CastSettings.setCastRoiBlockHeight(context, value)
    fun enforceCastRoiDisabled(context: Context) = CastSettings.enforceCastRoiDisabled(context)
    fun getCastPosterizeStep(context: Context) : Int = CastSettings.getCastPosterizeStep(context)
    fun setCastPosterizeStep(context: Context, value: Int) = CastSettings.setCastPosterizeStep(context, value)
    fun getCastContrastPercent(context: Context) : Int = CastSettings.getCastContrastPercent(context)
    fun setCastContrastPercent(context: Context, value: Int) = CastSettings.setCastContrastPercent(context, value)
    fun getCastSaturationPercent(context: Context) : Int = CastSettings.getCastSaturationPercent(context)
    fun setCastSaturationPercent(context: Context, value: Int) = CastSettings.setCastSaturationPercent(context, value)
    fun getCastSharpenPercent(context: Context) : Int = CastSettings.getCastSharpenPercent(context)
    fun setCastSharpenPercent(context: Context, value: Int) = CastSettings.setCastSharpenPercent(context, value)
    fun getCastTransport(context: Context) : TransportMode = CastSettings.getCastTransport(context)
    fun setCastTransport(context: Context, mode: TransportMode) = CastSettings.setCastTransport(context, mode)
    fun defaultPortForTransport(mode: TransportMode) : Int = CastSettings.defaultPortForTransport(mode)
    fun normalizeCastTargetPort(port: Int, mode: TransportMode) : Int = CastSettings.normalizeCastTargetPort(port, mode)

    fun hasRequestedPermission(context: Context, permission: String): Boolean =
        GeneralSettings.hasRequestedPermission(context, permission)

    fun markPermissionRequested(context: Context, permission: String) =
        GeneralSettings.markPermissionRequested(context, permission)

    fun getHomePlace(context: Context): SearchResultItem? =
        PlaceSettings.getHomePlace(context)

    fun setHomePlace(context: Context, item: SearchResultItem?) =
        PlaceSettings.setHomePlace(context, item)

    fun getCompanyPlaces(context: Context): List<SearchResultItem> =
        PlaceSettings.getCompanyPlaces(context)

    fun setCompanyPlaces(context: Context, items: List<SearchResultItem>) =
        PlaceSettings.setCompanyPlaces(context, items)

    fun getFrequentPlaces(context: Context): List<SearchResultItem> =
        PlaceSettings.getFrequentPlaces(context)

    fun setFrequentPlaces(context: Context, items: List<SearchResultItem>) =
        PlaceSettings.setFrequentPlaces(context, items)

    fun isAdvancedOptionsUnlocked(context: Context): Boolean =
        GeneralSettings.isAdvancedOptionsUnlocked(context)

    fun setAdvancedOptionsUnlocked(context: Context, unlocked: Boolean) =
        GeneralSettings.setAdvancedOptionsUnlocked(context, unlocked)

    fun isBikeLockCommunicationLogsEnabled(context: Context): Boolean =
        GeneralSettings.isBikeLockCommunicationLogsEnabled(context)

    fun setBikeLockCommunicationLogsEnabled(context: Context, enabled: Boolean) =
        GeneralSettings.setBikeLockCommunicationLogsEnabled(context, enabled)

    fun isExperiencePlanEnabled(context: Context): Boolean =
        GeneralSettings.isExperiencePlanEnabled(context)

    fun setExperiencePlanEnabled(context: Context, enabled: Boolean) =
        GeneralSettings.setExperiencePlanEnabled(context, enabled)

    fun getLocalAccountState(context: Context): LocalAccountState =
        AccountStore.getLocalAccountState(context)

    fun saveRemoteAccount(
        context: Context,
        username: String,
        phone: String,
        token: String,
        accountId: String? = null,
    ) = AccountStore.saveRemoteAccount(context, username, phone, token, accountId)

    fun getRemoteToken(context: Context): String = AccountStore.getRemoteToken(context)

    fun registerLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult =
        AccountStore.registerLocalAccount(context, phone, password)

    fun loginLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult =
        AccountStore.loginLocalAccount(context, phone, password)

    fun logoutLocalAccount(context: Context): LocalAccountState =
        AccountStore.logoutLocalAccount(context)
}
