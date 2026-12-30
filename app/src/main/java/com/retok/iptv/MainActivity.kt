package com.retok.iptv

import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Channel(
    val name: String,
    val url: String,
    val group: String = "General"
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { IpTvApp() }
    }
}

@Composable
private fun IpTvApp() {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var selected by remember { mutableStateOf<Channel?>(null) }
    var search by remember { mutableStateOf("") }
    var searchEditing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val firstChannelFocus = remember { FocusRequester() }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        val raw = withContext(Dispatchers.IO) {
            runCatching {
                val encoded = context.assets.open("ListaCanales.m3u.b64").bufferedReader().use { it.readText() }
                Base64.decode(encoded, Base64.DEFAULT).toString(Charsets.UTF_8)
            }.getOrElse {
                Log.e("IpTV", "No se pudo leer la lista de canales incluida", it)
                ""
            }
        }
        channels = withContext(Dispatchers.Default) { parseM3u(raw) }
        loading = false
    }

    BackHandler(enabled = selected != null) { selected = null }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF39D98A),
        secondary = Color(0xFF65D6AD),
        background = Color(0xFF090D12),
        surface = Color(0xFF121922)
    )) {
        if (selected != null) {
            FullscreenPlayer(
                channel = selected!!,
                channelList = channels,
                onChannelSelected = { selected = it },
                onBack = { selected = null }
            )
        } else {
            Column(
                Modifier.fillMaxSize().background(Color(0xFF090D12))
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.LiveTv,
                        contentDescription = null,
                        tint = Color(0xFF39D98A),
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("TV en vivo", color = Color.White, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (loading) "Cargando canales…" else "${channels.size} canales establecidos",
                            color = Color(0xFF9AA8B7), style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
                            ) {
                                searchEditing = true
                                keyboardController?.show()
                                true
                            } else false
                        },
                    readOnly = !searchEditing,
                    singleLine = true,
                    label = { Text("Buscar canal") }
                )
                Spacer(Modifier.height(12.dp))
                val visible = remember(channels, search) {
                    if (search.isBlank()) channels
                    else channels.filter { it.name.contains(search, true) || it.group.contains(search, true) }
                }
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFF39D98A))
                    }
                    visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (channels.isEmpty()) "No se encontró la lista de canales incluida."
                            else "No hay resultados.",
                            color = Color(0xFF9AA8B7)
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(visible, key = { it.url }) { channel ->
                            ChannelRow(
                                channel = channel,
                                focusRequester = if (channel.url == visible.firstOrNull()?.url) firstChannelFocus else null
                            ) { selected = channel }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    channel: Channel,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Card(
        modifier = Modifier.fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .border(
                if (focused) 2.dp else 0.dp,
                if (focused) Color(0xFF39D98A) else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF17212C)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(54.dp).background(Color(0xFF263442), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.LiveTv, contentDescription = null,
                    tint = Color(0xFF39D98A), modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(channel.group, color = Color(0xFF9AA8B7), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Filled.PlayArrow, contentDescription = "Reproducir",
                tint = Color(0xFF39D98A))
        }
    }
}

@Composable
private fun FullscreenPlayer(
    channel: Channel,
    channelList: List<Channel>,
    onChannelSelected: (Channel) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? ComponentActivity
    val player = remember {
        IjkMediaPlayer().apply {
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 0L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 2_000_000L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 2_000_000L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", 15_000_000L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 1L)
            setScreenOnWhilePlaying(true)
        }
    }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var currentTime by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsEpoch by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var prepared by remember { mutableStateOf(false) }

    fun revealControls() {
        controlsVisible = true
        controlsEpoch++
    }

    LaunchedEffect(controlsVisible, controlsEpoch) {
        if (controlsVisible) {
            kotlinx.coroutines.delay(2000)
            controlsVisible = false
        }
    }

    DisposableEffect(view, activity) {
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, view)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            if (window != null) {
                WindowInsetsControllerCompat(window, view).show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
        }
    }
    DisposableEffect(player) {
        player.setOnPreparedListener {
            prepared = true
            buffering = false
            errorMessage = null
            runCatching { player.start() }.onFailure {
                errorMessage = it.message ?: "No se pudo iniciar el vídeo"
                Log.e("IpTV-IJK", "start() falló", it)
            }
        }
        player.setOnInfoListener { _, what, _ ->
            when (what) {
                IjkMediaPlayer.MEDIA_INFO_BUFFERING_START -> buffering = true
                IjkMediaPlayer.MEDIA_INFO_BUFFERING_END, IjkMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> buffering = false
            }
            true
        }
        player.setOnErrorListener { _, what, extra ->
            buffering = false
            errorMessage = "Error del reproductor ($what/$extra)"
            Log.e("IpTV-IJK", "Error IJK what=$what extra=$extra")
            true
        }
        onDispose {
            runCatching { player.setOnPreparedListener(null) }
            runCatching { player.setOnInfoListener(null) }
            runCatching { player.setOnErrorListener(null) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }
    LaunchedEffect(player, channel.url) {
        buffering = true
        errorMessage = null
        prepared = false
        try {
            runCatching { player.reset() }
            player.setDataSource(channel.url)
            player.prepareAsync()
            Log.i("IpTV-IJK", "IJK/FFmpeg abriendo canal")
        } catch (e: Exception) {
            buffering = false
            errorMessage = e.message ?: "No se pudo abrir el canal"
            Log.e("IpTV-IJK", "No se pudo preparar el canal", e)
        }
    }
    LaunchedEffect(player, prepared) {
        while (true) {
            if (prepared) {
                currentTime = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentTime)
                duration = runCatching { player.duration.coerceAtLeast(0L) }.getOrDefault(duration)
                playing = runCatching { player.isPlaying }.getOrDefault(false)
            }
            kotlinx.coroutines.delay(500)
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Back, Key.Escape -> { onBack(); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        revealControls()
                        if (prepared) runCatching { if (player.isPlaying) player.pause() else player.start() }
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        revealControls()
                        val currentIndex = channelList.indexOfFirst { it.url == channel.url }
                        if (currentIndex >= 0 && channelList.isNotEmpty()) {
                            val nextIndex = if (event.key == Key.DirectionDown)
                                (currentIndex + 1).coerceAtMost(channelList.lastIndex)
                            else (currentIndex - 1).coerceAtLeast(0)
                            if (nextIndex != currentIndex) onChannelSelected(channelList[nextIndex])
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        revealControls()
                        if (prepared && duration > 0L) runCatching { player.seekTo((currentTime - 10_000L).coerceAtLeast(0L)) }
                        true
                    }
                    Key.DirectionRight -> {
                        revealControls()
                        if (prepared && duration > 0L) runCatching { player.seekTo((currentTime + 10_000L).coerceAtMost(duration)) }
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clickable { revealControls() },
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            runCatching { player.setDisplay(holder) }
                                .onFailure { Log.e("IpTV-IJK", "No se pudo asociar Surface", it) }
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            runCatching { player.setDisplay(holder) }
                        }
                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            runCatching { player.setDisplay(null as SurfaceHolder?) }
                        }
                    })
                }
            }
        )
        if (controlsVisible) {
            Column(
                Modifier.fillMaxSize().background(Color(0x66000000)).padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Volver", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(channel.name, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (buffering) {
                        CircularProgressIndicator(color = Color(0xFF39D98A))
                        Spacer(Modifier.height(10.dp))
                        Text("Conectando al canal…", color = Color.White)
                    }
                    if (errorMessage != null) Text(errorMessage!!, color = Color.White)
                    IconButton(
                        onClick = {
                            revealControls()
                            if (prepared) runCatching { if (player.isPlaying) player.pause() else player.start() }
                        },
                        modifier = Modifier.size(68.dp),
                        enabled = prepared
                    ) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pausar" else "Reproducir",
                            tint = Color.White,
                            modifier = Modifier.size(52.dp)
                        )
                    }
                }
                Column {
                    if (duration > 0L) {
                        Slider(
                            value = (currentTime.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { fraction -> currentTime = (duration * fraction).toLong() },
                            onValueChangeFinished = { if (prepared) runCatching { player.seekTo(currentTime) } }
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatPlayerTime(currentTime), color = Color.White, style = MaterialTheme.typography.labelSmall)
                            Text(formatPlayerTime(duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Text("Transmisión en vivo", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("FFmpeg/IJK · MediaCodec · salida PCM por AudioTrack", color = Color(0xFFCDD5DD), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}


private fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}

private fun parseM3u(text: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var name = ""
    var group = "General"
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                name = line.substringAfterLast(',', "Canal").trim().ifBlank { "Canal" }
                group = Regex("""group-title="([^"]*)"""")
                    .find(line)?.groupValues?.getOrNull(1)?.ifBlank { "General" } ?: "General"
            }
            line.isNotEmpty() && !line.startsWith("#") &&
                (line.startsWith("http://") || line.startsWith("https://")) -> {
                result += Channel(name.ifBlank { "Canal ${result.size + 1}" }, line, group)
                name = ""
                group = "General"
            }
        }
    }
    return result
}
