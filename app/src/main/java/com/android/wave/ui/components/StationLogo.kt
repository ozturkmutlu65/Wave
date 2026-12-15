package com.android.wave.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.android.wave.data.formatFrequency
import java.util.Locale

/**
 * The station's logo, or its initials (or frequency) on a color of its own.
 */
@Composable
fun StationLogo(
    name: String,
    frequency: Int,
    logo: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(size * 0.24f)
    var failed by remember(logo) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(placeholderColor(name, frequency)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials(name, frequency),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.3f).sp,
            maxLines = 1,
        )
        if (logo != null && !failed) {
            AsyncImage(
                model = logo,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier
                    .size(size)
                    .background(Color.White)
                    .clip(shape),
            )
        }
    }
}

private fun initials(name: String, frequency: Int): String {
    val words = name.split(' ', '-', '_').filter { word -> word.any { it.isLetterOrDigit() } }
    return when {
        words.isEmpty() -> formatFrequency(frequency)
        words.size == 1 -> words[0].take(2)
        else -> "${words[0].first()}${words[1].first()}"
    }.uppercase(Locale.ROOT)
}

@Composable
private fun placeholderColor(name: String, frequency: Int): Color {
    val palette = listOf(
        Color(0xFF00838F), Color(0xFF6A1B9A), Color(0xFFAD1457), Color(0xFF2E7D32),
        Color(0xFFEF6C00), Color(0xFF1565C0), Color(0xFF4E342E), Color(0xFF283593),
    )
    val key = name.ifEmpty { frequency.toString() }.hashCode()
    return palette[Math.floorMod(key, palette.size)].copy(
        alpha = if (MaterialTheme.colorScheme.surface.luminanceIsDark()) 0.9f else 1f,
    )
}

private fun Color.luminanceIsDark() = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.5f

/** Spacing helper so screens share sizes */
val LogoSmall = 48.dp
