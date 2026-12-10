package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Initials in a filled circle (or [shape]): the stand-in for a photo or logo next to a name.
 *
 * Use it for patients (`primaryContainer` in lists, `primary` on the open patient's [PatientBand]), people without a
 * photo (neutral `surfaceContainerHigh`, so the clinic stays the only colored mark) and a clinic without a logo
 * (`primary` rounded square). Decorative: the name is always next to it, so it says nothing to screen readers.
 *
 * The text is sized from [size], not from the font scale: at 200% text the letters would spill out of the circle, and
 * the readable name beside it already grows. Blank [initials] draw «?».
 *
 * @param initials one to three letters, already picked (R-08: a catastrophic patient's are «#», never the name's).
 * @param size the circle's diameter.
 * @param containerColor the fill; [contentColor] defaults to its matching «on» color.
 */
@Composable
fun InitialsAvatar(
    initials: String,
    size: Dp,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = contentColorFor(containerColor),
    shape: Shape = CircleShape,
) {
    val fontScale = LocalDensity.current.fontScale
    Box(modifier.size(size).background(containerColor, shape), contentAlignment = Alignment.Center) {
        Text(
            initials.ifBlank { "?" },
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            fontSize = (size.value * 0.38f / fontScale).sp,
            maxLines = 1,
        )
    }
}

@Preview
@Composable
private fun InitialsAvatarPreview() {
    MaterialTheme {
        Row {
            InitialsAvatar("LM", 32.dp)
            InitialsAvatar("AP", 40.dp, containerColor = MaterialTheme.colorScheme.primary)
            InitialsAvatar("JC", 32.dp, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        }
    }
}
