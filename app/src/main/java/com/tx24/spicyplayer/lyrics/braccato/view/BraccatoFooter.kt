package com.tx24.spicyplayer.lyrics.braccato.view

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsMaskStops
import com.tx24.spicyplayer.lyrics.spicy.models.FooterLine
import kotlin.math.roundToInt

/**
 * Where the lyrics come from and who synced them, under the last line: placed at [contentEnd]
 * (CSS px from the top, NaN to hide) as the renderer scrolls, and faded at the edges like the lyrics.
 */
@Composable
internal fun BraccatoFooter(
    lines: List<FooterLine>,
    contentEnd: FloatState,
    sideFraction: Float,
    mask: LyricsMaskStops,
    onProfile: (FooterLine) -> Unit,
) {
    if (lines.isEmpty()) return
    val density = LocalDensity.current.density
    val gapPx = 12f * density
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        mask.outerTop to Color.Transparent,
                        mask.innerTop to Color.Black,
                        mask.innerBottom to Color.Black,
                        mask.outerBottom to Color.Transparent,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .offset {
                    val end = contentEnd.floatValue
                    if (end.isNaN()) IntOffset(0, OFF_SCREEN) else IntOffset(0, (end * density + gapPx).roundToInt())
                }
                .insetSides(sideFraction),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (line in lines) FooterRow(line, onProfile)
        }
    }
}

private const val OFF_SCREEN = 1_000_000

/** Insets by [fraction] of the width on either side, as the lyrics are. */
private fun Modifier.insetSides(fraction: Float): Modifier = layout { measurable, constraints ->
    val side = (constraints.maxWidth * fraction).roundToInt()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (constraints.maxWidth - side * 2).coerceAtLeast(0)))
    layout(constraints.maxWidth, placeable.height) { placeable.place(side, 0) }
}

@Composable
private fun FooterRow(line: FooterLine, onProfile: (FooterLine) -> Unit) {
    val color = Color.White.copy(alpha = 0.55f)
    val size = 13.sp
    if (line.kind != FooterLine.Kind.CONTRIBUTOR || line.name == null) {
        Text(line.text, color = color, fontSize = size, lineHeight = 18.sp)
        return
    }
    Row(
        Modifier.then(if (line.profileUrl != null) Modifier.clickable { onProfile(line) } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${line.label ?: ""} ", color = color, fontSize = size)
        line.avatarUrl?.let { url ->
            Avatar(url)
            Spacer(Modifier.width(4.dp))
        }
        Text("@${line.name}", color = Color.White.copy(alpha = 0.8f), fontSize = size, fontWeight = FontWeight.Bold)
    }
}

/** A credited person's picture, moving when the source gives an animated one. */
@Composable
private fun Avatar(url: String) {
    val context = LocalContext.current
    val request = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(96)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decoderFactory(ImageDecoderDecoder.Factory()) }            .build()
    }
    AsyncImage(model = request, contentDescription = null, modifier = Modifier.size(18.dp).clip(CircleShape))
}
