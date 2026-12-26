package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal enum class PaperSymbol {
    NOTE, HISTORY, IMPORT, SYMPTOM, EMOTION, EVENT, TASK, LINK, PENCIL, SEARCH,
    TREND, ENERGY, TIME, SLEEP, SCALE, ACTIVITY,
}

internal val MetricIcon.symbol get() = when (this) {
    MetricIcon.TREND -> PaperSymbol.TREND
    MetricIcon.ENERGY -> PaperSymbol.ENERGY
    MetricIcon.TIME -> PaperSymbol.TIME
    MetricIcon.SLEEP -> PaperSymbol.SLEEP
    MetricIcon.SCALE -> PaperSymbol.SCALE
    MetricIcon.ACTIVITY -> PaperSymbol.ACTIVITY
}

internal fun ActivityRow.symbol() = when (val id = target) {
    is RecordId.Domain -> when (id.kind) {
        DomainRecordKind.EVENT -> PaperSymbol.EVENT
        DomainRecordKind.EMOTION_OBSERVATION -> PaperSymbol.EMOTION
        DomainRecordKind.SYMPTOM_EPISODE, DomainRecordKind.SYMPTOM_UPDATE -> PaperSymbol.SYMPTOM
        DomainRecordKind.METRIC_DEFINITION, DomainRecordKind.METRIC_OBSERVATION -> PaperSymbol.ACTIVITY
        else -> PaperSymbol.HISTORY
    }
    is RecordId.Task -> PaperSymbol.TASK
    else -> PaperSymbol.NOTE
}

@Composable
internal fun PaperIcon(symbol: PaperSymbol, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val u = size.minDimension / 24
        val pen = Stroke(1.55f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(vararg coordinates: Int) {
            val path = Path()
            path.moveTo(coordinates[0] * u, coordinates[1] * u)
            for (i in 2 until coordinates.size step 2) path.lineTo(coordinates[i] * u, coordinates[i + 1] * u)
            drawPath(path, ink, style = pen)
        }
        fun box(x: Int, y: Int, right: Int, bottom: Int) {
            drawRoundRect(ink, Offset(x * u, y * u), Size((right - x) * u, (bottom - y) * u),
                CornerRadius(2 * u), style = pen)
        }
        when (symbol) {
            PaperSymbol.NOTE -> {
                line(4, 2, 14, 2, 20, 8, 20, 22, 4, 22, 4, 2)
                line(14, 2, 14, 8, 20, 8)
                line(8, 12, 16, 12)
                line(8, 16, 14, 16)
            }
            PaperSymbol.SEARCH -> {
                drawCircle(ink, 7 * u, Offset(10 * u, 10 * u), style = pen)
                line(15, 15, 21, 21)
            }
            PaperSymbol.HISTORY -> {
                box(3, 4, 21, 21)
                line(3, 9, 21, 9)
                line(9, 15, 15, 15)
                line(12, 12, 12, 18)
            }
            PaperSymbol.IMPORT -> {
                line(3, 14, 3, 21, 21, 21, 21, 14)
                line(6, 9, 12, 3, 18, 9)
                line(12, 4, 12, 16)
            }
            PaperSymbol.SYMPTOM, PaperSymbol.ACTIVITY -> line(2, 13, 7, 13, 10, 5, 14, 19, 17, 11, 22, 11)
            PaperSymbol.EMOTION -> {
                drawCircle(ink, 9.5f * u, style = pen)
                drawCircle(ink, 1f * u, Offset(9 * u, 10 * u))
                drawCircle(ink, 1f * u, Offset(15 * u, 10 * u))
                drawPath(Path().apply {
                    moveTo(8 * u, 14 * u)
                    cubicTo(10 * u, 17 * u, 14 * u, 17 * u, 16 * u, 14 * u)
                }, ink, style = pen)
            }
            PaperSymbol.EVENT -> {
                box(3, 5, 21, 21)
                line(8, 2, 8, 7)
                line(16, 2, 16, 7)
                line(3, 10, 21, 10)
            }
            PaperSymbol.TASK -> {
                box(3, 3, 21, 21)
                line(7, 12, 11, 16, 17, 9)
            }
            PaperSymbol.LINK -> {
                line(9, 9, 15, 3, 19, 3, 21, 5, 21, 9, 15, 15)
                line(9, 9, 3, 15, 3, 19, 5, 21, 9, 21, 15, 15)
                line(9, 15, 15, 9)
            }
            PaperSymbol.PENCIL -> {
                line(3, 21, 4, 16, 17, 3, 21, 7, 8, 20, 3, 21)
                line(14, 6, 18, 10)
            }
            PaperSymbol.TREND -> {
                line(3, 4, 3, 20, 21, 20)
                line(6, 15, 11, 10, 15, 13, 21, 6)
            }
            PaperSymbol.ENERGY -> line(14, 2, 4, 14, 11, 14, 10, 22, 20, 10, 13, 10, 14, 2)
            PaperSymbol.TIME -> {
                drawCircle(ink, 9.5f * u, style = pen)
                line(12, 6, 12, 12, 16, 15)
            }
            PaperSymbol.SLEEP -> {
                line(2, 4, 2, 20)
                line(2, 11, 20, 11, 22, 14, 22, 20)
                line(2, 16, 22, 16)
                box(5, 7, 11, 11)
            }
            PaperSymbol.SCALE -> {
                box(3, 4, 21, 21)
                line(7, 10, 10, 8, 14, 8, 17, 10)
                line(12, 13, 14, 8)
            }
        }
    }
}
