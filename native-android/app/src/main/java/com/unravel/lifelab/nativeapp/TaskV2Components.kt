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
    Canvas(
        modifier = modifier
            .size(iconSize)
            .semantics { contentDescription = "Status: $label" }
    ) {
        val strokeWidth = size.minDimension * 0.09f
        val radius = (size.minDimension - strokeWidth) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val bounds = Size(radius * 2f, radius * 2f)
        val topLeft = Offset(center.x - radius, center.y - radius)

        when (status) {
            StatusLogic.IN_PROGRESS -> {
                drawCircle(
                    color = StatusGray,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
                drawArc(
                    color = WarmYellow,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = bounds
                )
                drawCircle(
                    color = StatusGray,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
            }

            StatusLogic.REVIEW -> {
                drawCircle(
                    color = StatusGray,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
                drawArc(
                    color = ReviewPurple,
                    startAngle = -90f,
                    sweepAngle = 270f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = bounds
                )
                drawCircle(
                    color = StatusGray,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
            }

            StatusLogic.DONE -> {
                drawCircle(
                    color = DoneTeal,
                    radius = radius,
                    center = center
                )
                val check = Path().apply {
                    moveTo(center.x - radius * 0.45f, center.y + radius * 0.05f)
                    lineTo(center.x - radius * 0.10f, center.y + radius * 0.40f)
                    lineTo(center.x + radius * 0.50f, center.y - radius * 0.35f)
                }
                drawPath(
                    path = check,
                    color = Color.White,
                    style = Stroke(
                        width = strokeWidth * 1.15f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            else -> {
                drawCircle(
                    color = StatusGray,
                    radius = radius,
                    center = center,
                    style = Stroke(
                        width = strokeWidth,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(radius * 0.55f, radius * 0.40f),
                            0f
                        )
                    )
                )
            }
        }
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
