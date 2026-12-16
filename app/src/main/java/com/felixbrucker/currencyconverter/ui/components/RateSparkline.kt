package com.felixbrucker.currencyconverter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private val SparklineGainColor = Color(0xFF4ADE80)
private val SparklineLossColor = Color(0xFFF87171)

@Composable
fun RateSparkline(
    points: List<Double>,
    isPositive: Boolean,
    modifier: Modifier = Modifier,
) {
    val lineColor = if (isPositive) SparklineGainColor else SparklineLossColor
    val minVal = remember(points) { points.minOrNull() ?: 0.0 }
    val maxVal = remember(points) { points.maxOrNull() ?: 0.0 }

    Box(
        modifier = modifier
            .width(36.dp)
            .height(8.dp)
            .padding(horizontal = 2.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (points.size < 2) return@Canvas
            val range = (maxVal - minVal).takeIf { it > 0.0 } ?: 1.0
            val stepX = size.width / (points.size - 1).coerceAtLeast(1)
            val path = Path()

            points.forEachIndexed { index, value ->
                val x = index * stepX
                val normalizedY = ((value - minVal) / range).toFloat()
                val y = size.height - (normalizedY * size.height)
                if (index == 0) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }

            val fillPath = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.32f), Color.Transparent)
                )
            )

            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}
