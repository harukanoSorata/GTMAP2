package com.gtapp.gtmap.screencast

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import com.amap.api.navi.AMapNaviView
import com.gtapp.gtmap.OfficialRideNaviSession
import com.gtapp.gtmap.R
import com.gtapp.gtmap.RideNaviSessionConfig
import com.gtapp.gtmap.vNaviLog

class VirtualNaviPresentation(
    context: Context,
    display: Display,
    private val onFatalError: (String) -> Unit,
    private val onSessionEnded: () -> Unit
) : Presentation(context, display) {
    private lateinit var root: FrameLayout
    private var placeholderView: View? = null
    private var navigationView: View? = null
    private var pendingLocationPermissionGranted: Boolean = false
    private var naviView: AMapNaviView? = null
    private var naviSession: OfficialRideNaviSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }
        setContentView(root)
        showPlaceholder()
    }

    override fun onStart() {
        super.onStart()
        naviSession?.onResume()
    }

    override fun onStop() {
        naviSession?.onPause()
        super.onStop()
    }

    fun showPlaceholder(stopNavigation: Boolean = true) {
        vNaviLog("VirtualNaviPresentation showPlaceholder stopNavigation=$stopNavigation")
        ensurePlaceholderView()
        if (stopNavigation) {
            naviSession?.stopSession()
            destroyNavigationView()
        }
        navigationView?.visibility = View.GONE
        placeholderView?.visibility = View.VISIBLE
    }

    fun preloadNavigation(showGpsInfo: Boolean, locationPermissionGranted: Boolean) {
        vNaviLog(
            "VirtualNaviPresentation preloadNavigation " +
                "showGpsInfo=$showGpsInfo locationPermissionGranted=$locationPermissionGranted"
        )
        pendingLocationPermissionGranted = locationPermissionGranted
        naviSession?.updateLocationPermissionGranted(locationPermissionGranted)
    }

    fun startNavigation(config: RideNaviSessionConfig, showGpsInfo: Boolean, locationPermissionGranted: Boolean) {
        vNaviLog(
            "VirtualNaviPresentation startNavigation " +
            "showGpsInfo=$showGpsInfo locationPermissionGranted=$locationPermissionGranted"
        )
        pendingLocationPermissionGranted = locationPermissionGranted
        ensureNavigationView()
        placeholderView?.visibility = View.GONE
        navigationView?.visibility = View.VISIBLE
        navigationView?.post {
            vNaviLog("VirtualNaviPresentation startNavigation posted")
            naviSession?.startSession(config)
            naviSession?.updateLocationPermissionGranted(pendingLocationPermissionGranted)
        }
    }

    fun updateNavigation(showGpsInfo: Boolean, locationPermissionGranted: Boolean) {
        vNaviLog(
            "VirtualNaviPresentation updateNavigation " +
                "showGpsInfo=$showGpsInfo locationPermissionGranted=$locationPermissionGranted"
        )
        pendingLocationPermissionGranted = locationPermissionGranted
        ensureNavigationView()
        placeholderView?.visibility = View.GONE
        navigationView?.visibility = View.VISIBLE
        navigationView?.post {
            naviSession?.updateLocationPermissionGranted(pendingLocationPermissionGranted)
        }
    }

    fun release() {
        destroyNavigationView()
        dismiss()
    }

    private fun ensurePlaceholderView() {
        if (placeholderView != null) {
            return
        }

        val title = TextView(context).apply {
            text = context.getString(R.string.virtual_navi_placeholder_title)
            setTextColor(Color.WHITE)
            textSize = 28f
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(context).apply {
            text = context.getString(R.string.virtual_navi_placeholder_subtitle)
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val clock = TextClock(context).apply {
            format12Hour = "HH:mm:ss"
            format24Hour = "HH:mm:ss"
            setTextColor(0xFFFFD54F.toInt())
            textSize = 56f
            gravity = Gravity.CENTER
            isSingleLine = true
        }

        placeholderView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
            addView(
                title,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                subtitle,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = 20
                }
            )
            addView(
                clock,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = 48
                }
            )
        }.also { root.addView(it) }
    }

    private fun ensureNavigationView() {
        if (navigationView != null) {
            return
        }

        navigationView = LayoutInflater.from(context)
            .inflate(R.layout.activity_official_ride_navi, root, false)
            .also { root.addView(it) }

        naviView = navigationView?.findViewById(R.id.navi_view)

        val boundNaviView = naviView ?: run {
            onFatalError(context.getString(R.string.navi_init_failed))
            return
        }

        naviSession = OfficialRideNaviSession(
            context = context,
            callbacks = OfficialRideNaviSession.Callbacks(
                onFatalError = onFatalError,
                onSessionEnded = onSessionEnded
            )
        ).also { session ->
            session.attach(boundNaviView, null)
            session.onResume()
            session.updateLocationPermissionGranted(pendingLocationPermissionGranted)
        }
    }

    private fun destroyNavigationView() {
        naviSession?.destroy()
        naviSession = null
        navigationView?.let { root.removeView(it) }
        navigationView = null
        naviView = null
    }
}
