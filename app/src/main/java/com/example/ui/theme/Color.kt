package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Warm Editorial Emerald — Light Palette
val EmeraldPrimary = Color(0xFF0E5E54)
val EmeraldOnPrimary = Color(0xFFFAF6F0)
val EmeraldPrimaryContainer = Color(0xFFD6EAE5)
val EmeraldOnPrimaryContainer = Color(0xFF073B35)

val AmberSecondary = Color(0xFFC88A3B)
val AmberOnSecondary = Color(0xFFFFFFFF)
val AmberSecondaryContainer = Color(0xFFF6E6CD)
val AmberOnSecondaryContainer = Color(0xFF4B2E08)

val SageTertiary = Color(0xFF2A8C82)
val SageOnTertiary = Color(0xFFFFFFFF)
val SageTertiaryContainer = Color(0xFFD1ECE8)
val SageOnTertiaryContainer = Color(0xFF093B36)

val WarmCanvas = Color(0xFFF7F4EE)
val WarmSurface = Color(0xFFFFFFFF)
val WarmSurfaceVariant = Color(0xFFEDE8DF)
val WarmSurfaceContainerLow = Color(0xFFFBF9F5)
val WarmSurfaceContainerHigh = Color(0xFFEAE3D8)
val WarmOutline = Color(0xFFCAC2B4)
val WarmOutlineVariant = Color(0xFFE3DDD1)
val DeepForestText = Color(0xFF172220)
val MutedSageText = Color(0xFF566662)

val SoftError = Color(0xFFB43E3A)
val OnSoftError = Color(0xFFFFFFFF)
val SoftErrorContainer = Color(0xFFF9DDDC)
val OnSoftErrorContainer = Color(0xFF410E0D)

// Warm Editorial Emerald — Dark Palette
val DarkEmeraldPrimary = Color(0xFF5AC2B3)
val DarkEmeraldOnPrimary = Color(0xFF05352F)
val DarkEmeraldPrimaryContainer = Color(0xFF135B52)
val DarkEmeraldOnPrimaryContainer = Color(0xFFCFECE7)

val DarkAmberSecondary = Color(0xFFE8B86D)
val DarkAmberOnSecondary = Color(0xFF432806)
val DarkAmberSecondaryContainer = Color(0xFF5E3C10)
val DarkAmberOnSecondaryContainer = Color(0xFFFCE4C0)

val DarkSageTertiary = Color(0xFF7FD1C6)
val DarkSageOnTertiary = Color(0xFF063732)
val DarkSageTertiaryContainer = Color(0xFF1B4F49)
val DarkSageOnTertiaryContainer = Color(0xFFC6EFE9)

val ObsidianCanvas = Color(0xFF0E1615)
val ObsidianSurface = Color(0xFF162220)
val ObsidianSurfaceVariant = Color(0xFF21312E)
val ObsidianSurfaceContainerLow = Color(0xFF121C1A)
val ObsidianSurfaceContainerHigh = Color(0xFF273936)
val ObsidianOutline = Color(0xFF485A56)
val ObsidianOutlineVariant = Color(0xFF2C3E3B)
val IvoryText = Color(0xFFF0EDE6)
val MutedMintText = Color(0xFF9EB3AE)

val DarkError = Color(0xFFF2B8B5)
val DarkOnError = Color(0xFF601410)
val DarkErrorContainer = Color(0xFF8C1D18)
val DarkOnErrorContainer = Color(0xFFF9DEDC)

// Status & Semantic Colors
val StatusOnlineGreen = Color(0xFF2EA972)
val StatusAwayAmber = Color(0xFFD99438)
val StatusOfflineGray = Color(0xFF8A9491)

// Deterministic Avatar Palette (8 refined muted earth & jewel tones)
val AvatarColors = listOf(
    Color(0xFF0E5E54), // Deep Emerald
    Color(0xFFC27A3A), // Warm Terracotta Gold
    Color(0xFF3E6B89), // Slate Cerulean
    Color(0xFF8C4A56), // Dusty Plum
    Color(0xFF4F7A5B), // Forest Moss
    Color(0xFF7B604A), // Roasted Walnut
    Color(0xFF556080), // Twilight Indigo
    Color(0xFF2E7D78)  // Seafoam Teal
)

fun avatarColorForIndex(index: Int): Color {
    val safeIndex = ((index % AvatarColors.size) + AvatarColors.size) % AvatarColors.size
    return AvatarColors[safeIndex]
}
