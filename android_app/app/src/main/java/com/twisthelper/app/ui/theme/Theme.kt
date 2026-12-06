package com.twisthelper.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val TwistNavyTop = Color(0xFF0B2468)
val TwistNavyMid = Color(0xFF0D152C)
val TwistDarkBg = Color(0xFF0A0B0F)
val TwistCardBg = Color(0xFF15161B)
val TwistTileBg = Color(0xFF1A1C23)
val TwistBlueHex = Color(0xFF1D4ED8)
val TwistGold = Color(0xFFEAB308)
val TwistEmerald = Color(0xFF10B981)
val TwistRose = Color(0xFFF43F5E)

val HexagonShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.5f, 0f)
    lineTo(w * 0.95f, h * 0.25f)
    lineTo(w * 0.95f, h * 0.75f)
    lineTo(w * 0.5f, h)
    lineTo(w * 0.05f, h * 0.75f)
    lineTo(w * 0.05f, h * 0.25f)
    close()
}

private val DarkScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    background = TwistDarkBg,
    surface = TwistCardBg,
    onBackground = Color.White,
    onSurface = Color.White
)

@Composable
fun TwistHelperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}

@Composable
fun TwistCoinBadge(size: Dp = 18.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFFFDE047), Color(0xFFEAB308), Color(0xFFB45309))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "TW",
            color = Color(0xFF451A03),
            fontSize = (size.value * 0.36f).sp,
            fontWeight = FontWeight.Black
        )
    }
}
