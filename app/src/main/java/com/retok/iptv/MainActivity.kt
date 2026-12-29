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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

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
    var channels by remember {
        mutableStateOf(
            cache.getString("canales", null)?.let(::parseM3u) ?: runCatching {
                val encoded = context.assets.open("ListaCanales.m3u.b64").bufferedReader().use { it.readText() }
                Base64.decode(encoded, Base64.DEFAULT).toString(Charsets.UTF_8).let(::parseM3u)
            }.getOrDefault(emptyList())
        )
    }
    var movies by remember { mutableStateOf(cache.getString("peliculas", null)?.let(::parseM3u) ?: emptyList()) }
    var series by remember { mutableStateOf(cache.getString("series", null)?.let(::parseM3u) ?: emptyList()) }
    var selected by remember { mutableStateOf<Channel?>(null) }
    var returnFocusUrl by remember { mutableStateOf<String?>(null) }
    val restoreFocusRequester = remember { FocusRequester() }
    var isUpdating by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Listas guardadas · pulsa Actualizar para buscar cambios") }
    var search by remember { mutableStateOf("") }
    var logoCatalog by remember { mutableStateOf(loadLogoCatalog(cache.getString("logo_catalog", null))) }
    LaunchedEffect(logoCatalog) {
        if (logoCatalog.isNotEmpty()) {
            channels = channels.map { it.copy(logo = it.logo ?: findLogo(it, logoCatalog)) }
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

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
                if (catalogResult.first != null && catalogResult.second != null) {
                    val freshCatalog = buildLogoCatalog(catalogResult.first!!, catalogResult.second!!)
                    if (freshCatalog.isNotEmpty()) {
                        logoCatalog = freshCatalog
                        editor.putString("logo_catalog", JSONObject(freshCatalog).toString())
                        updated++
                    }
                }
                playlistResult.first?.let { raw ->
                    val parsed = parseM3u(raw).map { it.copy(logo = it.logo ?: findLogo(it, logoCatalog)) }
                    if (parsed.isNotEmpty()) channels = parsed
                    editor.putString("canales", raw)
                    updated++
                }
                playlistResult.second?.let { raw ->
                    movies = parseM3u(raw)
                    editor.putString("peliculas", raw)
                    updated++
                }
                playlistResult.third?.let { raw ->
                    series = parseM3u(raw)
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
            FullscreenPlayer(channel = selected!!, onBack = { selected = null })
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF090D12))) {
                val wideLayout = maxWidth >= 600.dp
                val pagePadding = when {
                    maxWidth >= 1200.dp -> 48.dp
                    maxWidth >= 800.dp -> 32.dp
                    maxWidth >= 600.dp -> 24.dp
                    else -> 16.dp
                }
                Row(Modifier.fillMaxSize()) {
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
                        entries.forEach { (label, icon) ->
                            NavigationRailItem(
                                selected = section == label,
                                onClick = { section = label; search = "" },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                alwaysShowLabel = false,
                                modifier = Modifier
                            )
                        }
                    }

                    Column(Modifier.fillMaxSize().padding(horizontal = pagePadding, vertical = if (wideLayout) 28.dp else 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(section, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9AA8B7))
                            }
                            Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                                Text("Importar M3U")
                            }
                        }
                        Spacer(Modifier.height(20.dp))

                        when (section) {
                            "Inicio" -> {
                                Text("Tu entretenimiento, en un solo lugar.", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(12.dp))
                                Text("Carga una lista M3U para ver tus canales. La reproducción utiliza Media3 y admite HLS cuando el proveedor lo permite.", color = Color(0xFF9AA8B7))
                                Spacer(Modifier.height(20.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    HomeTile("Canales", channels.size.toString(), Modifier.weight(1f)) { section = "TV en vivo" }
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
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text(when (section) {
                                        "TV en vivo" -> "Buscar canal"
                                        "Películas" -> "Buscar película"
                                        else -> "Buscar serie o episodio"
                                    }) }
                                )
                                Spacer(Modifier.height(10.dp))
                                val visible = remember(catalog, search) {
                                    catalog.filter { it.name.contains(search, true) || it.group.contains(search, true) }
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
                                else "Aquí se configurarán listas, reproducción y preferencias."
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
private fun EmptyPanel(text: String) {
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.7f), contentAlignment = Alignment.Center) {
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
private fun FullscreenPlayer(channel: Channel, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? ComponentActivity

    // LibVLC utiliza la salida multimedia nativa de Android. No fijamos
    // altavoz, HDMI ni Bluetooth: Android conserva la ruta seleccionada.
    val libVlc = remember(context) {
        LibVLC(context, arrayListOf("--network-caching=1500", "--http-reconnect"))
    }
    val player = remember(libVlc) { MediaPlayer(libVlc) }

    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var currentTime by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var audioTracks by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var selectedAudioTrack by remember { mutableIntStateOf(-1) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    playing = true
                    buffering = false
                    errorMessage = null
                }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> playing = false
                MediaPlayer.Event.EncounteredError -> {
                    buffering = false
                    errorMessage = "No se pudo reproducir este canal"
                    Log.e("IpTV-VLC", "Error de LibVLC al reproducir: ${channel.url}")
                }
            }
        }
        onDispose { player.setEventListener(null) }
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

    LaunchedEffect(player, channel.url) {
        buffering = true
        errorMessage = null
        runCatching {
            val media = Media(libVlc, Uri.parse(channel.url))
            media.addOption(":network-caching=1500")
            player.media = media
            media.release()
            player.play()
            Log.i("IpTV-VLC", "LibVLC inició reproducción: ${channel.url}")
        }.onFailure {
            buffering = false
            errorMessage = it.message ?: "Error al abrir el canal"
            Log.e("IpTV-VLC", "No se pudo iniciar LibVLC", it)
        }
    }

    LaunchedEffect(player) {
        while (true) {
            currentTime = runCatching { player.time.coerceAtLeast(0L) }.getOrDefault(0L)
            duration = runCatching { player.length.coerceAtLeast(0L) }.getOrDefault(0L)
            playing = runCatching { player.isPlaying }.getOrDefault(false)
            val tracks = runCatching {
                player.audioTracks?.filter { it.id >= 0 }?.map { it.id to it.name }.orEmpty()
            }.getOrDefault(emptyList())
            if (tracks != audioTracks) audioTracks = tracks
            selectedAudioTrack = runCatching { player.audioTrack }.getOrDefault(-1)
            kotlinx.coroutines.delay(500)
        }
    }

    DisposableEffect(player, libVlc) {
        onDispose {
            runCatching { player.stop() }
            runCatching { player.detachViews() }
            runCatching { player.release() }
            runCatching { libVlc.release() }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.Back || event.key == Key.Escape)) {
                    onBack()
                    true
                } else false
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clickable { controlsVisible = !controlsVisible },
            factory = { ctx ->
                VLCVideoLayout(ctx).apply {
                    keepScreenOn = true
                    player.attachViews(this, null, false, false)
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
                    Box {
                        IconButton(onClick = { audioMenuOpen = true }, enabled = audioTracks.isNotEmpty()) {
                            Icon(Icons.Filled.Audiotrack, contentDescription = "Pistas de audio", tint = Color.White)
                        }
                        DropdownMenu(expanded = audioMenuOpen, onDismissRequest = { audioMenuOpen = false }) {
                            audioTracks.forEach { (id, name) ->
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = {
                                        player.setAudioTrack(id)
                                        selectedAudioTrack = id
                                        audioMenuOpen = false
                                    },
                                    trailingIcon = {
                                        if (id == selectedAudioTrack) Text("✓", color = Color(0xFF39D98A))
                                    }
                                )
                            }
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (buffering) {
                        CircularProgressIndicator(color = Color(0xFF39D98A))
                        Spacer(Modifier.height(10.dp))
                        Text("Conectando al canal…", color = Color.White)
                    }
                    if (errorMessage != null) Text(errorMessage!!, color = Color.White)
                    IconButton(
                        onClick = { if (playing) player.pause() else player.play() },
                        modifier = Modifier.size(68.dp)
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
                            onValueChangeFinished = { player.time = currentTime }
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatPlayerTime(currentTime), color = Color.White, style = MaterialTheme.typography.labelSmall)
                            Text(formatPlayerTime(duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Text("Transmisión en vivo", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("Motor LibVLC · audio administrado por Android", color = Color(0xFFCDD5DD), style = MaterialTheme.typography.labelSmall)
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
