package com.retok.iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF080D14)
private val Accent = Color(0xFF39D98A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TvOnlineMenu() }
    }
}

@Composable
private fun TvOnlineMenu() {
    val focusers = remember { List(3) { FocusRequester() } }
    var selectedIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        focusers.first().requestFocus()
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent,
        background = Background,
        surface = Color(0xFF141D28)
    )) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF101B27), Background, Color(0xFF070A10))
                    )
                )
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> {
                            val next = (selectedIndex - 1).coerceAtLeast(0)
                            if (next != selectedIndex) {
                                selectedIndex = next
                                focusers[next].requestFocus()
                            }
                            true
                        }
                        Key.DirectionRight -> {
                            val next = (selectedIndex + 1).coerceAtMost(2)
                            if (next != selectedIndex) {
                                selectedIndex = next
                                focusers[next].requestFocus()
                            }
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown,
                        Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> true
                        else -> false
                    }
                }
                .padding(horizontal = 56.dp, vertical = 38.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "IPTV",
                    color = Accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "TV en Línea",
                    color = Color.White,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tu entretenimiento, en un solo lugar.",
                    color = Color(0xFF9AA8B7),
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(38.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    MenuCard(
                        title = "TV en vivo",
                        subtitle = "Canales en directo",
                        icon = { Icon(Icons.Filled.LiveTv, contentDescription = null) },
                        focused = selectedIndex == 0,
                        focusRequester = focusers[0],
                        onFocused = { selectedIndex = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    MenuCard(
                        title = "Películas",
                        subtitle = "Cine a tu manera",
                        icon = { Icon(Icons.Filled.Movie, contentDescription = null) },
                        focused = selectedIndex == 1,
                        focusRequester = focusers[1],
                        onFocused = { selectedIndex = 1 },
                        modifier = Modifier.weight(1f)
                    )
                    MenuCard(
                        title = "Series",
                        subtitle = "Tus series favoritas",
                        icon = { Icon(Icons.Filled.Tv, contentDescription = null) },
                        focused = selectedIndex == 2,
                        focusRequester = focusers[2],
                        onFocused = { selectedIndex = 2 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    focused: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .height(210.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(shape)
            .background(
                if (focused) Brush.linearGradient(
                    listOf(Color(0xFF1D3B36), Color(0xFF142A2B), Color(0xFF172331))
                ) else Brush.linearGradient(
                    listOf(Color(0xFF172331), Color(0xFF111A25))
                )
            )
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Accent else Color(0xFF293746),
                shape = shape
            )
            .clickable { onFocused() }
            .padding(24.dp)
            .focusable(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(if (focused) Accent.copy(alpha = 0.16f) else Color(0xFF253443)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides if (focused) Accent else Color(0xFFB8C5D2)
            ) {
                icon()
            }
        }
        Column {
            Text(
                text = title,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = subtitle,
                color = Color(0xFF9AA8B7),
                fontSize = 13.sp
            )
        }
    }
}
