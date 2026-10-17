/**
 * 车辆控制 SVG/矢量图标。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.content.res.AssetManager
import android.graphics.Picture
import android.graphics.RectF
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.caverock.androidsvg.SVG
import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

internal enum class VehicleControlSvg(val assetPath: String) {
    DoorLock("vehicle_control/01_door_lock_animated.svg"),
    VehiclePower("vehicle_control/02_vehicle_power_animated.svg"),
    RearTrunk("vehicle_control/03_rear_trunk_animated.svg")
}

private data class SvgLayer(val off: Picture, val on: Picture)

private data class VehicleIconLayers(
    val fallback: Picture? = null,
    val base: SvgLayer? = null,
    val primary: SvgLayer? = null,
    val secondary: SvgLayer? = null,
    val tertiary: SvgLayer? = null
)

@Composable
internal fun VehicleControlSvgIcon(
    icon: VehicleControlSvg,
    active: Boolean,
    tint: String? = null,
    modifier: Modifier = Modifier
) {
    val assets = LocalContext.current.assets
    val layers = remember(icon, tint) { loadLayers(assets, icon, tint) }
    val transition = updateTransition(targetState = active, label = "vehicleControlSvg")
    val progress = transition.animateFloat(
        transitionSpec = {
            tween(
                durationMillis = when (icon) {
                    VehicleControlSvg.DoorLock -> 400
                    VehicleControlSvg.VehiclePower -> 350
                    VehicleControlSvg.RearTrunk -> 500
                },
                easing = when (icon) {
                    VehicleControlSvg.VehiclePower -> CssEase
                    else -> SvgSpringEasing
                }
            )
        },
        label = "vehicleControlProgress"
    ) { if (it) 1f else 0f }

    Canvas(modifier = modifier) {
        drawIntoCanvas { composeCanvas ->
            val canvas = composeCanvas.nativeCanvas
            val destination = RectF(0f, 0f, size.width, size.height)
            val value = progress.value
            layers.fallback?.let {
                canvas.drawPicture(it, destination)
                return@drawIntoCanvas
            }
            when (icon) {
                VehicleControlSvg.DoorLock -> {
                    layers.base?.drawBlended(canvas, destination, value)
                    canvas.withSvgTransform(size.width, size.height) {
                        translate(0f, -50f * value)
                        rotate(-18f * value, 300f, 200f)
                        layers.primary?.drawBlended(this, SvgBounds, value)
                    }
                }
                VehicleControlSvg.VehiclePower -> {
                    canvas.withSvgTransform(size.width, size.height) {
                        val ringScale = 1f + 0.08f * value
                        scale(ringScale, ringScale, 300f, 280f)
                        layers.primary?.drawBlended(this, SvgBounds, value)
                    }
                    canvas.withSvgTransform(size.width, size.height) {
                        translate(0f, 25f * value)
                        layers.secondary?.drawBlended(this, SvgBounds, value)
                    }
                }
                VehicleControlSvg.RearTrunk -> {
                    layers.base?.drawBlended(canvas, destination, value)
                    layers.secondary?.drawBlended(canvas, destination, value, alpha = value)
                    layers.tertiary?.drawBlended(canvas, destination, value, alpha = value)
                    canvas.withSvgTransform(size.width, size.height) {
                        translate(0f, 120f * (1f - value))
                        val lidScaleY = 0.85f + 0.15f * value
                        scale(1f, lidScaleY, 300f, 162f)
                        layers.primary?.drawBlended(this, SvgBounds, value)
                    }
                }
            }
        }
    }
}

private fun loadLayers(
    assets: AssetManager,
    icon: VehicleControlSvg,
    tint: String? = null,
): VehicleIconLayers {
    val source = assets.open(icon.assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
    return runCatching { loadAnimatedLayers(source, icon, tint) }
        .getOrElse { loadStaticFallback(source) }
}

private fun loadAnimatedLayers(
    source: String,
    icon: VehicleControlSvg,
    tint: String?,
): VehicleIconLayers =
    when (icon) {
        VehicleControlSvg.DoorLock -> VehicleIconLayers(
            base = source.layer(excludeClasses = setOf("morph-shackle"), offColor = tint ?: Red, onColor = tint ?: Blue),
            primary = source.layer(targetClass = "morph-shackle", offColor = tint ?: Red, onColor = tint ?: Blue)
        )
        VehicleControlSvg.VehiclePower -> VehicleIconLayers(
            primary = source.layer(targetClass = "morph-power-ring", offColor = tint ?: Red, onColor = tint ?: Green),
            secondary = source.layer(targetClass = "morph-power-bar", offColor = tint ?: Red, onColor = tint ?: Green)
        )
        VehicleControlSvg.RearTrunk -> VehicleIconLayers(
            base = source.layer(
                excludeClasses = setOf("morph-cavity", "morph-strut", "morph-trunk-lid"),
                offColor = tint ?: TrunkOff,
                onColor = tint ?: Blue
            ),
            primary = source.layer(targetClass = "morph-trunk-lid", offColor = tint ?: TrunkOff, onColor = tint ?: Blue),
            secondary = source.layer(targetClass = "morph-cavity", offColor = tint ?: TrunkOff, onColor = tint ?: Blue),
            tertiary = source.layer(targetClass = "morph-strut", offColor = tint ?: TrunkOff, onColor = tint ?: Blue)
        )
    }

private fun loadStaticFallback(source: String): VehicleIconLayers {
    return VehicleIconLayers(fallback = source.staticPicture())
}

private fun String.layer(
    targetClass: String? = null,
    excludeClasses: Set<String> = emptySet(),
    offColor: String,
    onColor: String
): SvgLayer {
    val offSource = createLayerSource(this, targetClass, excludeClasses, offColor)
    val onSource = createLayerSource(this, targetClass, excludeClasses, onColor)
    return SvgLayer(offSource.toPicture(), onSource.toPicture())
}

private fun createLayerSource(
    source: String,
    targetClass: String?,
    excludeClasses: Set<String>,
    color: String
): String {
    val document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(InputSource(StringReader(source)))
    removeStyleElements(document.documentElement)

    if (targetClass != null) {
        val target = findByClass(document.documentElement, targetClass)
            ?: error("SVG layer not found: $targetClass")
        val clone = target.cloneNode(true)
        val wrapper = document.createElementNS("http://www.w3.org/2000/svg", "g")
        copyInheritedPresentation(target, wrapper)
        wrapper.appendChild(clone)
        removeAllChildren(document.documentElement)
        document.documentElement.appendChild(wrapper)
    } else {
        excludeClasses.forEach { className ->
            findByClass(document.documentElement, className)?.let { it.parentNode.removeChild(it) }
        }
    }
    document.documentElement.setAttribute("width", SVG_VIEWPORT_SIZE.toString())
    document.documentElement.setAttribute("height", SVG_VIEWPORT_SIZE.toString())
    return document.toXml().replace("currentColor", color)
}

private fun copyInheritedPresentation(source: Node, target: Element) {
    val ancestors = generateSequence(source.parentNode) { it.parentNode }
        .filterIsInstance<Element>()
        .toList()
        .asReversed()
    val attributes = listOf("fill", "stroke", "stroke-linecap", "stroke-linejoin")
    ancestors.forEach { ancestor ->
        attributes.forEach { attribute ->
            if (ancestor.hasAttribute(attribute)) {
                target.setAttribute(attribute, ancestor.getAttribute(attribute))
            }
        }
    }
}

private fun removeStyleElements(node: Node) {
    val children = (0 until node.childNodes.length).map { node.childNodes.item(it) }
    children.forEach { child ->
        if (child.nodeName.equals("style", ignoreCase = true)) {
            node.removeChild(child)
        } else {
            removeStyleElements(child)
        }
    }
}

private fun findByClass(node: Node, targetClass: String): Element? {
    if (node is Element) {
        val classes = node.getAttribute("class").split(' ').filter(String::isNotBlank)
        if (targetClass in classes) return node
    }
    for (index in 0 until node.childNodes.length) {
        findByClass(node.childNodes.item(index), targetClass)?.let { return it }
    }
    return null
}

private fun removeAllChildren(node: Node) {
    while (node.hasChildNodes()) node.removeChild(node.firstChild)
}

private fun Document.toXml(): String = StringWriter().also { output ->
    TransformerFactory.newInstance().newTransformer().apply {
        setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
    }.transform(DOMSource(this), StreamResult(output))
}.toString()

private fun String.toPicture(): Picture = SVG.getFromString(this).apply {
    setDocumentWidth(SVG_VIEWPORT_SIZE.toFloat())
    setDocumentHeight(SVG_VIEWPORT_SIZE.toFloat())
}.renderToPicture(SVG_VIEWPORT_SIZE, SVG_VIEWPORT_SIZE)

private fun String.staticPicture(): Picture = replace("currentColor", TrunkOff).toPicture()

private fun SvgLayer.drawBlended(
    canvas: android.graphics.Canvas,
    destination: RectF,
    progress: Float,
    alpha: Float = 1f
) {
    val offAlpha = ((1f - progress) * alpha * 255f).toInt().coerceIn(0, 255)
    val onAlpha = (progress * alpha * 255f).toInt().coerceIn(0, 255)
    if (offAlpha > 0) canvas.drawPictureWithAlpha(off, destination, offAlpha)
    if (onAlpha > 0) canvas.drawPictureWithAlpha(on, destination, onAlpha)
}

private fun android.graphics.Canvas.drawPictureWithAlpha(
    picture: Picture,
    destination: RectF,
    alpha: Int
) {
    val checkpoint = saveLayerAlpha(destination, alpha)
    drawPicture(picture, destination)
    restoreToCount(checkpoint)
}

private inline fun android.graphics.Canvas.withSvgTransform(
    width: Float,
    height: Float,
    draw: android.graphics.Canvas.() -> Unit
) {
    val checkpoint = save()
    scale(width / SVG_VIEWPORT_SIZE, height / SVG_VIEWPORT_SIZE)
    draw()
    restoreToCount(checkpoint)
}

private val SvgBounds = RectF(0f, 0f, SVG_VIEWPORT_SIZE.toFloat(), SVG_VIEWPORT_SIZE.toFloat())
private val SvgSpringEasing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
private val CssEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private const val SVG_VIEWPORT_SIZE = 600
private const val Red = "#ef4444"
private const val Blue = "#2563eb"
private const val Green = "#10b981"
private const val TrunkOff = "#1e293b"
