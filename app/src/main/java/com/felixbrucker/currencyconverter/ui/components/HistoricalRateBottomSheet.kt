package com.felixbrucker.currencyconverter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.felixbrucker.currencyconverter.model.Currency
import com.felixbrucker.currencyconverter.model.CurrencyType
import com.felixbrucker.currencyconverter.model.HistoricalChartSheetState
import com.felixbrucker.currencyconverter.model.HistoricalDataPoint
import com.felixbrucker.currencyconverter.util.CurrencyFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val ChartGainColor = Color(0xFF4ADE80)
private val ChartLossColor = Color(0xFFF87171)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoricalRateBottomSheet(
    state: HistoricalChartSheetState,
    sheetState: SheetState,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            SheetPairHeader(state = state)
            Spacer(modifier = Modifier.height(20.dp))
            ScrubbableRateChart(
                points = state.points,
                currency = state.currency,
                isPositive = (state.changePercent ?: 0.0) >= 0.0
            )
            Spacer(modifier = Modifier.height(18.dp))
            ChartSummaryRow(state = state)
        }
    }
}

@Composable
private fun SheetPairHeader(state: HistoricalChartSheetState) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SheetCurrencyAvatar(currency = state.currency)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "${state.currency.code} · ${state.currency.name}",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.currentRateText,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (state.changePercent != null) {
                Spacer(modifier = Modifier.width(8.dp))
                ChangePercentageBadge(
                    changePercent = state.changePercent
                )
            }
        }
    }
}

@Composable
private fun SheetCurrencyAvatar(currency: Currency) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
    ) {
        when (val type = currency.type) {
            is CurrencyType.Fiat -> Text(text = type.flagEmoji, fontSize = 16.sp)
            is CurrencyType.Crypto -> AsyncImage(
                model = type.imageUrl,
                contentDescription = "${currency.name} Icon"
            )
        }
    }
}

@Composable
private fun ScrubbableRateChart(
    points: List<HistoricalDataPoint>,
    currency: Currency,
    isPositive: Boolean,
) {
    if (points.size < 2) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
        ) {
            Text(
                text = "Not enough historical data yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val lineColor = if (isPositive) ChartGainColor else ChartLossColor

    Column(modifier = Modifier.fillMaxWidth()) {
        ChartPlotArea(
            points = points,
            currency = currency,
            lineColor = lineColor,
            selectedIndex = selectedIndex,
            onSelectIndex = { selectedIndex = it }
        )
        Spacer(modifier = Modifier.height(8.dp))
        ChartXAxisLabels(points = points)
    }
}

@Composable
private fun ChartPlotArea(
    points: List<HistoricalDataPoint>,
    currency: Currency,
    lineColor: Color,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
) {
    val minVal = remember(points) { points.minOf { it.rate } }
    val maxVal = remember(points) { points.maxOf { it.rate } }
    val range = (maxVal - minVal).takeIf { it > 0.0 } ?: (maxVal * 0.01).coerceAtLeast(0.0001)
    val paddedMin = minVal - range * 0.1
    val paddedMax = maxVal + range * 0.1
    val paddedRange = (paddedMax - paddedMin).coerceAtLeast(0.0001)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(200.dp)
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }
            val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

            ChartCanvas(
                points = points,
                paddedMin = paddedMin,
                paddedRange = paddedRange,
                lineColor = lineColor,
                gridColor = gridColor,
                selectedIndex = selectedIndex,
                onScrubX = { x ->
                    val ratio = (x / widthPx).coerceIn(0f, 1f)
                    val idx = (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                    onSelectIndex(idx)
                },
                onScrubEnd = { onSelectIndex(null) }
            )

            if (selectedIndex != null && selectedIndex in points.indices) {
                ChartTooltip(
                    point = points[selectedIndex],
                    index = selectedIndex,
                    totalCount = points.size,
                    paddedMin = paddedMin,
                    paddedRange = paddedRange,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    currency = currency
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))
        ChartYAxisLabels(
            minVal = paddedMin,
            maxVal = paddedMax,
            currency = currency
        )
    }
}

@Composable
private fun ChartCanvas(
    points: List<HistoricalDataPoint>,
    paddedMin: Double,
    paddedRange: Double,
    lineColor: Color,
    gridColor: Color,
    selectedIndex: Int?,
    onScrubX: (Float) -> Unit,
    onScrubEnd: () -> Unit,
) {
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(points) {
                detectTapGestures(
                    onPress = { offset ->
                        onScrubX(offset.x)
                        tryAwaitRelease()
                        onScrubEnd()
                    }
                )
            }
            .pointerInput(points) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> onScrubX(offset.x) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        onScrubX(change.position.x)
                    },
                    onDragEnd = onScrubEnd,
                    onDragCancel = onScrubEnd
                )
            }
    ) {
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
        for (i in 0..3) {
            val y = size.height * (i / 3f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
        }

        val coords = points.mapIndexed { idx, pt ->
            val x = (idx.toFloat() / (points.size - 1).coerceAtLeast(1)) * size.width
            val normY = ((pt.rate - paddedMin) / paddedRange).toFloat().coerceIn(0f, 1f)
            Offset(x, size.height - normY * size.height)
        }

        val linePath = buildSmoothPath(coords)
        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(coords.last().x, size.height)
            lineTo(coords.first().x, size.height)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.32f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        if (selectedIndex != null && selectedIndex in coords.indices) {
            val active = coords[selectedIndex]
            drawLine(
                color = Color.White.copy(alpha = 0.4f),
                start = Offset(active.x, 0f),
                end = Offset(active.x, size.height),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
            drawCircle(color = lineColor.copy(alpha = 0.3f), radius = 10.dp.toPx(), center = active)
            drawCircle(color = lineColor, radius = 5.dp.toPx(), center = active)
        }
    }
}

private fun buildSmoothPath(coords: List<Offset>): Path {
    val path = Path()
    if (coords.isEmpty()) return path
    path.moveTo(coords.first().x, coords.first().y)
    for (i in 1 until coords.size) {
        val prev = coords[i - 1]
        val curr = coords[i]
        val midX = (prev.x + curr.x) / 2f
        path.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
    }
    return path
}

@Composable
private fun ChartTooltip(
    point: HistoricalDataPoint,
    index: Int,
    totalCount: Int,
    paddedMin: Double,
    paddedRange: Double,
    widthPx: Float,
    heightPx: Float,
    currency: Currency,
) {
    val dateStr = remember(point.timestampMillis) {
        SimpleDateFormat("MMM dd · HH:mm", Locale.getDefault()).format(Date(point.timestampMillis))
    }
    val rateStr = CurrencyFormatter.formatRate(point.rate, currency)
    val xPx = (index.toFloat() / (totalCount - 1).coerceAtLeast(1)) * widthPx
    val normY = ((point.rate - paddedMin) / paddedRange).toFloat().coerceIn(0f, 1f)
    val yPx = heightPx - normY * heightPx
    val density = LocalDensity.current
    val tooltipWidthPx = with(density) { 128.dp.toPx() }
    val clampedX = (xPx - tooltipWidthPx / 2f).coerceIn(0f, (widthPx - tooltipWidthPx).coerceAtLeast(0f))
    val offsetY = (yPx - with(density) { 56.dp.toPx() }).coerceAtLeast(0f)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.offset { IntOffset(clampedX.roundToInt(), offsetY.roundToInt()) }
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = "$rateStr ${currency.code}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = dateStr,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun ChartYAxisLabels(
    minVal: Double,
    maxVal: Double,
    currency: Currency,
) {
    Column(
        modifier = Modifier.height(200.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.End
    ) {
        for (i in 3 downTo 0) {
            val value = minVal + (maxVal - minVal) * (i / 3.0)
            Text(
                text = CurrencyFormatter.formatRate(value, currency),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun ChartXAxisLabels(points: List<HistoricalDataPoint>) {
    val formatter = remember { SimpleDateFormat("MMM dd", Locale.getDefault()) }
    val labelCount = minOf(5, points.size)
    val indices = remember(points, labelCount) {
        if (labelCount <= 1) listOf(0)
        else (0 until labelCount).map { i ->
            ((i.toFloat() / (labelCount - 1)) * (points.size - 1)).roundToInt()
        }.distinct()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        for (idx in indices) {
            Text(
                text = formatter.format(Date(points[idx].timestampMillis)),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun ChartSummaryRow(state: HistoricalChartSheetState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ChartSummaryCard(
            label = "High",
            value = CurrencyFormatter.formatRate(state.high, state.currency),
            icon = Icons.AutoMirrored.Filled.TrendingUp,
            modifier = Modifier.weight(1f)
        )
        ChartSummaryCard(
            label = "Low",
            value = CurrencyFormatter.formatRate(state.low, state.currency),
            icon = Icons.AutoMirrored.Filled.TrendingDown,
            modifier = Modifier.weight(1f)
        )
        ChartSummaryCard(
            label = "Avg",
            value = CurrencyFormatter.formatRate(state.avg, state.currency),
            icon = null,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChartSummaryCard(
    label: String,
    value: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
