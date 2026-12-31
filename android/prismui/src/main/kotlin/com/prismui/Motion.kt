package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf

/** Flutter's MediaQuery.disableAnimations, set by the app from the system. */
val LocalDisableAnimations = compositionLocalOf { false }

/** Flutter's `context.motionDuration`: none when animations are off. */
@Composable
@ReadOnlyComposable
fun motionDuration(millis: Long): Long = if (LocalDisableAnimations.current) 0L else millis

/** True below a scroll view that can scroll, where a press holds back its highlight. */
val LocalInScrollView = compositionLocalOf { false }
