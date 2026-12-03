package com.luminesway.infinityclinic.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import demo1.app.shared.generated.resources.Res
import demo1.app.shared.generated.resources.ic_logo
import org.jetbrains.compose.resources.painterResource

/** Infinity Clinic logo (brand/logo.svg). Public so the desktop app can use it as its window icon. */
@Composable
fun logoPainter(): Painter = painterResource(Res.drawable.ic_logo)
