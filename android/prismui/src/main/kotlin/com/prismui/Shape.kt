package com.prismui

import com.prismui.foundation.BorderSide
import com.prismui.foundation.CircleBorder
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.RoundedSuperellipseBorder

object AppCorner {
    const val none = 0f
    const val xs = 4f
    const val sm = 8f
    const val md = 16f
    const val lg = 20f
    const val xl = 24f
    const val xxl = 28f

    /** An inset grouped list's section, as iOS 27 rounds it. */
    const val listGroup = 26f

    /** UIAlertController's corner on iOS 27, rounder than a sheet's. */
    const val alert = 34f
    const val full = 1000f

    fun fit(shortestSide: Float): Float {
        val limit = shortestSide / 3
        return when {
            limit >= xxl -> xxl
            limit >= xl -> xl
            limit >= lg -> lg
            limit >= md -> md
            limit >= sm -> sm
            limit >= xs -> xs
            else -> none
        }
    }
}

object AppRadius {
    val none = CornerRadii.ZERO
    val xs = CornerRadii.all(AppCorner.xs)
    val sm = CornerRadii.all(AppCorner.sm)
    val md = CornerRadii.all(AppCorner.md)
    val lg = CornerRadii.all(AppCorner.lg)
    val xl = CornerRadii.all(AppCorner.xl)
    val xxl = CornerRadii.all(AppCorner.xxl)
    val full = CornerRadii.all(AppCorner.full)

    fun all(corner: Float) = CornerRadii.all(corner)
    fun top(corner: Float) = CornerRadii.vertical(top = corner)
    fun vertical(top: Float = AppCorner.none, bottom: Float = AppCorner.none) = CornerRadii.vertical(top, bottom)
}

object AppShape {
    val none = RoundedSuperellipseBorder()
    val xs = RoundedSuperellipseBorder(AppRadius.xs)
    val sm = RoundedSuperellipseBorder(AppRadius.sm)
    val md = RoundedSuperellipseBorder(AppRadius.md)
    val lg = RoundedSuperellipseBorder(AppRadius.lg)
    val xl = RoundedSuperellipseBorder(AppRadius.xl)
    val xxl = RoundedSuperellipseBorder(AppRadius.xxl)
    val full = RoundedSuperellipseBorder(AppRadius.full)
    val circle = CircleBorder()

    /** AppInputBorder: a superellipse with a side, md by default. */
    fun input(side: BorderSide = BorderSide(), radii: CornerRadii = AppRadius.md) =
        RoundedSuperellipseBorder(radii, side)

    fun all(corner: Float) = RoundedSuperellipseBorder(AppRadius.all(corner))
    fun top(corner: Float) = RoundedSuperellipseBorder(AppRadius.top(corner))
    fun vertical(top: Float = AppCorner.none, bottom: Float = AppCorner.none) =
        RoundedSuperellipseBorder(AppRadius.vertical(top, bottom))
    fun of(radii: CornerRadii) = RoundedSuperellipseBorder(radii)
}
