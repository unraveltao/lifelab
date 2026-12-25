package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun RoundSubtaskCheckbox(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val dark = (scheme.surface.red + scheme.surface.green + scheme.surface.blue) / 3f < 0.5f
    val green = if (dark) Color(0xFF35A76E) else Color(0xFF208456)
    val outline = scheme.onSurfaceVariant.copy(alpha = if (enabled) 0.65f else 0.38f)

    Box(
        modifier = modifier
            .size(48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val sw = size.minDimension * 0.09f
            val r = (size.minDimension - sw) / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            if (checked) {
                drawCircle(green, r, c)
                val check = Path().apply {
                    moveTo(c.x - r * 0.45f, c.y + r * 0.05f)
                    lineTo(c.x - r * 0.10f, c.y + r * 0.40f)
                    lineTo(c.x + r * 0.50f, c.y - r * 0.35f)
                }
                drawPath(
                    check,
                    Color.White,
                    style = Stroke(sw * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            } else {
                drawCircle(outline, r, c, style = Stroke(sw))
            }
        }
    }
}
