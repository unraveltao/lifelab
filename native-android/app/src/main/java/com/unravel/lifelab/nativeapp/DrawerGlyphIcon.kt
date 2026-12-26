// DrawerGlyphIcon.kt — keep the package matching CollectionDrawer.kt.
package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun DrawerGlyphIcon(glyph: DrawerGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (glyph) {
            DrawerGlyph.INBOX -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * .12f, h * .26f),
                    size = Size(w * .76f, h * .54f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = stroke,
                )
                drawPath(
                    Path().apply {
                        moveTo(w * .34f, h * .60f)
                        lineTo(w * .43f, h * .69f)
                        lineTo(w * .57f, h * .69f)
                        lineTo(w * .66f, h * .60f)
                    },
                    tint,
                    style = stroke,
                )
            }

            DrawerGlyph.ARCHIVE -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * .08f, h * .18f),
                    size = Size(w * .84f, h * .18f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * .14f, h * .36f),
                    size = Size(w * .72f, h * .46f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * .40f, h * .56f),
                    end = Offset(w * .60f, h * .56f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            DrawerGlyph.TRASH -> {
                drawLine(
                    color = tint,
                    start = Offset(w * .16f, h * .28f),
                    end = Offset(w * .84f, h * .28f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawPath(
                    Path().apply {
                        moveTo(w * .38f, h * .17f)
                        lineTo(w * .62f, h * .17f)
                        moveTo(w * .22f, h * .30f)
                        lineTo(w * .28f, h * .84f)
                        lineTo(w * .72f, h * .84f)
                        lineTo(w * .78f, h * .30f)
                    },
                    tint,
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * .42f, h * .43f),
                    end = Offset(w * .44f, h * .71f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * .58f, h * .43f),
                    end = Offset(w * .56f, h * .71f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            DrawerGlyph.FOLDER -> {
                drawPath(
                    Path().apply {
                        moveTo(w * .12f, h * .30f)
                        lineTo(w * .38f, h * .30f)
                        lineTo(w * .46f, h * .40f)
                        lineTo(w * .88f, h * .40f)
                        lineTo(w * .88f, h * .80f)
                        lineTo(w * .12f, h * .80f)
                        close()
                    },
                    tint,
                    style = stroke,
                )
            }

            DrawerGlyph.LIST -> {
                listOf(.30f, .50f, .70f).forEach { y ->
                    drawCircle(
                        color = tint,
                        radius = 1.2.dp.toPx(),
                        center = Offset(w * .20f, h * y),
                    )
                    drawLine(
                        color = tint,
                        start = Offset(w * .36f, h * y),
                        end = Offset(w * .84f, h * y),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Composable
fun DisclosureGlyph(expanded: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        drawPath(
            Path().apply {
                if (expanded) {
                    moveTo(w * .25f, h * .40f)
                    lineTo(w * .50f, h * .65f)
                    lineTo(w * .75f, h * .40f)
                } else {
                    moveTo(w * .40f, h * .25f)
                    lineTo(w * .65f, h * .50f)
                    lineTo(w * .40f, h * .75f)
                }
            },
            tint,
            style = Stroke(
                1.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
