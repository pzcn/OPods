/*
Copyright 2021 Google LLC

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

     http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/
package com.prismui.hct

import kotlin.math.abs
import kotlin.math.max

private fun isContent(s: DynamicScheme) = s.variant == Variant.Content
private fun isMonochrome(s: DynamicScheme) = s.variant == Variant.Monochrome

@Suppress("MemberVisibilityCanBePrivate")
object MaterialDynamicColors {
    fun highestSurface(s: DynamicScheme): DynamicColor = if (s.isDark) surfaceBright else surfaceDim

    private fun neutralBg(tone: (DynamicScheme) -> Double) =
        DynamicColor(palette = { it.neutralPalette }, tone = tone, isBackground = true)

    val surface = neutralBg { if (it.isDark) 6.0 else 98.0 }
    val surfaceDim = neutralBg { if (it.isDark) 6.0 else 87.0 }
    val surfaceBright = neutralBg { if (it.isDark) 24.0 else 98.0 }
    val surfaceContainerLowest = neutralBg { if (it.isDark) 4.0 else 100.0 }
    val surfaceContainerLow = neutralBg { if (it.isDark) 10.0 else 96.0 }
    val surfaceContainer = neutralBg { if (it.isDark) 12.0 else 94.0 }
    val surfaceContainerHigh = neutralBg { if (it.isDark) 17.0 else 92.0 }
    val surfaceContainerHighest = neutralBg { if (it.isDark) 22.0 else 90.0 }

    val onSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 90.0 else 10.0 },
        background = ::highestSurface,
        contrast = 7.0,
    )
    val onSurfaceVariant = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 80.0 else 30.0 },
        background = ::highestSurface,
        contrast = 4.5,
    )
    val inverseSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 90.0 else 20.0 },
    )
    val inverseOnSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 20.0 else 95.0 },
        background = { inverseSurface },
        contrast = 7.0,
    )
    val outline = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 60.0 else 50.0 },
        background = ::highestSurface,
        contrast = 3.0,
    )
    val outlineVariant = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 30.0 else 80.0 },
        background = ::highestSurface,
        contrast = 1.0,
    )
    val shadow = DynamicColor(palette = { it.neutralPalette }, tone = { 0.0 })
    val scrim = DynamicColor(palette = { it.neutralPalette }, tone = { 0.0 })

    private fun nearerPair(a: () -> DynamicColor, b: () -> DynamicColor): (DynamicScheme) -> ToneDeltaPair =
        { ToneDeltaPair(a(), b(), 10.0, TonePolarity.Nearer, false) }

    private fun lighterPair(a: () -> DynamicColor, b: () -> DynamicColor): (DynamicScheme) -> ToneDeltaPair =
        { ToneDeltaPair(a(), b(), 10.0, TonePolarity.Lighter, true) }

    val primary: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 100.0 else 0.0) else if (s.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = nearerPair({ primaryContainer }, { primary }),
    )
    val onPrimary = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 10.0 else 90.0) else if (s.isDark) 20.0 else 100.0 },
        background = { primary },
        contrast = 7.0,
    )
    val primaryContainer: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isContent(s) -> s.sourceColorHct.tone
                isMonochrome(s) -> if (s.isDark) 85.0 else 25.0
                else -> if (s.isDark) 30.0 else 90.0
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = nearerPair({ primaryContainer }, { primary }),
    )
    val onPrimaryContainer = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isContent(s) -> DynamicColor.foregroundTone(primaryContainer.tone(s), 4.5)
                isMonochrome(s) -> if (s.isDark) 0.0 else 100.0
                else -> if (s.isDark) 90.0 else 30.0
            }
        },
        background = { primaryContainer },
        contrast = 4.5,
    )
    val inversePrimary = DynamicColor(
        palette = { it.primaryPalette },
        tone = { if (it.isDark) 40.0 else 80.0 },
        background = { inverseSurface },
        contrast = 4.5,
    )
    val secondary: DynamicColor = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = nearerPair({ secondaryContainer }, { secondary }),
    )
    val onSecondary = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 10.0 else 100.0) else if (s.isDark) 20.0 else 100.0 },
        background = { secondary },
        contrast = 7.0,
    )
    val secondaryContainer: DynamicColor = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { s ->
            val initialTone = if (s.isDark) 30.0 else 90.0
            when {
                isMonochrome(s) -> if (s.isDark) 30.0 else 85.0
                !isContent(s) -> initialTone
                else -> findDesiredChromaByTone(
                    s.secondaryPalette.hue, s.secondaryPalette.chroma, initialTone, !s.isDark,
                )
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = nearerPair({ secondaryContainer }, { secondary }),
    )
    val onSecondaryContainer = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 90.0 else 10.0
                !isContent(s) -> if (s.isDark) 90.0 else 30.0
                else -> DynamicColor.foregroundTone(secondaryContainer.tone(s), 4.5)
            }
        },
        background = { secondaryContainer },
        contrast = 4.5,
    )
    val tertiary: DynamicColor = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 90.0 else 25.0) else if (s.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = nearerPair({ tertiaryContainer }, { tertiary }),
    )
    val onTertiary = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 10.0 else 90.0) else if (s.isDark) 20.0 else 100.0 },
        background = { tertiary },
        contrast = 7.0,
    )
    val tertiaryContainer: DynamicColor = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 60.0 else 49.0
                !isContent(s) -> if (s.isDark) 30.0 else 90.0
                else -> fixIfDisliked(s.tertiaryPalette.getHct(s.sourceColorHct.tone)).tone
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = nearerPair({ tertiaryContainer }, { tertiary }),
    )
    val onTertiaryContainer = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 0.0 else 100.0
                !isContent(s) -> if (s.isDark) 90.0 else 30.0
                else -> DynamicColor.foregroundTone(tertiaryContainer.tone(s), 4.5)
            }
        },
        background = { tertiaryContainer },
        contrast = 4.5,
    )
    val error: DynamicColor = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = nearerPair({ errorContainer }, { error }),
    )
    val onError = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 20.0 else 100.0 },
        background = { error },
        contrast = 7.0,
    )
    val errorContainer: DynamicColor = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 30.0 else 90.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = nearerPair({ errorContainer }, { error }),
    )
    val onErrorContainer = DynamicColor(
        palette = { it.errorPalette },
        tone = { s -> if (isMonochrome(s)) (if (s.isDark) 90.0 else 10.0) else if (s.isDark) 90.0 else 30.0 },
        background = { errorContainer },
        contrast = 4.5,
    )

    private fun fixed(
        palette: (DynamicScheme) -> TonalPalette,
        tone: (DynamicScheme) -> Double,
        pair: (DynamicScheme) -> ToneDeltaPair,
    ) = DynamicColor(
        palette = palette,
        tone = tone,
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = pair,
    )

    private fun onFixed(
        palette: (DynamicScheme) -> TonalPalette,
        tone: (DynamicScheme) -> Double,
        bg: () -> DynamicColor,
        bg2: () -> DynamicColor,
        contrast: Double,
    ) = DynamicColor(
        palette = palette,
        tone = tone,
        background = { bg() },
        secondBackground = { bg2() },
        contrast = contrast,
    )

    val primaryFixed: DynamicColor = fixed({ it.primaryPalette }, { if (isMonochrome(it)) 40.0 else 90.0 },
        lighterPair({ primaryFixed }, { primaryFixedDim }))
    val primaryFixedDim: DynamicColor = fixed({ it.primaryPalette }, { if (isMonochrome(it)) 30.0 else 80.0 },
        lighterPair({ primaryFixed }, { primaryFixedDim }))
    val onPrimaryFixed = onFixed({ it.primaryPalette }, { if (isMonochrome(it)) 100.0 else 10.0 },
        { primaryFixedDim }, { primaryFixed }, 7.0)
    val onPrimaryFixedVariant = onFixed({ it.primaryPalette }, { if (isMonochrome(it)) 90.0 else 30.0 },
        { primaryFixedDim }, { primaryFixed }, 4.5)

    val secondaryFixed: DynamicColor = fixed({ it.secondaryPalette }, { if (isMonochrome(it)) 80.0 else 90.0 },
        lighterPair({ secondaryFixed }, { secondaryFixedDim }))
    val secondaryFixedDim: DynamicColor = fixed({ it.secondaryPalette }, { if (isMonochrome(it)) 70.0 else 80.0 },
        lighterPair({ secondaryFixed }, { secondaryFixedDim }))
    val onSecondaryFixed = onFixed({ it.secondaryPalette }, { 10.0 },
        { secondaryFixedDim }, { secondaryFixed }, 7.0)
    val onSecondaryFixedVariant = onFixed({ it.secondaryPalette }, { if (isMonochrome(it)) 25.0 else 30.0 },
        { secondaryFixedDim }, { secondaryFixed }, 4.5)

    val tertiaryFixed: DynamicColor = fixed({ it.tertiaryPalette }, { if (isMonochrome(it)) 40.0 else 90.0 },
        lighterPair({ tertiaryFixed }, { tertiaryFixedDim }))
    val tertiaryFixedDim: DynamicColor = fixed({ it.tertiaryPalette }, { if (isMonochrome(it)) 30.0 else 80.0 },
        lighterPair({ tertiaryFixed }, { tertiaryFixedDim }))
    val onTertiaryFixed = onFixed({ it.tertiaryPalette }, { if (isMonochrome(it)) 100.0 else 10.0 },
        { tertiaryFixedDim }, { tertiaryFixed }, 7.0)
    val onTertiaryFixedVariant = onFixed({ it.tertiaryPalette }, { if (isMonochrome(it)) 90.0 else 30.0 },
        { tertiaryFixedDim }, { tertiaryFixed }, 4.5)

    private fun findDesiredChromaByTone(hue: Double, chroma: Double, tone: Double, byDecreasingTone: Boolean): Double {
        var answer = tone
        var closestToChroma = Hct.from(hue, chroma, tone)
        if (closestToChroma.chroma < chroma) {
            var chromaPeak = closestToChroma.chroma
            while (closestToChroma.chroma < chroma) {
                answer += if (byDecreasingTone) -1.0 else 1.0
                val potentialSolution = Hct.from(hue, chroma, answer)
                if (chromaPeak > potentialSolution.chroma) break
                if (abs(potentialSolution.chroma - chroma) < 0.4) break
                val potentialDelta = abs(potentialSolution.chroma - chroma)
                val currentDelta = abs(closestToChroma.chroma - chroma)
                if (potentialDelta < currentDelta) closestToChroma = potentialSolution
                chromaPeak = max(chromaPeak, potentialSolution.chroma)
            }
        }
        return answer
    }
}
