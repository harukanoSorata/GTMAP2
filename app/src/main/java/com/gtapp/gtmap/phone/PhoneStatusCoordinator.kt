/**
 * 手机通话/媒体状态广播桥。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap.phone

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingAdapter
import java.lang.ref.WeakReference
import java.util.Locale

data class PhoneMediaStatus(
    val state: String = "none",
    val title: String = "",
    val artist: String = "",
)

data class PhoneCallStatus(
    val state: String = "none",
    val name: String = "",
)

object PhoneStatusCoordinator {
    private const val TAG = "PhoneStatus"
    private val instrumentAdapter = InstrumentPairingAdapter()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var serviceRef: WeakReference<PhoneStatusNotificationListenerService>? = null

    @Volatile
    private var lastMediaStatus = PhoneMediaStatus()

    @Volatile
    private var lastCallStatus = PhoneCallStatus()

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        val packageName = context.packageName
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        return enabled.split(':').any { item ->
            item.contains(packageName, ignoreCase = true)
        }
    }

    internal fun attachService(service: PhoneStatusNotificationListenerService) {
        initialize(service)
        serviceRef = WeakReference(service)
        refreshAndSend("listener_attach")
    }

    internal fun detachService(service: PhoneStatusNotificationListenerService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
    }

    fun refreshAndSend(reason: String = "refresh", force: Boolean = false) {
        val context = appContext ?: return
        if (!isNotificationAccessEnabled(context)) {
            publishIfChanged(PhoneMediaStatus(), PhoneCallStatus(), reason, force)
            return
        }

        val notifications = runCatching {
            serviceRef?.get()?.activeNotifications ?: emptyArray<StatusBarNotification>()
        }.getOrElse { error ->
            GtLog.d(TAG, "active notifications unavailable: ${error.message}")
            emptyArray()
        }
        val call = resolveCallStatus(notifications)
        val media = resolveMediaStatus(context)
        publishIfChanged(media, call, reason, force)
    }

    private fun publishIfChanged(
        media: PhoneMediaStatus,
        call: PhoneCallStatus,
        reason: String,
        force: Boolean,
    ) {
        if (force || media != lastMediaStatus) {
            val sent = instrumentAdapter.notifyPhoneMediaStatus(
                state = media.state,
                title = media.title,
                artist = media.artist,
            )
            if (sent) {
                lastMediaStatus = media
                GtLog.d(TAG, "media ${media.state} reason=$reason title=${media.title}")
            }
        }
        if (force || call != lastCallStatus) {
            val sent = instrumentAdapter.notifyPhoneCallStatus(
                state = call.state,
                name = call.name,
            )
            if (sent) {
                lastCallStatus = call
                GtLog.d(TAG, "call ${call.state} reason=$reason name=${call.name}")
            }
        }
    }

    private fun resolveMediaStatus(context: Context): PhoneMediaStatus {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return PhoneMediaStatus()
        val component = ComponentName(context, PhoneStatusNotificationListenerService::class.java)
        val controllers = runCatching { manager.getActiveSessions(component) }
            .getOrElse { error ->
                GtLog.d(TAG, "active media sessions unavailable: ${error.message}")
                emptyList()
            }

        val playing = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        val paused = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PAUSED ||
                it.playbackState?.state == PlaybackState.STATE_STOPPED
        }
        val controller = playing ?: paused ?: return PhoneMediaStatus()
        val metadata = controller.metadata
        val title = metadata?.displayTitle()
            ?: controller.packageName.takeIf { it.isNotBlank() }
            ?: ""
        val artist = metadata?.displayArtist().orEmpty()
        val state = if (playing != null) "playing" else "paused"
        return PhoneMediaStatus(
            state = state,
            title = sanitizeText(title, maxChars = 36),
            artist = sanitizeText(artist, maxChars = 24),
        )
    }

    private fun resolveCallStatus(notifications: Array<StatusBarNotification>): PhoneCallStatus {
        val callNotifications = notifications.filter { sbn ->
            sbn.notification.category == Notification.CATEGORY_CALL
        }
        val selected = callNotifications.firstOrNull { sbn ->
            sbn.notification.actions?.any { action ->
                val label = action.title?.toString().orEmpty().lowercase(Locale.US)
                label.contains("answer") || label.contains("accept") || label.contains("接听")
            } == true
        } ?: callNotifications.firstOrNull()

        selected ?: return PhoneCallStatus()
        val extras = selected.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val name = sanitizeText(title.ifBlank { text }, maxChars = 24)
        val incoming = selected.notification.actions?.any { action ->
            val label = action.title?.toString().orEmpty().lowercase(Locale.US)
            label.contains("answer") || label.contains("accept") || label.contains("接听")
        } == true
        return PhoneCallStatus(
            state = if (incoming) "incoming" else "active",
            name = name,
        )
    }

    private fun MediaMetadata.displayTitle(): String? {
        return getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    }

    private fun MediaMetadata.displayArtist(): String? {
        return getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
    }

    private fun sanitizeText(value: String, maxChars: Int): String {
        return value
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
            .take(maxChars)
    }
}

class PhoneStatusNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        PhoneStatusCoordinator.attachService(this)
    }

    override fun onCreate() {
        super.onCreate()
        PhoneStatusCoordinator.attachService(this)
    }

    override fun onDestroy() {
        PhoneStatusCoordinator.detachService(this)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        PhoneStatusCoordinator.refreshAndSend("notification_posted")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        PhoneStatusCoordinator.refreshAndSend("notification_removed")
    }
}
