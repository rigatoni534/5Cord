package com.fivecord.ui.kit

import android.graphics.Matrix
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath

/**
 * A shape partway through morphing between two (normalized 0..1) Material shapes, e.g.
 * MaterialShapes.Circle → MaterialShapes.Cookie9Sided. [rotation] is in degrees.
 */
class MorphShape(
    private val morph: Morph,
    private val progress: Float,
    private val rotation: Float = 0f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        // A spinning shape's corners can reach past its box, where they'd be cut flat. Shrink it
        // just enough to fit at any angle (by its farthest point, so it doesn't pulse as it turns).
        val fit = if (rotation != 0f) fitScale(morph, progress) else 1f
        val matrix = Matrix().apply {
            setScale(size.width * fit, size.height * fit)
            postTranslate(size.width * (1f - fit) / 2f, size.height * (1f - fit) / 2f)
            if (rotation != 0f) postRotate(rotation, size.width / 2f, size.height / 2f)
        }
        path.transform(matrix)
        return Outline.Generic(path.asComposePath())
    }
}

/** How much to scale a unit-square shape so every point stays within 0.5 of its center. */
private fun fitScale(morph: Morph, progress: Float): Float {
    var far = 0f
    fun reach(x: Float, y: Float) {
        val dx = x - 0.5f
        val dy = y - 0.5f
        far = maxOf(far, dx * dx + dy * dy)
    }
    // Points along each curve (rounded corners bulge between their anchors).
    for (c in morph.asCubics(progress)) {
        for (step in 0..4) {
            val t = step / 4f
            val u = 1f - t
            val a = u * u * u
            val b = 3 * u * u * t
            val d = 3 * u * t * t
            val e = t * t * t
            reach(
                a * c.anchor0X + b * c.control0X + d * c.control1X + e * c.anchor1X,
                a * c.anchor0Y + b * c.control0Y + d * c.control1Y + e * c.anchor1Y,
            )
        }
    }
    val r = kotlin.math.sqrt(far)
    return if (r > 0.5f) 0.5f / r else 1f
}
