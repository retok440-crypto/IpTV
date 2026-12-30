package com.retok.iptv

import android.net.Uri
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import coil.compose.AsyncImage
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalView
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.net.HttpURLConnection
import java.io.File
import java.security.MessageDigest

private data class Channel(
    val name: String,
    val url: String,
    val group: String = "General",
    val logo: String? = null,
    val tvgId: String? = null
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
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf("Inicio") }
    val cache = remember { context.getSharedPreferences("iptv_cache", Context.MODE_PRIVATE) }
    // Start with empty in-memory lists; persisted M3U parsing happens off the UI thread below.
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var movies by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var series by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var selected by remember { mutableStateOf<Channel?>(null) }
    var returnFocusUrl by remember { mutableStateOf<String?>(null) }
    val restoreFocusRequester = remember { FocusRequester() }
    var isUpdating by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Listas guardadas · pulsa Actualizar para buscar cambios") }
    var search by remember { mutableStateOf("") }
    val refreshFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    val tabFocusRequesters = remember { List(6) { FocusRequester() } }
    var navigationHasFocus by remember { mutableStateOf(false) }
    var focusedTabIndex by remember { mutableIntStateOf(0) }
    var logoCatalog by remember { mutableStateOf(loadLogoCatalog(cache.getString("logo_catalog", null))) }

    // Parse persisted playlists away from the main thread so the first frame and navigation stay responsive.
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val rawChannels = cache.getString("canales", null) ?: runCatching {
                val encoded = context.assets.open("ListaCanales.m3u.b64").bufferedReader().use { it.readText() }
                Base64.decode(encoded, Base64.DEFAULT).toString(Charsets.UTF_8)
            }.getOrNull()
            Triple(rawChannels, cache.getString("peliculas", null), cache.getString("series", null))
        }
        val parsed = withContext(Dispatchers.Default) {
            val parsedChannels = loaded.first?.let(::parseM3u).orEmpty().map { channel ->
                channel.copy(logo = channel.logo?.let { cachedLogoUri(context.filesDir, it) })
            }
            Triple(parsedChannels, loaded.second?.let(::parseM3u).orEmpty(), loaded.third?.let(::parseM3u).orEmpty())
        }
        channels = parsed.first
        movies = parsed.second
        series = parsed.third
    }

    LaunchedEffect(logoCatalog) {
        if (logoCatalog.isNotEmpty()) {
            val current = channels
            val localized = withContext(Dispatchers.IO) {
                current.map { channel ->
                    val remote = channel.logo?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                        ?: findLogo(channel, logoCatalog)
                    channel.copy(logo = remote?.let { cachedLogoUri(context.filesDir, it) })
                }
            }
            channels = localized
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

    val railSections = listOf("Inicio", "TV en vivo", "Películas", "Series", "Favoritos", "Ajustes")
    val playbackCatalog = when (section) {
        "TV en vivo" -> channels
        "Películas" -> movies
        "Series" -> series
        else -> emptyList()
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { refreshFocusRequester.requestFocus() }
    }

    LaunchedEffect(selected, section, returnFocusUrl) {
        if (selected == null && returnFocusUrl != null) {
            withFrameNanos { }
            runCatching { restoreFocusRequester.requestFocus() }
            returnFocusUrl = null
        }
    }

    fun updateLists() {
        if (isUpdating) return
        scope.launch {
            isUpdating = true
            message = "Actualizando listas…"
            try {
                val result = withContext(Dispatchers.IO) {
                    suspend fun download(path: String): String? = runCatching {
                        val address = if (path.startsWith("https://") || path.startsWith("http://")) path
                            else "https://raw.githubusercontent.com/retok440-crypto/IpTV/main/$path"
                        URL(address).openConnection().apply { connectTimeout = 20000; readTimeout = 30000 }
                            .getInputStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }.getOrNull()
                    coroutineScope {
                        val tv = async { download("canales.m3u") }
                        val movieList = async { download("peliculas.m3u") }
                        val seriesList = async { download("series.m3u") }
                        val channelData = async { download("https://iptv-org.github.io/api/channels.json") }
                        val logoData = async { download("https://iptv-org.github.io/api/logos.json") }
                        Triple(tv.await(), movieList.await(), seriesList.await()) to (channelData.await() to logoData.await())
                    }
                }
                var updated = 0
                val editor = cache.edit()
                val playlistResult = result.first
                val catalogResult = result.second
                var activeCatalog = logoCatalog
                if (catalogResult.first != null && catalogResult.second != null) {
                    val freshCatalog = withContext(Dispatchers.Default) {
                        buildLogoCatalog(catalogResult.first!!, catalogResult.second!!)
                    }
                    if (freshCatalog.isNotEmpty()) {
                        activeCatalog = freshCatalog
                        logoCatalog = freshCatalog
                        editor.putString("logo_catalog", JSONObject(freshCatalog).toString())
                        updated++
                    }
                }
                val rawChannels = playlistResult.first
                val parsedChannels = if (rawChannels != null) {
                    withContext(Dispatchers.Default) { parseM3u(rawChannels) }
                        .map { channel ->
                            val remote = channel.logo ?: findLogo(channel, activeCatalog)
                            channel.copy(logo = remote)
                        }.also {
                            if (it.isNotEmpty()) editor.putString("canales", rawChannels)
                            updated++
                        }
                } else channels
                val logoReadyChannels = withContext(Dispatchers.IO) {
                    cacheChannelLogos(parsedChannels, activeCatalog, context.filesDir, cache)
                }
                channels = logoReadyChannels
                playlistResult.second?.let { raw ->
                    movies = withContext(Dispatchers.Default) { parseM3u(raw) }
                    editor.putString("peliculas", raw)
                    updated++
                }
                playlistResult.third?.let { raw ->
                    series = withContext(Dispatchers.Default) { parseM3u(raw) }
                    editor.putString("series", raw)
                    updated++
                }
                editor.apply()
                message = if (updated >= 3) {
                    "Actualizado · ${channels.size} canales · ${movies.size} películas · ${series.size} series/episodios · logos listos"
                } else if (updated > 0) {
                    "Se actualizaron $updated elementos · lo demás se conservó"
                } else {
                    "No se pudo conectar · se conservaron las listas guardadas"
                }
            } finally {
                isUpdating = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val parsed = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?.let(::parseM3u).orEmpty()
                }.getOrElse { emptyList() }
                withContext(Dispatchers.Main) {
                    channels = parsed
                    message = if (parsed.isEmpty()) "No se encontraron canales en la lista" else "Se importaron ${parsed.size} canales"
                    section = "TV en vivo"
                }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF39D98A),
        secondary = Color(0xFF65D6AD),
        background = Color(0xFF090D12),
        surface = Color(0xFF121922)
    )) {
        if (selected != null) {
            FullscreenPlayer(
                channel = selected!!,
                channelList = playbackCatalog,
                onChannelSelected = { selected = it },
                onBack = { selected = null }
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF090D12))) {
                val wideLayout = maxWidth >= 600.dp
                val pagePadding = when {
                    maxWidth >= 1200.dp -> 48.dp
                    maxWidth >= 800.dp -> 32.dp
                    maxWidth >= 600.dp -> 24.dp
                    else -> 16.dp
                }
                Row(
                    Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                if (!navigationHasFocus) {
                                    navigationHasFocus = true
                                    focusedTabIndex = railSections.indexOf(section).coerceIn(0, 5)
                                    runCatching { tabFocusRequesters[focusedTabIndex].requestFocus() }
                                    true
                                } else false
                            }
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (navigationHasFocus) {
                                    focusedTabIndex = if (event.key == Key.DirectionDown)
                                        (focusedTabIndex + 1).coerceAtMost(5)
                                    else (focusedTabIndex - 1).coerceAtLeast(0)
                                    section = railSections[focusedTabIndex]
                                    search = ""
                                    runCatching { tabFocusRequesters[focusedTabIndex].requestFocus() }
                                    true
                                } else false
                            }
                            Key.DirectionRight -> {
                                if (navigationHasFocus) {
                                    navigationHasFocus = false
                                    runCatching { contentFocusRequester.requestFocus() }
                                    true
                                } else false
                            }
                            else -> false
                        }
                    }
                ) {
                    NavigationRail(
                        containerColor = Color(0xFF101720),
                        header = {
                            Text("IpTV", modifier = Modifier.padding(vertical = 22.dp), color = Color(0xFF39D98A), fontWeight = FontWeight.Bold)
                        }
                    ) {
                        val entries = listOf(
                            "Inicio" to Icons.Filled.Home,
                            "TV en vivo" to Icons.Filled.LiveTv,
                            "Películas" to Icons.Filled.Movie,
                            "Series" to Icons.Filled.Tv,
                            "Favoritos" to Icons.Filled.Favorite,
                            "Ajustes" to Icons.Filled.Settings
                        )
                        entries.forEachIndexed { index, (label, icon) ->
                            NavigationRailItem(
                                selected = section == label,
                                onClick = { section = label; search = "" },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                alwaysShowLabel = false,
                                modifier = Modifier
                                    .focusRequester(tabFocusRequesters[index])
                                    .onFocusChanged { state ->
                                        if (state.isFocused) {
                                            navigationHasFocus = true
                                            focusedTabIndex = index
                                        }
                                    }
                            )
                        }
                    }

                    Column(Modifier.fillMaxSize().padding(horizontal = pagePadding, vertical = if (wideLayout) 28.dp else 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(section, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9AA8B7))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                                    Text("Importar M3U")
                                }
                                Button(
                                    onClick = { updateLists() },
                                    enabled = !isUpdating,
                                    modifier = Modifier.focusRequester(refreshFocusRequester)
                                ) {
                                    Text(if (isUpdating) "Actualizando…" else "Actualizar")
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))

                        when (section) {
                            "Inicio" -> {
                                Text("Tu entretenimiento, en un solo lugar.", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(12.dp))
                                Text("Carga una lista M3U para ver tus canales. Reproducción con FFmpeg/IJK y decodificación de vídeo por MediaCodec.", color = Color(0xFF9AA8B7))
                                Spacer(Modifier.height(20.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    HomeTile("Canales", channels.size.toString(), Modifier.weight(1f).focusRequester(contentFocusRequester)) { section = "TV en vivo" }
                                    HomeTile("Películas", movies.size.toString(), Modifier.weight(1f)) { section = "Películas" }
                                    HomeTile("Series", series.size.toString(), Modifier.weight(1f)) { section = "Series" }
                                }
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = { updateLists() },
                                    enabled = !isUpdating,
                                    modifier = Modifier.fillMaxWidth().height(52.dp).focusable()
                                ) {
                                    if (isUpdating) {
                                        CircularProgressIndicator(modifier = Modifier.size(19.dp), strokeWidth = 2.dp, color = Color.Black)
                                        Spacer(Modifier.width(10.dp))
                                        Text("Actualizando listas…")
                                    } else {
                                        Text("Actualizar listas")
                                    }
                                }
                            }
                            "TV en vivo", "Películas", "Series" -> {
                                val catalog = when (section) {
                                    "TV en vivo" -> channels
                                    "Películas" -> movies
                                    else -> series
                                }
                                OutlinedTextField(
                                    value = search,
                                    onValueChange = { search = it },
                                    modifier = Modifier.fillMaxWidth().focusRequester(contentFocusRequester),
                                    singleLine = true,
                                    label = { Text(when (section) {
                                        "TV en vivo" -> "Buscar canal"
                                        "Películas" -> "Buscar película"
                                        else -> "Buscar serie o episodio"
                                    }) }
                                )
                                Spacer(Modifier.height(10.dp))
                                var visible by remember { mutableStateOf(emptyList<Channel>()) }
                                LaunchedEffect(catalog, search) {
                                    visible = withContext(Dispatchers.Default) {
                                        if (search.isBlank()) catalog
                                        else catalog.filter { it.name.contains(search, true) || it.group.contains(search, true) }
                                    }
                                }
                                if (visible.isEmpty()) {
                                    EmptyPanel(when (section) {
                                        "TV en vivo" -> if (channels.isEmpty()) "Importa una lista M3U para mostrar tus canales." else "No hay resultados."
                                        "Películas" -> "No hay contenido todavía. Agrega enlaces en peliculas.m3u de GitHub."
                                        else -> "No hay contenido todavía. Agrega enlaces en series.m3u de GitHub."
                                    })
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(bottom = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(visible, key = { it.url }, contentType = { "channel" }) { item ->
                                            ChannelRow(
                                                channel = item,
                                                focusRequester = if (item.url == returnFocusUrl) restoreFocusRequester else null
                                            ) {
                                                returnFocusUrl = item.url
                                                selected = item
                                            }
                                        }
                                    }
                                }
                            }
                            "Favoritos", "Ajustes" -> EmptyPanel(
                                if (section == "Favoritos") "Todavía no has agregado favoritos."
                                else "Aquí se configurarán listas, reproducción y preferencias.",
                                Modifier.focusRequester(contentFocusRequester).focusable()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTile(title: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Card(
        modifier.border(if (focused) 2.dp else 0.dp, if (focused) Color(0xFF39D98A) else Color.Transparent, RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF17212C)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(title, color = Color(0xFF9AA8B7))
            Spacer(Modifier.height(8.dp))
            Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EmptyPanel(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().fillMaxHeight(0.7f), contentAlignment = Alignment.Center) {
        Text(text, color = Color(0xFF9AA8B7))
    }
}

@Composable
private fun ChannelRow(channel: Channel, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Card(
        modifier = Modifier.fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .border(if (focused) 2.dp else 0.dp, if (focused) Color(0xFF39D98A) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF17212C)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).background(Color(0xFF263442), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Color(0xFF39D98A), modifier = Modifier.size(26.dp))
                if (!channel.logo.isNullOrBlank()) {
                    AsyncImage(model = channel.logo, contentDescription = "Logo ${channel.name}", modifier = Modifier.size(48.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(channel.group, color = Color(0xFF9AA8B7), style = MaterialTheme.typography.bodySmall)
            }
            Text("▶", color = Color(0xFF39D98A))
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

private fun cachedLogoUri(filesDir: File, source: String): String? {
    if (source.startsWith("file://")) {
        val existing = runCatching { File(Uri.parse(source).path ?: "") }.getOrNull()
        return source.takeIf { existing?.isFile == true && existing.length() > 0L }
    }
    if (!source.startsWith("http://") && !source.startsWith("https://")) return null
    val directory = File(filesDir, "iptv_logos")
    val file = File(directory, "${sha256(source)}.img")
    return file.toURI().toString().takeIf { file.isFile && file.length() > 0L }
}

private suspend fun cacheChannelLogos(
    channels: List<Channel>,
    catalog: Map<String, String>,
    filesDir: File,
    preferences: android.content.SharedPreferences
): List<Channel> {
    val directory = File(filesDir, "iptv_logos")
    if (!directory.exists()) directory.mkdirs()
    return channels.map { channel ->
        val source = channel.logo?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: channel.logo?.takeIf { it.startsWith("file://") }?.let { return@map channel }
            ?: findLogo(channel, catalog)
        if (source.isNullOrBlank()) return@map channel.copy(logo = null)
        val file = File(directory, "${sha256(source)}.img")
        val oldLogo = file.toURI().toString().takeIf { file.isFile && file.length() > 0L }
        val key = sha256(source)
        val connection = runCatching { URL(source).openConnection() as HttpURLConnection }.getOrNull()
        if (connection != null) {
            try {
                connection.connectTimeout = 12000
                connection.readTimeout = 20000
                connection.instanceFollowRedirects = true
                preferences.getString("logo_etag_$key", null)?.let { connection.setRequestProperty("If-None-Match", it) }
                preferences.getString("logo_modified_$key", null)?.let { connection.setRequestProperty("If-Modified-Since", it) }
                val status = connection.responseCode
                if (status in 200..299) {
                    val length = connection.contentLengthLong
                    if (length <= 10L * 1024L * 1024L) {
                        val temp = File(directory, "${key}.tmp")
                        connection.inputStream.use { input ->
                            temp.outputStream().use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var total = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > 10L * 1024L * 1024L) throw IllegalStateException("Logo demasiado grande")
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                        if (temp.length() > 0L) {
                            if (file.exists()) file.delete()
                            if (!temp.renameTo(file)) temp.copyTo(file, overwrite = true).also { temp.delete() }
                            connection.getHeaderField("ETag")?.let { preferences.edit().putString("logo_etag_$key", it).apply() }
                            connection.getHeaderField("Last-Modified")?.let { preferences.edit().putString("logo_modified_$key", it).apply() }
                        } else temp.delete()
                    }
                }
            } catch (_: Exception) {
                // Keep the previously cached image if the server is unavailable.
            } finally {
                connection.disconnect()
            }
        }
        channel.copy(logo = if (file.isFile && file.length() > 0L) file.toURI().toString() else oldLogo)
    }
}

private fun sha256(value: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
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
    var logo: String? = null
    var tvgId: String? = null
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                name = line.substringAfterLast(',', "Canal").trim().ifBlank { "Canal" }
                group = Regex("""group-title="([^"]*)"""").find(line)?.groupValues?.getOrNull(1)?.ifBlank { "General" } ?: "General"
                logo = Regex("""tvg-logo="([^"]*)"""").find(line)?.groupValues?.getOrNull(1)
                tvgId = Regex("""tvg-id="([^"]*)"""").find(line)?.groupValues?.getOrNull(1)
            }
            line.isNotEmpty() && !line.startsWith("#") && (line.startsWith("http://") || line.startsWith("https://")) -> {
                result += Channel(name.ifBlank { "Canal ${result.size + 1}" }, line, group, logo, tvgId)
                name = ""
                group = "General"
                logo = null
                tvgId = null
            }
        }
    }
    return result
}


private fun normalizeChannelName(value: String): String =
    value.lowercase().replace(Regex("[^a-z0-9áéíóúñ]+"), " ").trim().replace(Regex("\\s+"), " ")

private fun loadLogoCatalog(raw: String?): Map<String, String> = runCatching {
    if (raw.isNullOrBlank()) emptyMap() else {
        val json = JSONObject(raw)
        json.keys().asSequence().associateWith { json.getString(it) }
    }
}.getOrDefault(emptyMap())

private fun buildLogoCatalog(channelsRaw: String, logosRaw: String): Map<String, String> = runCatching {
    val channelRows = JSONArray(channelsRaw)
    val logoRows = JSONArray(logosRaw)
    val namesById = mutableMapOf<String, String>()
    val mexicoIds = mutableSetOf<String>()
    for (i in 0 until channelRows.length()) {
        val row = channelRows.getJSONObject(i)
        val id = row.optString("id")
        if (id.isBlank()) continue
        namesById[id] = row.optString("name")
        if (row.optString("country").equals("MX", true)) mexicoIds += id
    }
    val selected = mutableListOf<Triple<Boolean, String, String>>()
    for (i in 0 until logoRows.length()) {
        val row = logoRows.getJSONObject(i)
        val id = row.optString("channel")
        val url = row.optString("url")
        if (id.isBlank() || url.isBlank() || !(url.startsWith("https://") || url.startsWith("http://"))) continue
        selected += Triple(id in mexicoIds, id, url)
    }
    val result = linkedMapOf<String, String>()
    selected.sortedByDescending { it.first }.forEach { (_, id, url) ->
        result.putIfAbsent("id:$id", url)
        val name = namesById[id].orEmpty()
        if (name.isNotBlank()) result.putIfAbsent("name:${normalizeChannelName(name)}", url)
    }
    result
}.getOrDefault(emptyMap())

private fun findLogo(channel: Channel, catalog: Map<String, String>): String? {
    val byId = channel.tvgId?.takeIf { it.isNotBlank() }?.let { catalog["id:$it"] }
    if (byId != null) return byId
    return catalog["name:${normalizeChannelName(channel.name)}"]
}
