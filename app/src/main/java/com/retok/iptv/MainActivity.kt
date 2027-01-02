package com.retok.iptv

import android.os.Bundle
import android.content.Context
import android.util.Base64
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.yield

private val Background = Color(0xFF050914)
private val Accent = Color(0xFF39D98A)

internal data class Channel(val name: String, val url: String, val logoUrl: String?)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val channels = loadChannels()
        val logoLoader = ImageLoader.Builder(this).components { add(SvgDecoder.Factory()) }.diskCache { DiskCache.Builder().directory(cacheDir.resolve("channel_logos")).maxSizeBytes(48L * 1024L * 1024L).build() }.build()
        setContent { TvOnlineApp(channels, logoLoader, applicationContext) }
    }

    private fun loadChannels(): List<Channel> {
        return try {
            val encoded = assets.open("ListaCanales.m3u.b64").bufferedReader().use { it.readText() }
            val playlist = String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
            val result = mutableListOf<Channel>()
            var pendingName: String? = null
            var pendingLogo: String? = null
            playlist.lineSequence().forEach { raw ->
                val line = raw.trim()
                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        pendingName = line.substringAfterLast(',').trim().ifBlank { "Canal" }
                        val logoMatch = Regex("""(?:^|\\s)tvg-logo\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s]+))""", RegexOption.IGNORE_CASE).find(line)
                        pendingLogo = logoMatch?.let { match -> match.groupValues.drop(1).firstOrNull { value -> value.isNotBlank() } }
                            ?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    }
                    line.isNotBlank() && !line.startsWith("#") -> {
                        result += Channel(pendingName ?: "Canal ${result.size + 1}", line, pendingLogo)
                        pendingName = null
                        pendingLogo = null
                    }
                }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }
}

@Composable
private fun TvOnlineApp(channels: List<Channel>, logoLoader: ImageLoader, appContext: Context) {
    var screen by remember { mutableStateOf("home") }
    var selectedMenu by remember { mutableIntStateOf(0) }
    var selectedChannel by remember { mutableIntStateOf(0) }
    val menuFocusers = remember { List(3) { FocusRequester() } }

    BackHandler(enabled = screen != "home") { screen = if (screen == "player") "channels" else "home" }
    LaunchedEffect(channels) {
        val logos = channels.mapNotNull { it.logoUrl }.distinct()
        withContext(Dispatchers.IO) { coroutineScope { logos.chunked(4).forEach { batch -> coroutineScope { batch.map { url -> async { val request = ImageRequest.Builder(appContext).data(url).size(128).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.ENABLED).build(); runCatching { logoLoader.execute(request) } } }.awaitAll() } } } }
    }

    LaunchedEffect(screen) {
        if (screen == "home") {
            yield()
            menuFocusers[0].requestFocus()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent,
        background = Background,
        surface = Color(0xFF141D28)
    )) {
        Box(Modifier.fillMaxSize()) {
            CosmicBackground()
            if (screen == "home") {
                HomeScreen(
                    selectedIndex = selectedMenu,
                    focusers = menuFocusers,
                    onSelected = { selectedMenu = it },
                    onOpen = { index -> if (index == 0) screen = "channels" }
                )
            } else if (screen == "channels") {
                ChannelScreen(
                    channels = channels,
                    logoLoader = logoLoader,
                    appContext = appContext,
                    selectedIndex = selectedChannel,
                    onSelected = { selectedChannel = it },
                    onPlay = { selectedChannel = it; screen = "player" },
                    onBack = { screen = "home" }
                )
            } else {
                IjkChannelPlayer(
                    channel = channels.getOrNull(selectedChannel),
                    onBack = { screen = "channels" }
                )
            }
        }
    }
}

@Composable
private fun CosmicBackground() {
    val transition = rememberInfiniteTransition(label = "cosmic")
    val drift by transition.animateFloat(
        initialValue = -0.08f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "nebulaDrift"
    )
    val twinkle by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "starTwinkle"
    )
    Box(Modifier.fillMaxSize().background(
        Brush.linearGradient(
            listOf(Color(0xFF050713), Color(0xFF10123A), Color(0xFF07182A), Color(0xFF030711))
        )
    )) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF5736A5).copy(alpha = 0.27f), Color.Transparent),
                    center = Offset(size.width * (0.28f + drift), size.height * 0.34f),
                    radius = size.maxDimension * 0.62f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF087E91).copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(size.width * (0.82f - drift), size.height * 0.78f),
                    radius = size.maxDimension * 0.58f
                )
            )
            for (i in 0 until 105) {
                val x = ((i * 73L % 997L).toFloat() / 997f) * size.width
                val y = ((i * 137L % 991L).toFloat() / 991f) * size.height
                val radius = if (i % 9 == 0) 2.0f else 0.8f
                val alpha = if (i % 4 == 0) twinkle else 0.45f
                drawCircle(Color(0xFFDCEBFF).copy(alpha = alpha), radius, Offset(x, y))
            }
        }
    }
}

@Composable
private fun HomeScreen(
    selectedIndex: Int,
    focusers: List<FocusRequester>,
    onSelected: (Int) -> Unit,
    onOpen: (Int) -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> {
                    val next = (selectedIndex - 1).coerceAtLeast(0)
                    onSelected(next); focusers[next].requestFocus(); true
                }
                Key.DirectionRight -> {
                    val next = (selectedIndex + 1).coerceAtMost(2)
                    onSelected(next); focusers[next].requestFocus(); true
                }
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                    onOpen(selectedIndex); true
                }
                Key.DirectionUp, Key.DirectionDown -> true
                else -> false
            }
        }.padding(horizontal = 56.dp, vertical = 38.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text("IPTV", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
            Spacer(Modifier.height(12.dp))
            Text("TV en Línea", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Tu entretenimiento, en un solo lugar.", color = Color(0xFFB4BED0), fontSize = 16.sp)
            Spacer(Modifier.height(38.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                MenuCard("TV en vivo", "Canales en directo", { Icon(Icons.Filled.LiveTv, null) },
                    selectedIndex == 0, focusers[0], { onSelected(0) }, { onOpen(0) }, Modifier.weight(1f))
                MenuCard("Películas", "Cine a tu manera", { Icon(Icons.Filled.Movie, null) },
                    selectedIndex == 1, focusers[1], { onSelected(1) }, { onOpen(1) }, Modifier.weight(1f))
                MenuCard("Series", "Tus series favoritas", { Icon(Icons.Filled.Tv, null) },
                    selectedIndex == 2, focusers[2], { onSelected(2) }, { onOpen(2) }, Modifier.weight(1f))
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
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier.height(210.dp).focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(shape)
            .background(if (focused) Brush.linearGradient(listOf(Color(0xFF203D48), Color(0xFF28234B)))
                else Brush.linearGradient(listOf(Color(0xCC172331), Color(0xCC111A25))))
            .border(if (focused) 3.dp else 1.dp, if (focused) Accent else Color(0xFF46506B), shape)
            .clickable { onFocused(); onOpen() }
            .padding(24.dp).focusable(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(17.dp))
            .background(if (focused) Accent.copy(alpha = 0.16f) else Color(0xFF253443)),
            contentAlignment = Alignment.Center) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides if (focused) Accent else Color(0xFFB8C5D2)
            ) { icon() }
        }
        Column {
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(subtitle, color = Color(0xFFB4BED0), fontSize = 13.sp)
        }
    }
}

@Composable
private fun ChannelScreen(
    channels: List<Channel>,
    logoLoader: ImageLoader,
    appContext: Context,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    onBack: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (maxWidth < 600.dp) 2 else 4
        val gridState = rememberLazyGridState()
        val channelFocusers = remember(channels.size) { List(channels.size) { FocusRequester() } }
        LaunchedEffect(selectedIndex) {
            if (channels.isNotEmpty()) {
                val target = selectedIndex.coerceIn(0, channels.lastIndex)
                gridState.animateScrollToItem(target)
                yield()
                runCatching { channelFocusers[target].requestFocus() }
            }
        }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.Back, Key.Escape -> { onBack(); true }
                Key.DirectionLeft -> { onSelected((selectedIndex - 1).coerceAtLeast(0)); true }
                Key.DirectionRight -> { onSelected((selectedIndex + 1).coerceAtMost((channels.size - 1).coerceAtLeast(0))); true }
                Key.DirectionUp -> { onSelected((selectedIndex - columns).coerceAtLeast(0)); true }
                Key.DirectionDown -> { onSelected((selectedIndex + columns).coerceAtMost((channels.size - 1).coerceAtLeast(0))); true }
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> { if (channels.isNotEmpty()) onPlay(selectedIndex); true }
                else -> false
            }
        }.padding(horizontal = 34.dp, vertical = 24.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("TV EN VIVO", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Text("Canales", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                        Text("${channels.size} canales disponibles", color = Color(0xFFB4BED0), fontSize = 14.sp)
                    }
                    Text("VOLVER  ‹", color = Color.White, fontSize = 14.sp, modifier = Modifier
                        .clip(RoundedCornerShape(12.dp)).background(Color(0x55212C48))
                        .clickable { onBack() }.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.height(20.dp))
                if (channels.isEmpty()) {
                    Text("No se pudo cargar la lista de canales.", color = Color.White)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(channels) { index, channel ->
                            ChannelCard(channel, logoLoader, appContext, index == selectedIndex, channelFocusers[index]) { onPlay(index) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, logoLoader: ImageLoader, appContext: Context, selected: Boolean, focusRequester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier.fillMaxWidth().height(82.dp).focusRequester(focusRequester).clip(shape)
            .background(if (selected) Color(0xFF193B3C) else Color(0xCC151E30))
            .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Color(0xFF39445C), shape)
            .clickable { onClick() }.focusable().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp))
            .background(Color(0xFF263B55)), contentAlignment = Alignment.Center) {
            if (channel.logoUrl != null) AsyncImage(model = ImageRequest.Builder(appContext).data(channel.logoUrl).size(128).crossfade(false).diskCachePolicy(CachePolicy.ENABLED).build(), imageLoader = logoLoader, contentDescription = channel.name, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Filled.Wifi, contentDescription = null, tint = if (selected) Accent else Color(0xFF9EACC5))
        }
        Spacer(Modifier.size(12.dp))
        Text(channel.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
