package com.retok.iptv

import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import tv.danmaku.ijk.media.player.IjkMediaPlayer

@Composable
internal fun IjkChannelPlayer(channel: Channel?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val status = remember(channel?.url) { mutableStateOf("Conectando…") }
    val retryKey = remember(channel?.url) { mutableStateOf(0) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (channel != null) {
            keyPlayerView(context, channel, retryKey.value, status)
        }
        Column(
            Modifier.align(Alignment.TopStart).background(Color(0x99000000)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Volver", tint = Color.White)
                }
                Text(channel?.name ?: "Canal", color = Color.White, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { status.value = "Reconectando…"; retryKey.value++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reintentar", tint = Color.White)
                }
            }
            Text(status.value, color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun keyPlayerView(
    context: android.content.Context,
    channel: Channel,
    retry: Int,
    status: androidx.compose.runtime.MutableState<String>
) {
    key(retry) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            SurfaceView(ctx).apply {
                keepScreenOn = true
                val holderCallback = object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_DEBUG)
                        Log.i("IJK_AUDIO_TRACE", "surfaceCreated: creando IjkMediaPlayer")
                        val player = IjkMediaPlayer()
                        try {
                            player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
                            player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1L)
                            player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L)
                            player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1L)
                            player.setDisplay(holder)
                            player.setOnInfoListener { _, what, extra ->
                                Log.i("IJK_AUDIO_TRACE", "onInfo what=$what extra=$extra")
                                false
                            }
                            player.setOnPreparedListener {
                                Log.i("IJK_AUDIO_TRACE", "onPrepared: solicitando start()")
                                status.value = "Reproduciendo"
                                it.start()
                                Log.i("IJK_AUDIO_TRACE", "start() solicitado")
                            }
                            player.setOnErrorListener { _, what, extra ->
                                Log.e("IJK_AUDIO_TRACE", "onError what=$what extra=$extra")
                                status.value = "Error de reproducción ($what/$extra)"
                                true
                            }
                            Log.i("IJK_AUDIO_TRACE", "Audio config actual: opensles=0; preparando URL")
                            player.setDataSource(channel.url)
                            status.value = "Preparando señal…"
                            player.prepareAsync()
                            Log.i("IJK_AUDIO_TRACE", "prepareAsync() solicitado")
                            tag = player
                        } catch (e: Exception) {
                            status.value = "No se pudo abrir el canal: ${e.message ?: "error"}"
                            runCatching { player.release() }
                        }
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        (tag as? IjkMediaPlayer)?.setDisplay(holder)
                    }
                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        Log.i("IJK_AUDIO_TRACE", "surfaceDestroyed: liberando reproductor")
                        (tag as? IjkMediaPlayer)?.let { runCatching { it.setDisplay(null); it.stop(); it.release() } }
                        tag = null
                    }
                }
                holder.addCallback(holderCallback)
            }
        },
        update = { view ->
            view.keepScreenOn = true
        }
    )
    }
}
