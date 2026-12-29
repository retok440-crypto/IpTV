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
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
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

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenPlayer(channel: Channel, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? ComponentActivity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val mediaAudioAttributes = remember {
        AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
    }
    val player = remember(channel.url) {
        // Solo anunciamos capacidad PCM al reproductor: AC3/EAC3 deben pasar
        // por un decodificador MediaCodec y nunca salir como bitstream passthrough.
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink {
                Log.i("IpTV-Audio", "Salida PCM forzada; passthrough deshabilitado y FFmpeg preferido para AC3/EAC3")
                @Suppress("DEPRECATION")
                return DefaultAudioSink.Builder()
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory).build().apply {
            // No se fija speaker/HDMI/Bluetooth: Android elige la ruta multimedia activa.
            setAudioAttributes(mediaAudioAttributes, true)
            volume = 1f
            setMediaItem(MediaItem.fromUri(channel.url))
            prepare()
            playWhenReady = true
        }
    }

    // Diagnóstico de audio y selección automática de decodificador alternativo.
    DisposableEffect(player, channel.url) {
        val audioDiagnostics = object : AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                Log.i(
                    "IpTV-Audio",
                    "Pista recibida: mime=${format.sampleMimeType}, codecs=${format.codecs}, " +
                        "canales=${format.channelCount}, sampleRate=${format.sampleRate}, bitrate=${format.bitrate}"
                )
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                Log.i("IpTV-Audio", "Decodificador de audio activo: $decoderName")
            }

            override fun onPlayerError(
                eventTime: AnalyticsListener.EventTime,
                error: PlaybackException
            ) {
                Log.e(
                    "IpTV-Audio",
                    "Error del reproductor: code=${error.errorCode}, message=${error.message}",
                    error
                )
            }
        }
        player.addAnalyticsListener(audioDiagnostics)
        onDispose { player.removeAnalyticsListener(audioDiagnostics) }
    }

    // Detecta las salidas disponibles y permite que el sistema vuelva a enrutar
    // la pista multimedia cuando se conecta/desconecta una barra o dispositivo.
    DisposableEffect(player, audioManager) {
        fun logOutputs(reason: String) {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .joinToString { device ->
                    "${device.productName}(type=${device.type}, id=${device.id})"
                }
            Log.i("IpTV-Audio", "$reason; salidas detectadas: $outputs")
            // Reaplica los atributos multimedia; nunca selecciona un dispositivo concreto.
            player.setAudioAttributes(mediaAudioAttributes, true)
            player.volume = 1f
        }

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                logOutputs("Salida de audio conectada")
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                logOutputs("Salida de audio desconectada")
            }
        }

        logOutputs("Inicio del reproductor")
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose {
            audioManager.unregisterAudioDeviceCallback(callback)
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
        onDispose { player.release() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && (event.key == Key.Back || event.key == Key.Escape)) {
            onBack()
            true
        } else false
    }) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    keepScreenOn = true
                }
            },
            update = { it.player = player }
        )
    }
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
