package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalVidoraColors
import com.example.ui.theme.VidoraDarkBackground
import com.example.ui.theme.VidoraMintAccent
import java.util.Locale
import kotlin.math.max

/**
 * Custom Vidora geometric brand mark: stylized letter V integrated with a downward download arrow.
 */
@Composable
fun VidoraLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    showBadgeBackground: Boolean = true,
) {
    val logoDescription = stringResource(R.string.cd_vidora_logo)
    val accent = MaterialTheme.colorScheme.primary
    val highlight = if (LocalVidoraColors.current.isDark) {
        Color(0xFF8EFCE0)
    } else {
        VidoraMintAccent
    }
    val badgeBg = if (LocalVidoraColors.current.isDark) {
        Color(0xFF162338)
    } else {
        VidoraDarkBackground
    }

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = logoDescription },
    ) {
        val w = this.size.width
        val h = this.size.height

        if (showBadgeBackground) {
            drawRoundRect(
                color = badgeBg,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(w * 0.28f, h * 0.28f),
            )
            drawRoundRect(
                color = accent.copy(alpha = 0.28f),
                topLeft = Offset(1f, 1f),
                size = Size(w - 2f, h - 2f),
                cornerRadius = CornerRadius(w * 0.28f, h * 0.28f),
                style = Stroke(width = w * 0.035f),
            )
        }

        val padX = w * 0.20f
        val topY = h * 0.23f
        val bottomY = h * 0.79f
        val strokeW = w * 0.115f

        // Outer V arms
        val vPath = Path().apply {
            moveTo(padX, topY)
            lineTo(w * 0.50f, bottomY)
            lineTo(w - padX, topY)
        }
        drawPath(
            path = vPath,
            brush = Brush.linearGradient(
                colors = listOf(highlight, accent),
                start = Offset(padX, topY),
                end = Offset(w - padX, bottomY),
            ),
            style = Stroke(
                width = strokeW,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        // Integrated downward download arrow shaft + chevron inside the V
        val shaftTop = h * 0.21f
        val arrowTipY = h * 0.57f
        val arrowHeadWing = w * 0.135f
        val arrowHeadY = h * 0.45f

        drawLine(
            color = highlight,
            start = Offset(w * 0.50f, shaftTop),
            end = Offset(w * 0.50f, arrowTipY),
            strokeWidth = strokeW * 0.82f,
            cap = StrokeCap.Round,
        )

        val arrowHead = Path().apply {
            moveTo(w * 0.50f - arrowHeadWing, arrowHeadY)
            lineTo(w * 0.50f, arrowTipY)
            lineTo(w * 0.50f + arrowHeadWing, arrowHeadY)
        }
        drawPath(
            path = arrowHead,
            color = highlight,
            style = Stroke(
                width = strokeW * 0.82f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
fun VidoraBrandHeader(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VidoraLogoMark(size = 34.dp)
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

object MediaFormatters {
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytesPerSec >= mb -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / mb)
            bytesPerSec >= kb -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / kb)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = max(0L, durationMs / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String? {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return null
        val seconds = remainingBytes / speedBytesPerSec
        return when {
            seconds < 60L -> "${max(1L, seconds)}s"
            seconds < 3600L -> "${seconds / 60L}m ${seconds % 60L}s"
            else -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m"
        }
    }

    fun formatDownloadDate(timestampMs: Long, locale: Locale = Locale.getDefault()): String {
        if (timestampMs <= 0L) return "—"
        val formatter = java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT,
            locale,
        )
        return formatter.format(java.util.Date(timestampMs))
    }
}
