package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind

private typealias Line = (Int, Int, Int, Int) -> Unit

@Composable
private fun Outline(color: Color, description: String? = null, draw: (Line) -> Unit) {
    Canvas(Modifier.size(22.dp).semantics { if (description != null) contentDescription = description }) {
        val unit = size.width / 24
        draw { x, y, endX, endY ->
            drawLine(color, Offset(x * unit, y * unit), Offset(endX * unit, endY * unit),
                1.8f * unit, StrokeCap.Round)
        }
    }
}

@Composable
internal fun MonthArrow(next: Boolean) {
    val x = if (next) 15 else 9
    Outline(MaterialTheme.colorScheme.onSurface, if (next) "Next month" else "Previous month") { line ->
        line(24 - x, 6, x, 12)
        line(24 - x, 18, x, 12)
    }
}

@Composable
internal fun PostingIcon(kind: Kind) {
    Outline(financeTint(kind)) { line ->
        if (kind == Kind.TRANSFER) {
            line(3, 8, 21, 8)
            line(17, 4, 21, 8)
            line(3, 16, 21, 16)
            line(3, 16, 7, 20)
        } else {
            val tip = if (kind == Kind.INCOME) 5 else 19
            line(5, 19, 19, 5)
            line(tip, 24 - tip, tip, 12)
            line(tip, 24 - tip, 12, 24 - tip)
        }
    }
}

@Composable
internal fun ShortcutIcon(page: FinancePage) {
    Outline(MaterialTheme.colorScheme.onSurface) { line ->
        when (page) {
            FinancePage.Accounts -> {
                line(3, 6, 18, 3)
                line(3, 6, 21, 6)
                line(3, 6, 3, 20)
                line(3, 20, 21, 20)
                line(21, 20, 21, 6)
                line(21, 11, 15, 11)
                line(15, 11, 15, 15)
                line(15, 15, 21, 15)
            }
            FinancePage.Categories -> {
                for (x in listOf(4, 14)) for (y in listOf(4, 14)) {
                    line(x, y, x + 6, y)
                    line(x + 6, y, x + 6, y + 6)
                    line(x + 6, y + 6, x, y + 6)
                    line(x, y + 6, x, y)
                }
            }
            FinancePage.Import -> {
                line(12, 3, 12, 15)
                line(7, 8, 12, 3)
                line(17, 8, 12, 3)
                line(4, 15, 4, 20)
                line(4, 20, 20, 20)
                line(20, 15, 20, 20)
            }
            else -> Unit
        }
    }
}
