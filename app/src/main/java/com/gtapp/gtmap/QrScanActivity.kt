/**
 * 二维码扫描 Activity 与相机预览。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.client.android.Intents
import com.gtapp.gtmap.device.core.ScannedDeviceCode
import com.gtapp.gtmap.device.core.parseScannedDeviceCode
import com.gtapp.gtmap.device.tbox.pairing.TboxCodeParser
import com.gtapp.gtmap.feature.pairing.ManualImeiOverlay
import com.gtapp.gtmap.ui.theme.GTMAPTheme
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import kotlin.math.min

/**
 * 纯白大圆角扫码界面（安全无多余依赖，全版本兼容全屏沉浸）
 */
class QrScanActivity : ComponentActivity() {
    private lateinit var scannerView: DecoratedBarcodeView
    private lateinit var scanCanvasView: ScanCanvasOverlayView
    private val mainHandler = Handler(Looper.getMainLooper())
    private var accepted = false
    private var lastUnknownValue = ""
    private var lastUnknownAt = 0L
    private var tboxOnly = false
    private var instrumentOnly = false
    private var activityResumed = false
    private lateinit var rootView: FrameLayout
    private var manualImeiOverlay: ComposeView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        runCatching { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        super.onCreate(savedInstanceState)
        initFullScreen()

        tboxOnly = intent.getBooleanExtra(EXTRA_TBOX_ONLY, false)
        instrumentOnly = intent.getBooleanExtra(EXTRA_INSTRUMENT_ONLY, false)
        val darkMode = SettingsStore.isDarkModeEnabled(this)

        // 1. 底层相机取景器：去除自带文案与默认取景红线
        scannerView = DecoratedBarcodeView(this).apply {
            barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            setStatusText(null)
            // 安全隐藏 ZXing 内部自带的黑色取景蒙版与状态文本
            runCatching { viewFinder?.visibility = View.GONE }
            runCatching { statusView?.visibility = View.GONE }
            decodeContinuous(deviceCodeCallback)
        }

        // 2. 顶层 Canvas 动画与遮罩图层
        scanCanvasView = ScanCanvasOverlayView(this, darkMode)

        val root = FrameLayout(this).apply {
            setBackgroundColor(if (darkMode) Color.parseColor("#111214") else Color.parseColor("#F2F4F7"))
            // 相机层
            addView(
                scannerView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            // Canvas 纯白/纯黑大圆角遮罩及动画层（覆盖在相机之上）
            addView(
                scanCanvasView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            // 左上角返回按键
            addView(buildBackButton(darkMode))
        }
        rootView = root

        // 仪表专用扫码入口只认二维码；手动 IMEI 只用于 TBOX 绑定入口。
        if (!instrumentOnly) {
            rootView.addView(buildManualInputButton())
        }

        setContentView(rootView)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun initFullScreen() {
        // 1. 清除主题可能附带的强制非全屏标识并添加全屏 Flag
        window.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // 2. 允许内容延伸至刘海/挖孔区域（Android 9.0+），防止系统因避让摄像头而在顶部保留黑/白状态栏占位
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }

        // 3. 状态栏背景完全透明，禁止 DecorView 为系统状态栏留出额外 Padding
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.fitsSystemWindows = false

        // 4. Android 11+ (API 30+) 使用官方 InsetsController 强力隐藏状态栏
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(android.view.WindowInsets.Type.statusBars())
                controller.systemBarsBehavior =
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        // 5. 全屏沉浸式 Sticky Flag（全版本兼容）
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        initFullScreen()
        window.decorView.post { initFullScreen() }
        if (manualImeiOverlay == null) {
            scannerView.resume()
            scanCanvasView.startScanAnimation()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            initFullScreen()
        }
    }

    override fun onPause() {
        activityResumed = false
        scanCanvasView.stopScanAnimation()
        scannerView.pause()
        super.onPause()
    }

    override fun onDestroy() {
        scanCanvasView.stopScanAnimation()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private val deviceCodeCallback = object : BarcodeCallback {
        override fun barcodeResult(result: BarcodeResult?) {
            if (accepted) return
            val barcodeResult = result ?: return
            val raw = barcodeResult.text?.trim().orEmpty()
            if (raw.isEmpty()) return

            when (parseScannedDeviceCode(raw)) {
                is ScannedDeviceCode.Instrument -> {
                    if (tboxOnly) debounceUnknown(raw) else finishWithResult(raw, barcodeResult)
                }
                is ScannedDeviceCode.Tbox -> {
                    if (instrumentOnly) debounceUnknown(raw) else finishWithResult(raw, barcodeResult)
                }
                ScannedDeviceCode.Unknown -> debounceUnknown(raw)
            }
        }

        override fun possibleResultPoints(resultPoints: MutableList<com.google.zxing.ResultPoint>?) = Unit
    }

    private fun debounceUnknown(raw: String) {
        val now = System.currentTimeMillis()
        if (raw == lastUnknownValue && now - lastUnknownAt < UNKNOWN_DEBOUNCE_MS) return
        lastUnknownValue = raw
        lastUnknownAt = now
    }

    private fun finishWithResult(raw: String, result: BarcodeResult) {
        accepted = true
        mainHandler.removeCallbacksAndMessages(null)
        scannerView.pause()
        scanCanvasView.stopScanAnimation()
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(Intents.Scan.RESULT, raw)
                putExtra(Intents.Scan.RESULT_FORMAT, result.barcodeFormat?.toString())
                result.rawBytes?.let { putExtra(Intents.Scan.RESULT_BYTES, it) }
            }
        )
        finish()
    }

    private fun buildBackButton(darkMode: Boolean): View = FrameLayout(this).apply {
        // Match the AddDeviceScreen header: a 44dp transparent hit area with
        // a centered 27dp-scale back glyph.
        val size = dp(44f).toInt()
        layoutParams = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START).apply {
            marginStart = dp(18f).toInt()
            topMargin = dp(24f).toInt() // 全屏无状态栏下的贴合上边距
        }
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { finish() }

        addView(object : View(context) {
            private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (darkMode) Color.WHITE else Color.parseColor("#1F2937")
                style = Paint.Style.STROKE
                strokeWidth = dp(2.4f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            private val arrowPath = Path()

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                arrowPath.reset()
                val cx = width / 2f + dp(1f)
                val cy = height / 2f
                val arm = dp(7.5f)
                arrowPath.moveTo(cx + arm * 0.45f, cy - arm)
                arrowPath.lineTo(cx - arm * 0.55f, cy)
                arrowPath.lineTo(cx + arm * 0.45f, cy + arm)
                canvas.drawPath(arrowPath, arrowPaint)
            }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun buildManualInputButton(): View {
        val darkMode = SettingsStore.isDarkModeEnabled(this)
        val primary = Color.parseColor("#0066FF")
        val titleColor = if (darkMode) Color.WHITE else Color.parseColor("#111827")
        val subtitleColor = if (darkMode) Color.parseColor("#9CA3AF") else Color.parseColor("#6B7280")
        val cardColor = if (darkMode) Color.parseColor("#202226") else Color.WHITE

        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18f)
            setColor(cardColor)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18f)
            setColor(Color.WHITE)
        }
        val background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(40, 0, 102, 255)),
            normal,
            mask,
        )

        val card = FrameLayout(this).apply {
            this.background = background
            isClickable = true
            isFocusable = true
            minimumHeight = dp(112f).toInt()
            setOnClickListener { showManualImeiOverlay() }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                marginStart = dp(18f).toInt()
                marginEnd = dp(18f).toInt()
                bottomMargin = dp(24f).toInt()
            }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f).toInt(), dp(18f).toInt(), dp(18f).toInt(), dp(18f).toInt())
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_manual_imei)
            imageTintList = ColorStateList.valueOf(primary)
            layoutParams = LinearLayout.LayoutParams(dp(30f).toInt(), dp(30f).toInt())
        }

        val title = TextView(this).apply {
            text = getString(R.string.qr_manual_imei)
            setTextColor(titleColor)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(16f).toInt()
                marginEnd = dp(12f).toInt()
            }
        }

        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(subtitleColor)
            layoutParams = LinearLayout.LayoutParams(dp(24f).toInt(), dp(24f).toInt())
        }

        row.addView(icon)
        row.addView(title)
        row.addView(chevron)
        card.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL,
            ),
        )
        return card
    }

    private fun showManualImeiOverlay() {
        if (manualImeiOverlay != null || isFinishing || isDestroyed) return
        scannerView.pause()
        scanCanvasView.stopScanAnimation()
        val darkMode = SettingsStore.isDarkModeEnabled(this)
        val overlay = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                GTMAPTheme(darkTheme = darkMode, dynamicColor = false) {
                    ManualImeiOverlay(
                        darkMode = darkMode,
                        onConfirm = { raw ->
                            val identifier = TboxCodeParser.parse(raw)
                            if (identifier != null) {
                                accepted = true
                                finishWithManualResult(identifier.value)
                            }
                        },
                        onDismissed = { dismissManualImeiOverlay() },
                    )
                }
            }
        }
        manualImeiOverlay = overlay
        rootView.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun dismissManualImeiOverlay() {
        val overlay = manualImeiOverlay ?: return
        manualImeiOverlay = null
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        if (!accepted && activityResumed && !isFinishing && !isDestroyed) {
            scannerView.resume()
            scanCanvasView.startScanAnimation()
        }
    }

    private fun finishWithManualResult(imei: String) {
        accepted = true
        mainHandler.removeCallbacksAndMessages(null)
        scannerView.pause()
        scanCanvasView.stopScanAnimation()
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(Intents.Scan.RESULT, imei)
                putExtra(Intents.Scan.RESULT_FORMAT, BarcodeFormat.QR_CODE.toString())
            },
        )
        finish()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    companion object {
        const val EXTRA_TBOX_ONLY = "com.gtapp.gtmap.extra.TBOX_ONLY"
        const val EXTRA_INSTRUMENT_ONLY = "com.gtapp.gtmap.extra.INSTRUMENT_ONLY"
        const val UNKNOWN_DEBOUNCE_MS = 1_000L
    }
}

/**
 * 大圆角遮罩 + Canvas 动态光效视图（零第三方依赖，硬件加速稳定）。
 * 日间白色遮罩，夜间深色遮罩。
 */
class ScanCanvasOverlayView(context: Context, private val darkMode: Boolean = false) : View(context) {
    private val scanBoxRect = RectF()
    private val maskPath = Path()
    private val clipPath = Path()
    private val cornerPath = Path()

    // 动画状态
    private var scanProgress = 0.05f
    private var isMovingDown = true
    private var cornerFocusProgress = 0f
    private var scanAnimator: ValueAnimator? = null
    private var cornerAnimator: ValueAnimator? = null

    // 1. 遮罩画笔：日间纯白、夜间深色，避免夜间扫码仍是整屏白底
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (darkMode) Color.parseColor("#111214") else Color.parseColor("#F2F4F7")
        style = Paint.Style.FILL
    }

    // 2. 扫码框极细底框边线
    private val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = if (darkMode) Color.parseColor("#3A3D42") else Color.parseColor("#E5E7EB")
    }

    // 3. 悬浮四角圆角蓝色强调护边（带向中心聚拢动画）
    private val cornerAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.2f)
        color = Color.parseColor("#0A69F6")
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // 4. 简约风格细激光线画笔
    private val laserLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
    }

    // 5. 极简微弱光晕画笔（仅微量环境光，不遮挡画面）
    private val laserAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    // 扫描光效的 Shader 只随尺寸变化创建；onDraw 每帧只做 translate，避免 GC 抖动
    private var auraDownShader: LinearGradient? = null
    private var auraUpShader: LinearGradient? = null
    private var lineShader: LinearGradient? = null
    private var lineShaderWidth = -1f
    private val auraGradientColors = intArrayOf(Color.TRANSPARENT, Color.parseColor("#180A69F6"))
    private val lineGradientColors = intArrayOf(
        Color.TRANSPARENT,
        Color.parseColor("#990A69F6"),
        Color.parseColor("#60A5FA"),
        Color.parseColor("#990A69F6"),
        Color.TRANSPARENT,
    )
    private val lineGradientStops = floatArrayOf(0f, 0.2f, 0.5f, 0.8f, 1f)

    fun startScanAnimation() {
        if (scanAnimator?.isRunning == true) return

        // 1. 扫描线条上下匀速平滑呼吸移动动画
        scanAnimator = ValueAnimator.ofFloat(0.06f, 0.94f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animation ->
                val curr = animation.animatedValue as Float
                isMovingDown = curr >= scanProgress
                scanProgress = curr
                postInvalidateOnAnimation()
            }
            start()
        }

        // 2. 四角蓝色外护边向中心聚拢对焦的呼吸动画
        cornerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animation ->
                cornerFocusProgress = animation.animatedValue as Float
                postInvalidateOnAnimation()
            }
            start()
        }
    }

    fun stopScanAnimation() {
        scanAnimator?.cancel()
        scanAnimator = null
        cornerAnimator?.cancel()
        cornerAnimator = null
    }

    override fun onDetachedFromWindow() {
        stopScanAnimation()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 扫码框尺寸计算：占屏幕宽度的 80%，上限 320dp，大圆角 30dp
        val boxSize = min(w * 0.80f, dp(320f))
        val boxLeft = (w - boxSize) / 2f
        val boxTop = (h - boxSize) * 0.38f // 偏上的黄金取景比例
        val boxRight = boxLeft + boxSize
        val boxBottom = boxTop + boxSize
        val cornerRadius = dp(30f)

        scanBoxRect.set(boxLeft, boxTop, boxRight, boxBottom)

        // ----------------- Step 1: 遮罩 + EVEN_ODD 镂空中心取景框 -----------------
        // 使用高效稳定的矢量填充，避免 saveLayer 在部分机型上显存溢出或渲染异常
        maskPath.reset()
        maskPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        maskPath.addRoundRect(scanBoxRect, cornerRadius, cornerRadius, Path.Direction.CW)
        maskPath.fillType = Path.FillType.EVEN_ODD
        canvas.drawPath(maskPath, maskPaint)

        // ----------------- Step 2: 绘制大圆角极简浅灰底框 -----------------
        canvas.drawRoundRect(scanBoxRect, cornerRadius, cornerRadius, boxBorderPaint)

        // ----------------- Step 3: 绘制独立悬浮且动态向中心收拢的四角蓝色护边 -----------------
        // 间距由初始 13dp 动态收缩至 5dp
        val maxGap = dp(13f)
        val minGap = dp(5f)
        val currentGap = maxGap - (maxGap - minGap) * cornerFocusProgress
        drawCornerAccents(canvas, scanBoxRect, cornerRadius, currentGap)

        // ----------------- Step 4: 在圆角框内部绘制极简风格的扫描光线 -----------------
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(scanBoxRect, cornerRadius, cornerRadius, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val currentLaserY = scanBoxRect.top + scanBoxRect.height() * scanProgress

        // 极简微弱光晕（仅 10dp 高度，极低不透明度，透亮无杂质）
        val auraHeight = dp(10f)
        val auraTop = if (isMovingDown) currentLaserY - auraHeight else currentLaserY
        if (auraDownShader == null) {
            auraDownShader = LinearGradient(
                0f, 0f, 0f, auraHeight,
                auraGradientColors,
                null,
                Shader.TileMode.CLAMP,
            )
            auraUpShader = LinearGradient(
                0f, 0f, 0f, auraHeight,
                intArrayOf(auraGradientColors[1], auraGradientColors[0]),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        val auraWidth = (scanBoxRect.width() - dp(16f)).coerceAtLeast(0f)
        laserAuraPaint.shader = if (isMovingDown) auraDownShader else auraUpShader
        canvas.save()
        canvas.translate(scanBoxRect.left + dp(8f), auraTop)
        canvas.drawRect(0f, 0f, auraWidth, auraHeight, laserAuraPaint)
        canvas.restore()

        // 极简纤细扫描线：两端优雅渐隐，中心点缀科技高亮
        val lineWidth = (scanBoxRect.width() - dp(28f)).coerceAtLeast(1f)
        if (lineShader == null || lineShaderWidth != lineWidth) {
            lineShaderWidth = lineWidth
            lineShader = LinearGradient(
                0f, 0f, lineWidth, 0f,
                lineGradientColors,
                lineGradientStops,
                Shader.TileMode.CLAMP,
            )
        }
        laserLinePaint.shader = lineShader
        canvas.save()
        canvas.translate(scanBoxRect.left + dp(14f), currentLaserY)
        canvas.drawLine(0f, 0f, lineWidth, 0f, laserLinePaint)
        canvas.restore()

        canvas.restore()
    }

    private fun drawCornerAccents(canvas: Canvas, baseRect: RectF, baseRadius: Float, gap: Float) {
        val armLength = dp(16f)

        // 同心外护边参数计算
        val outerLeft = baseRect.left - gap
        val outerTop = baseRect.top - gap
        val outerRight = baseRect.right + gap
        val outerBottom = baseRect.bottom + gap
        val radius = baseRadius + gap

        // 聚拢时轻微提高不透明度，增强对焦呼吸质感
        cornerAccentPaint.alpha = (180 + (75 * cornerFocusProgress)).toInt()

        // 1. 左上角护边
        cornerPath.reset()
        cornerPath.moveTo(outerLeft, outerTop + radius + armLength)
        cornerPath.lineTo(outerLeft, outerTop + radius)
        cornerPath.arcTo(outerLeft, outerTop, outerLeft + radius * 2, outerTop + radius * 2, 180f, 90f, false)
        cornerPath.lineTo(outerLeft + radius + armLength, outerTop)
        canvas.drawPath(cornerPath, cornerAccentPaint)

        // 2. 右上角护边
        cornerPath.reset()
        cornerPath.moveTo(outerRight - radius - armLength, outerTop)
        cornerPath.lineTo(outerRight - radius, outerTop)
        cornerPath.arcTo(outerRight - radius * 2, outerTop, outerRight, outerTop + radius * 2, 270f, 90f, false)
        cornerPath.lineTo(outerRight, outerTop + radius + armLength)
        canvas.drawPath(cornerPath, cornerAccentPaint)

        // 3. 左下角护边
        cornerPath.reset()
        cornerPath.moveTo(outerLeft, outerBottom - radius - armLength)
        cornerPath.lineTo(outerLeft, outerBottom - radius)
        cornerPath.arcTo(outerLeft, outerBottom - radius * 2, outerLeft + radius * 2, outerBottom, 180f, -90f, false)
        cornerPath.lineTo(outerLeft + radius + armLength, outerBottom)
        canvas.drawPath(cornerPath, cornerAccentPaint)

        // 4. 右下角护边
        cornerPath.reset()
        cornerPath.moveTo(outerRight - radius - armLength, outerBottom)
        cornerPath.lineTo(outerRight - radius, outerBottom)
        cornerPath.arcTo(outerRight - radius * 2, outerBottom - radius * 2, outerRight, outerBottom, 90f, -90f, false)
        cornerPath.lineTo(outerRight, outerBottom - radius - armLength)
        canvas.drawPath(cornerPath, cornerAccentPaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
