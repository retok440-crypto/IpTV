package com.retok.iptv

import android.content.Context
import android.util.Xml
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPVLib

/** Native mpv surface; FFmpeg decodes audio and AudioTrack outputs PCM. */
internal class IptvMpvView(context: Context) :
    BaseMPVView(context, Xml.asAttributeSet(Xml.newPullParser())) {

    override fun initOptions() {
        MPVLib.setOptionString("vo", "gpu")
        MPVLib.setOptionString("gpu-api", "opengl")
        MPVLib.setOptionString("hwdec", "auto-safe")
        MPVLib.setOptionString("ao", "audiotrack")
        MPVLib.setOptionString("audio-channels", "stereo")
        MPVLib.setOptionString("video-sync", "audio")
        MPVLib.setOptionString("cache", "yes")
        MPVLib.setOptionString("demuxer-readahead-secs", "12")
        MPVLib.setOptionString("keep-open", "yes")
        MPVLib.setOptionString("force-seekable", "no")
        MPVLib.setOptionString("msg-level", "all=warn,ao=info,ad=info,ffmpeg=info")
    }

    override fun postInitOptions() = Unit
    override fun observeProperties() = Unit
}
