package com.retok.iptv

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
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
                    val audioManager = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
                    val focusListener = AudioManager.OnAudioFocusChangeListener { /* La reproducción continúa; IJK gestiona el stream. */ }
                    var focusRequest: AudioFocusRequest? = null
                    var legacyFocusHeld = false

                    val holderCallback = object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            val player = IjkMediaPlayer()
                            try {
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1L)
                                // Keep Android AudioTrack output and let the audio clock remain the A/V master.
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L)
                                // Do not start audio before the first video frame is ready.
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "sync-av-start", 1L)
                                // Correct drift dynamically instead of applying a fixed audio delay.
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 1L)
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1L)
                                player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1L)
                                player.setDisplay(holder)
                                player.setVolume(1.0f, 1.0f)
                                player.setOnPreparedListener {
                                    val attrs = AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                        .build()

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        // IJKPlayer 0.8.8 may not expose setAudioAttributes;
                                        // use it when available, otherwise retain STREAM_MUSIC routing.
                                        val applied = runCatching {
                                            player.javaClass
                                                .getMethod("setAudioAttributes", AudioAttributes::class.java)
                                                .invoke(player, attrs)
                                        }.isSuccess
                                        if (!applied) {
                                            @Suppress("DEPRECATION")
                                            player.setAudioStreamType(AudioManager.STREAM_MUSIC)
                                        }

                                        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                                            .setAudioAttributes(attrs)
                                            .setOnAudioFocusChangeListener(focusListener)
                                            .setAcceptsDelayedFocusGain(false)
                                            .setWillPauseWhenDucked(false)
                                            .build()
                                        focusRequest = request
                                        audioManager.requestAudioFocus(request)
                                    } else {
                                        @Suppress("DEPRECATION")
                                        player.setAudioStreamType(AudioManager.STREAM_MUSIC)
                                        @Suppress("DEPRECATION")
                                        val result = audioManager.requestAudioFocus(
                                            focusListener,
                                            AudioManager.STREAM_MUSIC,
                                            AudioManager.AUDIOFOCUS_GAIN
                                        )
                                        legacyFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                                    }
                                    status.value = "Reproduciendo"
                                    it.start()
                                }
                                player.setOnErrorListener { _, what, extra ->
                                    status.value = "Error de reproducción ($what/$extra)"
                                    true
                                }
                                player.setDataSource(channel.url)
                                status.value = "Preparando señal…"
                                player.prepareAsync()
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
                            (tag as? IjkMediaPlayer)?.let { runCatching { it.setDisplay(null); it.stop(); it.release() } }
                            tag = null
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                                focusRequest = null
                            } else if (legacyFocusHeld) {
                                @Suppress("DEPRECATION")
                                audioManager.abandonAudioFocus(focusListener)
                                legacyFocusHeld = false
                            }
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
