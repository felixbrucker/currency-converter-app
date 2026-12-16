package com.felixbrucker.currencyconverter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

private val GainGreen = Color(0xFF4ADE80)
private val GainGreenBg = Color(0xFF22C55E).copy(alpha = 0.16f)
private val LossRed = Color(0xFFF87171)
private val LossRedBg = Color(0xFFEF4444).copy(alpha = 0.16f)

@Composable
fun ChangePercentageBadge(
    changePercent: Double,
    modifier: Modifier = Modifier,
) {
    val isPositive = changePercent >= 0.0
    val arrow = if (isPositive) "▲" else "▼"
    val sign = if (isPositive) "+" else "-"
    val formatted = String.format(Locale.US, "%.2f", abs(changePercent))
    val textColor = if (isPositive) GainGreen else LossRed
    val bgColor = if (isPositive) GainGreenBg else LossRedBg

    Text(
        text = "$arrow $sign$formatted%",
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}
