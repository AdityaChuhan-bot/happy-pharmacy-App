package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalKhataColors
import com.example.ui.theme.resolveColorScheme
import com.example.ui.theme.resolveSemanticColors

/**
 * Reusable fintech Theme Customization card offering live Color Palette selection
 * (Navy & Platinum / Midnight Emerald) and Appearance mode selection (Light / Dark / System).
 * Updates the entire app immediately without restarting.
 */
@Composable
fun ThemeCustomizationCard(
    colorPalette: AppColorPalette,
    themeMode: AppThemeMode,
    isDarkTheme: Boolean,
    onSelectColorPalette: (AppColorPalette) -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val khata = LocalKhataColors.current

    KhataCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.theme_appearance_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${colorPalette.displayName}  •  " + when (themeMode) {
                        AppThemeMode.LIGHT -> "Light"
                        AppThemeMode.DARK -> "Dark"
                        AppThemeMode.SYSTEM -> "System (${if (isDarkTheme) "Dark" else "Light"})"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.theme_palette_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppColorPalette.entries.forEach { palette ->
                PalettePreviewOption(
                    palette = palette,
                    previewDark = isDarkTheme,
                    selected = colorPalette == palette,
                    onClick = { onSelectColorPalette(palette) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("palette_option_${palette.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.theme_appearance_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
            )
            FilterChip(
                selected = themeMode == AppThemeMode.LIGHT,
                onClick = { onSelectThemeMode(AppThemeMode.LIGHT) },
                label = { Text(stringResource(R.string.theme_mode_light), maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = themeMode == AppThemeMode.LIGHT,
                    borderColor = khata.hairline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("theme_chip_light")
            )
            FilterChip(
                selected = themeMode == AppThemeMode.DARK,
                onClick = { onSelectThemeMode(AppThemeMode.DARK) },
                label = { Text(stringResource(R.string.theme_mode_dark), maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.DarkMode,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = themeMode == AppThemeMode.DARK,
                    borderColor = khata.hairline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("theme_chip_dark")
            )
            FilterChip(
                selected = themeMode == AppThemeMode.SYSTEM,
                onClick = { onSelectThemeMode(AppThemeMode.SYSTEM) },
                label = { Text(stringResource(R.string.theme_mode_system), maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.BrightnessAuto,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = themeMode == AppThemeMode.SYSTEM,
                    borderColor = khata.hairline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("theme_chip_system")
            )
        }
    }
}

@Composable
private fun PalettePreviewOption(
    palette: AppColorPalette,
    previewDark: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val previewScheme = resolveColorScheme(palette, previewDark)
    val previewSemantics = resolveSemanticColors(palette, previewDark)
    val activeBorder = if (selected) MaterialTheme.colorScheme.primary else LocalKhataColors.current.hairline
    val borderWidth = if (selected) 2.dp else 1.dp
    val shape = RoundedCornerShape(14.dp)

    Surface(
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize(),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(borderWidth, activeBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live 4-swatch preview bar (Primary, Secondary, Accent, Surface)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(
                        previewScheme.primary,
                        previewScheme.secondary,
                        previewSemantics.accent,
                        previewScheme.background
                    ).forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(0.75.dp, previewSemantics.hairline, CircleShape)
                        )
                    }
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected palette",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = palette.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = palette.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
