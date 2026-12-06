package com.recthor.torchplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.recthor.torchplayer.R
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TorchColors
import java.util.Locale

/** Deterministic, pleasant gradient so items without artwork still look intentional. */
fun placeholderBrush(seed: String): Brush {
    val palette = listOf(
        Color(0xFF3A2D8C) to Color(0xFF1B1640),
        Color(0xFF6B1F44) to Color(0xFF26101E),
        Color(0xFF1F4E6B) to Color(0xFF0E1C2A),
        Color(0xFF4A3B12) to Color(0xFF1F190A),
        Color(0xFF1E5A45) to Color(0xFF0B2219),
        Color(0xFF5A2A6E) to Color(0xFF1E0F26),
    )
    val (top, bottom) = palette[(seed.hashCode() and Int.MAX_VALUE) % palette.size]
    return Brush.linearGradient(listOf(top, bottom))
}

private fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.take(1) }.uppercase(Locale.forLanguageTag("tr-TR")).ifEmpty { "?" }

/** Artwork with a branded fallback; fills the given modifier's bounds. */
@Composable
fun Artwork(
    imageUrl: String?,
    title: String,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    shape: RoundedCornerShape = RoundedCornerShape(AppDimensions.cardRadius),
) {
    Box(
        modifier.clip(shape).background(placeholderBrush(title)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials(title),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White.copy(alpha = 0.85f),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = stringResource(R.string.content_image, title),
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        }
    }
}

/** Channel logos are usually transparent PNGs; show them on a soft tile, never cropped. */
@Composable
fun ChannelLogo(imageUrl: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl.isNullOrBlank()) {
            Box(Modifier.fillMaxSize().background(placeholderBrush(name)), contentAlignment = Alignment.Center) {
                Text(
                    initials(name),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = stringResource(R.string.channel_logo, name),
                modifier = Modifier.fillMaxSize().padding(size / 10),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
fun RatingBadge(rating: Double, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.62f),
        contentColor = Color.White,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = TorchColors.Gold, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
            Text(String.format(Locale.US, "%.1f", rating), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = TorchColors.LiveRed,
        contentColor = Color.White,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.live_badge), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Thin progress bar drawn over the bottom edge of artwork. */
@Composable
fun BoxScope.ArtworkProgress(progress: Float) {
    Box(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .height(4.dp)
            .background(Color.Black.copy(alpha = 0.55f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/**
 * Portrait poster for movies, series and continue-watching items.
 * [overlay] draws on top of the artwork (e.g. a favorite button on phones).
 */
@Composable
fun PosterCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    rating: Double? = null,
    progress: Float? = null,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    Column(modifier.tvFocusVisual().clip(RoundedCornerShape(AppDimensions.cardRadius)).clickable(onClick = onClick)) {
        Box {
            Artwork(imageUrl, title, Modifier.fillMaxWidth().aspectRatio(0.68f))
            rating?.takeIf { it > 0.0 && it.isFinite() }?.let {
                RatingBadge(it, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            progress?.let { ArtworkProgress(it) }
            overlay?.invoke(this)
        }
        Text(
            title,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
        subtitle?.let {
            Text(
                it,
                modifier = Modifier.padding(horizontal = 2.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Landscape channel tile for horizontal rails: big logo on a soft panel, name underneath. */
@Composable
fun ChannelTile(
    name: String,
    logoUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    Column(modifier.tvFocusVisual().clip(RoundedCornerShape(AppDimensions.cardRadius)).clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(AppDimensions.cardRadius))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerHighest,
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (logoUrl.isNullOrBlank()) {
                Box(Modifier.fillMaxSize().background(placeholderBrush(name)), contentAlignment = Alignment.Center) {
                    Text(
                        initials(name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                AsyncImage(
                    model = logoUrl,
                    contentDescription = stringResource(R.string.channel_logo, name),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            LiveBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
            overlay?.invoke(this)
        }
        Text(
            name,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

/** Section title with a small accent bar and an optional "see all" action. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(width = 4.dp, height = 20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(TorchColors.Violet, TorchColors.Pink))),
        )
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.tvFocusVisual()) {
                Text(actionLabel)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Small round translucent button used over artwork (favorite, remove). */
@Composable
fun OverlayIconSurface(content: @Composable () -> Unit) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.55f),
        contentColor = Color.White,
    ) { Box(Modifier.padding(6.dp)) { content() } }
}
