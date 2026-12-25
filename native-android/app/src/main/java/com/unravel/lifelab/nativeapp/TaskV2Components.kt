package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val StatusGray = Color(0xFF9E9E9E)
private val WarmYellow = Color(0xFFF2B233)
private val ReviewPurple = Color(0xFF7E57C2)
private val DoneTeal = Color(0xFF00897B)
private val RingTrack = Color(0xFFE0E0E0)

@Composable
fun StatusIcon(
    status: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    val label = StatusLogic.label(status)
    val scheme = MaterialTheme.colorScheme
    val dark = (scheme.surface.red + scheme.surface.green + scheme.surface.blue) / 3f < 0.5f
    val gray = if (dark) Color(0xFF9BA1AD) else Color(0xFF9499A2)
    val yellow = if (dark) WarmYellow else Color(0xFFB7791F)
    val purple = if (dark) Color(0xFFAD82EF) else Color(0xFF8359D0)
    val green = if (dark) Color(0xFF35A76E) else Color(0xFF208456)

    Canvas(
        modifier = modifier.size(iconSize).semantics { contentDescription = "Status: $label" }
    ) {
        val sw = size.minDimension * 0.09f
        val r = (size.minDimension - sw) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)

        when (status) {
            StatusLogic.IN_PROGRESS -> {
                drawCircle(yellow, r, c, style = Stroke(sw))
                val inner = r * 0.74f
                drawArc(yellow, -90f, 180f, true, Offset(c.x - inner, c.y - inner), Size(inner * 2f, inner * 2f))
            }
            StatusLogic.REVIEW -> {
                drawCircle(purple, r, c, style = Stroke(sw))
                drawCircle(purple, r * 0.60f, c)
            }
            StatusLogic.DONE -> {
                drawCircle(green, r, c)
                val check = Path().apply {
                    moveTo(c.x - r * 0.45f, c.y + r * 0.05f)
                    lineTo(c.x - r * 0.10f, c.y + r * 0.40f)
                    lineTo(c.x + r * 0.50f, c.y - r * 0.35f)
                }
                drawPath(check, Color.White, style = Stroke(sw * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            else -> drawCircle(gray, r, c, style = Stroke(sw, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.55f, r * 0.40f), 0f)))
        }
    }
}

@Composable
fun FavoriteGlyph(
    starred: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    val scheme = MaterialTheme.colorScheme
    val dark = (scheme.surface.red + scheme.surface.green + scheme.surface.blue) / 3f < 0.5f
    val amber = if (dark) WarmYellow else Color(0xFFB7791F)
    val muted = scheme.onSurfaceVariant
    val color = if (starred) amber else muted

    Canvas(modifier = modifier.size(iconSize)) {
        val sw = size.minDimension * 0.13f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = size.minDimension * 0.42f
        val inner = outer * 0.48f
        val star = Path()
        for (i in 0 until 10) {
            val angle = Math.toRadians((-90 + i * 36).toDouble())
            val rad = if (i % 2 == 0) outer.toDouble() else inner.toDouble()
            val x = cx + (rad * Math.cos(angle)).toFloat()
            val y = cy + (rad * Math.sin(angle)).toFloat()
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
        if (starred) drawPath(star, amber)
        drawPath(star, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun StatusSelector(
    status: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }) {
            StatusIcon(status = status)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            StatusLogic.STATUSES.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusIcon(status = option, iconSize = 20.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(StatusLogic.label(option))
                        }
                    },
                    onClick = {
                        expanded = false
                        if (option != status) onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
fun ProgressRing(
    done: Int,
    total: Int,
    modifier: Modifier = Modifier,
    ringSize: Dp = 40.dp
) {
    if (total <= 0) return
    val fraction = StatusLogic.progress(done, total)
    val label = StatusLogic.progressLabel(done, total) ?: return
    Box(
        modifier = modifier
            .size(ringSize)
            .semantics { contentDescription = "Subtasks: $done of $total done" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokeWidth = size.minDimension * 0.12f
            val radius = (size.minDimension - strokeWidth) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val topLeft = Offset(center.x - radius, center.y - radius)
            val bounds = Size(radius * 2f, radius * 2f)
            drawCircle(
                color = RingTrack,
                radius = radius,
                center = center,
                style = Stroke(width = strokeWidth)
            )
            if (fraction > 0f) {
                drawArc(
                    color = DoneTeal,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = bounds,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}
