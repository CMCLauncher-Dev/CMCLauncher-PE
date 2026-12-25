package com.cmc.launcher.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Display = TextStyle(
    fontWeight = FontWeight.Black,
    fontSize = 36.sp,
    lineHeight = 40.sp,
    letterSpacing = (-0.8).sp
)

private val Headline = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 22.sp,
    lineHeight = 27.sp,
    letterSpacing = (-0.4).sp
)

private val Title = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 15.sp,
    lineHeight = 19.sp,
    letterSpacing = (-0.1).sp
)

private val Body = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.sp
)

private val Label = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 10.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.2.sp
)

private val Micro = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 9.sp,
    lineHeight = 12.sp,
    letterSpacing = 0.4.sp
)

val AppTypography = Typography(
    displayLarge = Display,
    displayMedium = Display.copy(fontSize = 29.sp, lineHeight = 33.sp),
    displaySmall = Headline.copy(fontSize = 25.sp, lineHeight = 30.sp),
    headlineLarge = Headline,
    headlineMedium = Headline.copy(fontSize = 19.sp, lineHeight = 24.sp),
    headlineSmall = Title.copy(fontSize = 17.sp, lineHeight = 22.sp),
    titleLarge = Title.copy(fontSize = 16.sp, lineHeight = 21.sp),
    titleMedium = Title,
    titleSmall = Title.copy(fontSize = 13.sp, lineHeight = 17.sp),
    bodyLarge = Body.copy(fontSize = 13.sp, lineHeight = 18.sp),
    bodyMedium = Body,
    bodySmall = Body.copy(fontSize = 11.sp, lineHeight = 15.sp),
    labelLarge = Label.copy(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = Label,
    labelSmall = Micro
)