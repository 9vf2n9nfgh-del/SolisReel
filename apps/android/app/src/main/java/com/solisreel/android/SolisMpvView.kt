package com.solisreel.android

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import java.io.File
import java.util.Locale

data class MpvTrackInfo(
    val id: Int,
    val type: String,
    val title: String,
    val lang: String,
    val codec: String,
    val selected: Boolean
) {
    val displayLabel: String
        get() = listOf(
            title,
            lang,
            codec.takeIf { it.isNotBlank() && title.isBlank() && lang.isBlank() }
        )
            .filterNotNull()
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { if (type == "audio") "音轨 #$id" else "字幕 #$id" }
}

class SolisMpvView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : BaseMPVView(context, attrs) {

    interface Listener {
        fun onPositionChanged(positionMs: Long) {}
        fun onDurationChanged(durationMs: Long) {}
        fun onPlayingChanged(isPlaying: Boolean) {}
        fun onBufferingChanged(isBuffering: Boolean) {}
        fun onVideoSizeChanged(width: Int, height: Int) {}
        fun onCodecChanged(videoCodec: String, audioCodec: String) {}
        fun onDecodeModeChanged(mode: String) {}
        fun onTracksUpdated(audioTracks: List<MpvTrackInfo>, subTracks: List<MpvTrackInfo>) {}
        fun onEnded() {}
        fun onError(message: String) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    var listener: Listener? = null

    @Volatile private var initialized = false
    @Volatile private var destroyed = false
    @Volatile var currentPositionMs: Long = 0L
        private set
    @Volatile var durationMs: Long = 0L
        private set
    @Volatile var isPlayingState: Boolean = false
        private set
    @Volatile var isBufferingState: Boolean = true
        private set
    @Volatile var videoWidth: Int = 0
        private set
    @Volatile var videoHeight: Int = 0
        private set
    @Volatile var videoCodecName: String = ""
        private set
    @Volatile var audioCodecName: String = ""
        private set
    @Volatile var decodeMode: String = "hw"
        private set
    val isSoftwareDecode: Boolean
        get() = decodeMode == "sw"

    private var userPaused: Boolean = false
    private var pendingSpeed: Float = 1.0f
    private var pendingVolumePercent: Float = 100f
    private var pendingResizeMode: Int = 0
    private var lastLoadedNonce: Int = -1
    private var endHandledForCurrentFile: Boolean = false
    private var lastLoadedUrl: String = ""
    private var lastLoadedUa: String? = null
    private var lastLoadedHeaders: Map<String, String> = emptyMap()
    @Volatile private var fileActive: Boolean = false
    @Volatile private var lastSeekTargetMs: Long = -1L
    @Volatile private var lastSeekWallMs: Long = 0L
    private var seekReloadAttemptedForTarget: Long = -1L
    @Volatile private var userManuallySelectedDecode: Boolean = false

    private val eventObserver = object : MPV.EventObserver {
        override fun eventProperty(property: String) {}

        override fun eventProperty(property: String, value: Long) {
            if (destroyed) return
            when (property) {
                "video-params/w" -> {
                    val w = value.toInt()
                    if (w > 0 && w != videoWidth) {
                        videoWidth = w
                        dispatchVideoSize()
                    }
                }
                "video-params/h" -> {
                    val h = value.toInt()
                    if (h > 0 && h != videoHeight) {
                        videoHeight = h
                        dispatchVideoSize()
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: Double) {
            if (destroyed) return
            when (property) {
                "time-pos" -> {
                    val ms = (value * 1000.0).toLong().coerceAtLeast(0L)
                    currentPositionMs = ms
                    mainHandler.post { listener?.onPositionChanged(ms) }
                }
                "duration" -> {
                    val ms = (value * 1000.0).toLong().coerceAtLeast(0L)
                    durationMs = ms
                    mainHandler.post { listener?.onDurationChanged(ms) }
                }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            if (destroyed) return
            when (property) {
                "pause" -> {
                    val playing = !value
                    isPlayingState = playing
                    mainHandler.post { listener?.onPlayingChanged(playing) }
                }
                "paused-for-cache" -> {
                    isBufferingState = value
                    mainHandler.post { listener?.onBufferingChanged(value) }
                }
                "eof-reached" -> {
                    if (value && !endHandledForCurrentFile) {
                        if (trySeekReloadOnEarlyEnd()) return
                        endHandledForCurrentFile = true
                        fileActive = false
                        isPlayingState = false
                        isBufferingState = false
                        mainHandler.post {
                            listener?.onBufferingChanged(false)
                            listener?.onPlayingChanged(false)
                            listener?.onEnded()
                        }
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: String) {
            if (destroyed) return
            when (property) {
                "video-codec" -> {
                    videoCodecName = value
                    maybeAutoEnableSoftwareForDv(value)
                    mainHandler.post { listener?.onCodecChanged(videoCodecName, audioCodecName) }
                }
                "audio-codec-name" -> {
                    audioCodecName = value
                    mainHandler.post { listener?.onCodecChanged(videoCodecName, audioCodecName) }
                }
                "video-params/colormatrix",
                "video-dec-params/colormatrix",
                "video-params/gamma" -> {
                    maybeAutoEnableSoftwareForDv(value)
                }
            }
        }

        override fun eventProperty(property: String, value: MPVNode) {}

        override fun event(eventId: Int, data: MPVNode) {
            if (destroyed) return
            when (eventId) {
                MPV.mpvEvent.MPV_EVENT_START_FILE -> {
                    endHandledForCurrentFile = false
                    fileActive = true
                    isBufferingState = true
                    mainHandler.post { listener?.onBufferingChanged(true) }
                }
                MPV.mpvEvent.MPV_EVENT_SEEK -> {
                    isBufferingState = true
                    mainHandler.post { listener?.onBufferingChanged(true) }
                }
                MPV.mpvEvent.MPV_EVENT_FILE_LOADED,
                MPV.mpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    fileActive = true
                    if (!userPaused) {
                        runCatching { mpv.setPropertyBoolean("pause", false) }
                    }
                    isBufferingState = false
                    val paused = runCatching { mpv.getPropertyBoolean("pause") }.getOrNull() ?: false
                    isPlayingState = !paused
                    val w = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
                    val h = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
                    if (w > 0 && h > 0) {
                        videoWidth = w
                        videoHeight = h
                        dispatchVideoSize()
                    }
                    val vc = runCatching { mpv.getPropertyString("video-codec") }.getOrNull().orEmpty()
                    val ac = runCatching { mpv.getPropertyString("audio-codec-name") }.getOrNull().orEmpty()
                    if (vc.isNotBlank()) videoCodecName = vc
                    if (ac.isNotBlank()) audioCodecName = ac
                    val cm = runCatching { mpv.getPropertyString("video-params/colormatrix") }.getOrNull().orEmpty()
                    val decCm = runCatching { mpv.getPropertyString("video-dec-params/colormatrix") }.getOrNull().orEmpty()
                    val gm = runCatching { mpv.getPropertyString("video-params/gamma") }.getOrNull().orEmpty()
                    maybeAutoEnableSoftwareForDv(cm, decCm, gm, videoCodecName)
                    val (audios, subs) = readTracksSafe()
                    mainHandler.post {
                        listener?.onBufferingChanged(false)
                        listener?.onPlayingChanged(isPlayingState)
                        listener?.onCodecChanged(videoCodecName, audioCodecName)
                        listener?.onTracksUpdated(audios, subs)
                    }
                }
                MPV.mpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                    val w = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
                    val h = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
                    if (w > 0 && h > 0) {
                        videoWidth = w
                        videoHeight = h
                        dispatchVideoSize()
                    }
                    val cm = runCatching { mpv.getPropertyString("video-params/colormatrix") }.getOrNull().orEmpty()
                    val decCm = runCatching { mpv.getPropertyString("video-dec-params/colormatrix") }.getOrNull().orEmpty()
                    val gm = runCatching { mpv.getPropertyString("video-params/gamma") }.getOrNull().orEmpty()
                    maybeAutoEnableSoftwareForDv(cm, decCm, gm, videoCodecName)
                }
                MPV.mpvEvent.MPV_EVENT_END_FILE -> {
                    val reasonNode = runCatching { data.get("reason") }.getOrNull()
                    val reasonStr = runCatching { reasonNode?.asString() }.getOrNull().orEmpty()
                    val reasonInt = runCatching { reasonNode?.asInt()?.toInt() }.getOrNull()
                    val err = runCatching { data.get("file_error")?.asString() }.getOrNull().orEmpty()
                    val isError = reasonStr == "error" || reasonInt == 4 || err.isNotBlank()
                    val isEof = reasonStr == "eof" || reasonInt == 0
                    if (isError) {
                        if (trySeekReloadOnEarlyEnd()) return
                        fileActive = false
                        isBufferingState = false
                        isPlayingState = false
                        mainHandler.post {
                            listener?.onBufferingChanged(false)
                            listener?.onPlayingChanged(false)
                            listener?.onError("MPV 播放失败：${err.ifBlank { "无法加载视频流" }}")
                        }
                    } else if (isEof && !endHandledForCurrentFile) {
                        if (trySeekReloadOnEarlyEnd()) return
                        endHandledForCurrentFile = true
                        fileActive = false
                        isBufferingState = false
                        isPlayingState = false
                        mainHandler.post {
                            listener?.onBufferingChanged(false)
                            listener?.onPlayingChanged(false)
                            listener?.onEnded()
                        }
                    }
                }
            }
        }
    }

    fun initializeSafe() {
        if (initialized || destroyed) return
        runCatching {
            val cfgDir = File(context.filesDir, "mpv_config").apply { mkdirs() }.absolutePath
            val cacheDir = File(context.cacheDir, "mpv_cache").apply { mkdirs() }.absolutePath
            initialize(cfgDir, cacheDir)
            mpv.addObserver(eventObserver)
            initialized = true
            setSpeed(pendingSpeed)
            setVolumePercent(pendingVolumePercent)
            setResizeMode(pendingResizeMode)
        }.onFailure {
            Log.e("SolisMpvView", "Failed to initialize libmpv", it)
            mainHandler.post { listener?.onError("MPV 内核初始化失败：${it.localizedMessage ?: "未知错误"}") }
        }
    }

    override fun initOptions() {
        setVo(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) "gpu-next" else "gpu")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        mpv.setOptionString("profile", "fast")
        mpv.setOptionString("idle", "yes")
        mpv.setOptionString("vd-lavc-threads", "0")
        mpv.setOptionString("hwdec", "mediacodec,mediacodec-copy")
        mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        mpv.setOptionString("ao", "audiotrack,opensles")
        mpv.setOptionString("tone-mapping", "auto")
        mpv.setOptionString("hdr-compute-peak", "yes")
        mpv.setOptionString("force-seekable", "yes")
        mpv.setOptionString("stream-lavf-o", "reconnect=1,reconnect_on_network_error=1,reconnect_delay_max=5")
        mpv.setOptionString("demuxer-lavf-probesize", "2097152")
        mpv.setOptionString("demuxer-lavf-analyzeduration", "1.5")
        mpv.setOptionString("demuxer-lavf-o", "extension_picky=0")
        mpv.setOptionString("cache", "yes")
        mpv.setOptionString("cache-pause-initial", "no")
        mpv.setOptionString("cache-pause-wait", "2.0")
        mpv.setOptionString("demuxer-max-bytes", "64MiB")
        mpv.setOptionString("demuxer-max-back-bytes", "32MiB")
        mpv.setOptionString("tls-verify", "no")
        mpv.setOptionString("network-timeout", "30")
        mpv.setOptionString("volume-max", "200")
        mpv.setOptionString("sub-auto", "no")
        mpv.setOptionString("sub-font-size", "42")
        mpv.setOptionString("sub-fonts-dir", "/system/fonts")
        mpv.setOptionString("sub-font", "Noto Sans CJK SC")
        mpv.setOptionString("sub-codepage", "utf8:gb18030:big5")
        mpv.setOptionString("sub-scale-by-window", "yes")
        mpv.setOptionString("sub-border-size", "2.5")
        mpv.setOptionString("alang", "zh,chi,zho,chs,cht,en,eng")
        mpv.setOptionString("slang", "zh,chi,zho,chs,cht,en,eng")
    }

    override fun postInitOptions() {
        mpv.setOptionString("save-position-on-quit", "no")
    }

    override fun observeProperties() {
        mpv.observeProperty("time-pos", MPV.mpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPV.mpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("eof-reached", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("video-params/w", MPV.mpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("video-params/h", MPV.mpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("video-codec", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("audio-codec-name", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("video-params/colormatrix", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("video-dec-params/colormatrix", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("video-params/gamma", MPV.mpvFormat.MPV_FORMAT_STRING)
    }

    private fun isDolbyVisionValue(raw: String?): Boolean {
        val v = raw?.lowercase(Locale.US)?.trim().orEmpty()
        if (v.isEmpty()) return false
        return v.contains("dolby") ||
            v.contains("dovi") ||
            v == "dvhe" ||
            v == "dvh1" ||
            v == "dvav" ||
            v == "dva1" ||
            v == "dav1"
    }

    private fun hwdecOptionForMode(mode: String): String = when (mode) {
        "sw" -> "no"
        else -> "mediacodec,mediacodec-copy"
    }

    private fun maybeAutoEnableSoftwareForDv(vararg values: String?) {
        if (destroyed || !initialized) return
        if (values.none { isDolbyVisionValue(it) }) return
        if (decodeMode == "sw" || userManuallySelectedDecode) return
        decodeMode = "sw"
        runCatching {
            mpv.setPropertyString("hwdec", "no")
            if (!userPaused && fileActive) {
                mpv.setPropertyBoolean("pause", false)
            }
        }
        mainHandler.post { listener?.onDecodeModeChanged("sw") }
    }

    private fun trySeekReloadOnEarlyEnd(): Boolean {
        if (destroyed || !initialized || lastLoadedUrl.isBlank()) return false
        val target = lastSeekTargetMs
        if (target < 0L) return false
        val elapsed = System.currentTimeMillis() - lastSeekWallMs
        if (lastSeekWallMs <= 0L || elapsed > 8_000L) return false
        if (durationMs > 0L && durationMs - target <= 12_000L) return false
        if (seekReloadAttemptedForTarget == target) return false
        seekReloadAttemptedForTarget = target
        mainHandler.post {
            if (!destroyed) {
                reloadCurrentAt(target)
            }
        }
        return true
    }

    private fun reloadCurrentAt(positionMs: Long) {
        if (destroyed || !initialized || lastLoadedUrl.isBlank()) return
        val safeMs = positionMs.coerceAtLeast(0L)
        endHandledForCurrentFile = false
        currentPositionMs = safeMs
        isBufferingState = true
        fileActive = true
        runCatching {
            val ua = lastLoadedUa
            if (!ua.isNullOrBlank()) {
                mpv.setPropertyString("user-agent", ua)
            }
            if (lastLoadedHeaders.isNotEmpty()) {
                val nodes: Array<MPVNode> = lastLoadedHeaders.entries
                    .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                    .map { MPVNode.StringNode("${it.key}: ${it.value}") as MPVNode }
                    .toTypedArray()
                mpv.setPropertyNode("http-header-fields", MPVNode.ArrayNode(nodes))
            } else {
                mpv.setPropertyNode("http-header-fields", MPVNode.ArrayNode(emptyArray()))
            }
            val startStr = if (safeMs > 1_000L) {
                String.format(Locale.US, "%.1f", safeMs / 1000.0)
            } else {
                "none"
            }
            mpv.setPropertyString("start", startStr)
            if (holder.surface?.isValid == true) {
                mpv.command("loadfile", lastLoadedUrl, "replace")
                if (!userPaused) {
                    mpv.setPropertyBoolean("pause", false)
                }
            } else {
                playFile(lastLoadedUrl)
            }
        }.onFailure {
            Log.e("SolisMpvView", "Failed to reload media in libmpv", it)
        }
    }

    fun loadMediaIfChanged(
        nonce: Int,
        url: String,
        userAgent: String?,
        headers: Map<String, String>,
        preferDvMapping: Boolean = false,
        startPositionMs: Long = 0L
    ) {
        if (destroyed || !initialized || url.isBlank()) return
        if (nonce == lastLoadedNonce) return
        userManuallySelectedDecode = false
        lastLoadedNonce = nonce
        lastLoadedUrl = url
        lastLoadedUa = userAgent
        lastLoadedHeaders = headers
        fileActive = true
        lastSeekTargetMs = -1L
        seekReloadAttemptedForTarget = -1L
        endHandledForCurrentFile = false
        userPaused = false
        currentPositionMs = startPositionMs.coerceAtLeast(0L)
        durationMs = 0L
        videoWidth = 0
        videoHeight = 0
        videoCodecName = ""
        audioCodecName = ""
        isBufferingState = true
        runCatching {
            val initialMode = if (preferDvMapping) "sw" else "hw"
            decodeMode = initialMode
            mpv.setPropertyString("hwdec", hwdecOptionForMode(initialMode))
            if (!userAgent.isNullOrBlank()) {
                mpv.setPropertyString("user-agent", userAgent)
            }
            if (headers.isNotEmpty()) {
                val nodes: Array<MPVNode> = headers.entries
                    .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                    .map { MPVNode.StringNode("${it.key}: ${it.value}") as MPVNode }
                    .toTypedArray()
                mpv.setPropertyNode("http-header-fields", MPVNode.ArrayNode(nodes))
            } else {
                mpv.setPropertyNode("http-header-fields", MPVNode.ArrayNode(emptyArray()))
            }
            val startStr = if (startPositionMs > 1_000L) {
                String.format(Locale.US, "%.1f", startPositionMs / 1000.0)
            } else {
                "none"
            }
            mpv.setPropertyString("start", startStr)
            if (holder.surface?.isValid == true) {
                mpv.command("loadfile", url, "replace")
                mpv.setPropertyBoolean("pause", false)
            } else {
                playFile(url)
            }
        }.onFailure {
            Log.e("SolisMpvView", "Failed to load media in libmpv", it)
            mainHandler.post { listener?.onError("MPV 加载失败：${it.localizedMessage ?: "未知错误"}") }
        }
    }

    fun play() {
        if (!initialized || destroyed) return
        userPaused = false
        if (!fileActive && lastLoadedUrl.isNotBlank()) {
            reloadCurrentAt(currentPositionMs)
            isPlayingState = true
            return
        }
        runCatching { mpv.setPropertyBoolean("pause", false) }
        isPlayingState = true
    }

    fun pause() {
        if (!initialized || destroyed) return
        userPaused = true
        runCatching { mpv.setPropertyBoolean("pause", true) }
        isPlayingState = false
    }

    fun stop() {
        if (!initialized || destroyed) return
        fileActive = false
        runCatching { mpv.command("stop") }
        isPlayingState = false
        isBufferingState = false
    }

    fun seekTo(positionMs: Long) {
        if (!initialized || destroyed) return
        val safeMs = positionMs.coerceAtLeast(0L)
        lastSeekTargetMs = safeMs
        lastSeekWallMs = System.currentTimeMillis()
        currentPositionMs = safeMs
        val isIdle = runCatching { mpv.getPropertyBoolean("idle-active") }.getOrNull() == true
        if ((isIdle || !fileActive) && lastLoadedUrl.isNotBlank()) {
            reloadCurrentAt(safeMs)
            return
        }
        val secStr = String.format(Locale.US, "%.3f", safeMs / 1000.0)
        runCatching {
            mpv.command("seek", secStr, "absolute+keyframes")
            if (!userPaused) {
                mpv.setPropertyBoolean("pause", false)
            }
        }
    }

    fun cycleDecodeMode(): String {
        userManuallySelectedDecode = true
        val next = if (decodeMode == "sw") "hw" else "sw"
        decodeMode = next
        if (initialized && !destroyed) {
            runCatching {
                mpv.setPropertyString("hwdec", hwdecOptionForMode(next))
                if (!userPaused && fileActive) {
                    mpv.setPropertyBoolean("pause", false)
                }
            }
        }
        return next
    }

    fun setSpeed(speed: Float) {
        pendingSpeed = speed.coerceIn(0.25f, 4.0f)
        if (!initialized || destroyed) return
        runCatching { mpv.setPropertyDouble("speed", pendingSpeed.toDouble()) }
    }

    fun setVolumePercent(percent: Float) {
        pendingVolumePercent = percent.coerceIn(0f, 200f)
        if (!initialized || destroyed) return
        runCatching { mpv.setPropertyDouble("volume", pendingVolumePercent.toDouble()) }
    }

    fun setResizeMode(modeIndex: Int) {
        pendingResizeMode = modeIndex
        if (!initialized || destroyed) return
        runCatching {
            when (modeIndex) {
                1 -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 1.0)
                }
                2 -> {
                    mpv.setPropertyString("keepaspect", "no")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                else -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
            }
        }
    }

    fun selectAudioTrack(trackId: Int?) {
        if (!initialized || destroyed) return
        runCatching {
            mpv.setPropertyString("aid", trackId?.toString() ?: "auto")
        }
    }

    fun selectSubtitleTrack(trackId: Int?) {
        if (!initialized || destroyed) return
        runCatching {
            mpv.setPropertyString("sid", trackId?.toString() ?: "no")
        }
    }

    fun addExternalSubtitle(filePath: String) {
        if (!initialized || destroyed || filePath.isBlank()) return
        runCatching {
            mpv.command("sub-add", filePath, "select")
            mpv.setPropertyString("sub-visibility", "yes")
            val (audios, subs) = readTracksSafe()
            mainHandler.post { listener?.onTracksUpdated(audios, subs) }
        }
    }

    private fun readTracksSafe(): Pair<List<MpvTrackInfo>, List<MpvTrackInfo>> {
        if (!initialized || destroyed) return emptyList<MpvTrackInfo>() to emptyList()
        return runCatching {
            val arr = mpv.getPropertyNode("track-list")?.asArray() ?: return emptyList<MpvTrackInfo>() to emptyList()
            val audios = mutableListOf<MpvTrackInfo>()
            val subs = mutableListOf<MpvTrackInfo>()
            for (node in arr) {
                val type = node.get("type")?.asString().orEmpty()
                if (type != "audio" && type != "sub") continue
                val id = node.get("id")?.asInt()?.toInt() ?: continue
                val info = MpvTrackInfo(
                    id = id,
                    type = type,
                    title = node.get("title")?.asString().orEmpty(),
                    lang = node.get("lang")?.asString().orEmpty(),
                    codec = node.get("codec")?.asString().orEmpty(),
                    selected = node.get("selected")?.asBoolean() ?: false
                )
                if (type == "audio") audios.add(info) else subs.add(info)
            }
            audios to subs
        }.getOrDefault(emptyList<MpvTrackInfo>() to emptyList())
    }

    private fun dispatchVideoSize() {
        val w = videoWidth
        val h = videoHeight
        if (w > 0 && h > 0) {
            mainHandler.post { listener?.onVideoSizeChanged(w, h) }
        }
    }

    fun destroySafe() {
        if (destroyed) return
        destroyed = true
        listener = null
        if (initialized) {
            runCatching { mpv.removeObserver(eventObserver) }
            runCatching { destroy() }
            initialized = false
        }
    }
}
