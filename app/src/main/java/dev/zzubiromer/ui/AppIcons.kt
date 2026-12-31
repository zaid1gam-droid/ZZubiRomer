package dev.zzubiromer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Tab icons drawn for this app. The colour comes from the tint, so black here is only a placeholder. */
internal object AppIcons {

    /** The power symbol, for Disconnect where there's no room for the word. */
    val Power: ImageVector by lazy {
        ImageVector.Builder("Power", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
                moveTo(7.4f, 6.45f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 16.6f, y1 = 6.45f)
                moveTo(12f, 3.5f); lineTo(12f, 12f)
            }
        }.build()
    }

    /** A gauge: a dial open at the bottom, with its needle. */
    val Dial: ImageVector by lazy {
        ImageVector.Builder("Dial", 24.dp, 24.dp, 24f, 24f).apply {
            // The scale: three quarters of a circle round (12, 13).
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
                moveTo(5.64f, 19.36f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 18.36f, y1 = 19.36f)
            }
            // Marks at the start, the top and the end of the scale.
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round) {
                moveTo(7.76f, 17.24f); lineTo(8.82f, 16.18f)
                moveTo(12f, 7f); lineTo(12f, 8.5f)
                moveTo(16.24f, 17.24f); lineTo(15.18f, 16.18f)
            }
            // The needle, pointing up and to the right.
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 13f); lineTo(16.6f, 8.4f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(14f, 13f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 10f, y1 = 13f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 14f, y1 = 13f)
                close()
            }
        }.build()
    }

    /**
     * A full-face racing helmet facing right, tipped forward, as in the picture the user chose: the
     * visor (with its hinge ring and divider) and the stripe along the bottom are gaps in the shape.
     */
    val Helmet: ImageVector by lazy {
        ImageVector.Builder("Helmet", 24.dp, 24.dp, 24f, 24f).apply {
            val ink = SolidColor(Color.Black)
            // The shell, with the visor's outline cut into the face and the stripe gap under it.
            path(fill = ink) {
                moveTo(20.63f, 7.4f)
                lineTo(9.4f, 7.3f)
                curveTo(7.9f, 7.3f, 6.9f, 8.6f, 6.9f, 10f)
                curveTo(6.9f, 11.3f, 7.7f, 12.3f, 9f, 12.8f)
                curveTo(12.5f, 14.2f, 16.8f, 15.1f, 21.28f, 15.6f)
                lineTo(21.6f, 19.6f)
                lineTo(21.6f, 20.18f)
                lineTo(2.9f, 14.57f)
                curveTo(2.6f, 13.7f, 2.5f, 12.8f, 2.5f, 11.8f)
                curveTo(2.5f, 6.4f, 6.3f, 2f, 10.9f, 2f)
                curveTo(15f, 2f, 18.7f, 4f, 20.6f, 7f)
                close()
            }
            // The visor's hinge end, with the ring.
            path(fill = ink, pathFillType = PathFillType.EvenOdd) {
                moveTo(12.2f, 8.1f)
                lineTo(9.4f, 8.1f)
                curveTo(8.4f, 8.1f, 7.7f, 9f, 7.7f, 10f)
                curveTo(7.7f, 11f, 8.3f, 11.7f, 9.3f, 12f)
                lineTo(13.3f, 12.94f)
                close()
                moveTo(8.6f, 10f)
                arcTo(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 10.6f, y1 = 10f)
                arcTo(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 8.6f, y1 = 10f)
                close()
                moveTo(9.15f, 10f)
                arcTo(0.45f, 0.45f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 10.05f, y1 = 10f)
                arcTo(0.45f, 0.45f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 9.15f, y1 = 10f)
                close()
            }
            // The visor's lens, beyond the divider.
            path(fill = ink) {
                moveTo(13f, 8.1f)
                lineTo(20.7f, 8.2f)
                lineTo(21.21f, 14.8f)
                curveTo(18.6f, 14.45f, 16.2f, 13.85f, 14.1f, 13.13f)
                close()
            }
            // The band below the stripe.
            path(fill = ink) {
                moveTo(3.15f, 15.55f)
                lineTo(21.6f, 21.08f)
                lineTo(21.6f, 21.5f)
                curveTo(21.6f, 22.1f, 21.1f, 22.3f, 20.5f, 22.15f)
                lineTo(3.9f, 17f)
                curveTo(3.5f, 16.6f, 3.3f, 16.1f, 3.15f, 15.55f)
                close()
            }
        }.build()
    }

    /** A saved log: two axes with a line climbing across them. */
    val LogChart: ImageVector by lazy {
        ImageVector.Builder("LogChart", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(3.5f, 3.5f); lineTo(3.5f, 20.5f); lineTo(20.5f, 20.5f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
                moveTo(6.5f, 16f); lineTo(10f, 11.5f); lineTo(13f, 14f); lineTo(19.5f, 6f)
            }
        }.build()
    }

    /** The CAN bus: two wires with three modules hanging off them. */
    val CanBus: ImageVector by lazy {
        ImageVector.Builder("CanBus", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(2.5f, 14f); lineTo(21.5f, 14f)
                moveTo(2.5f, 18f); lineTo(21.5f, 18f)
                moveTo(6f, 9f); lineTo(6f, 14f)
                moveTo(12f, 9f); lineTo(12f, 18f)
                moveTo(18f, 9f); lineTo(18f, 14f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(3.5f, 3.5f); lineTo(8.5f, 3.5f); lineTo(8.5f, 9f); lineTo(3.5f, 9f); close()
                moveTo(9.5f, 3.5f); lineTo(14.5f, 3.5f); lineTo(14.5f, 9f); lineTo(9.5f, 9f); close()
                moveTo(15.5f, 3.5f); lineTo(20.5f, 3.5f); lineTo(20.5f, 9f); lineTo(15.5f, 9f); close()
            }
        }.build()
    }}
