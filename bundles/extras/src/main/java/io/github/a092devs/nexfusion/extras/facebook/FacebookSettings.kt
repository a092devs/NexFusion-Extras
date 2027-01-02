// Ported from Loukious/FacebookAppAdsRemover (GPL-3.0).
// https://github.com/Loukious/FacebookAppAdsRemover
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.facebook

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.lang.ref.WeakReference
import kotlin.system.exitProcess

internal object FacebookMediaCapture {
    @Volatile var lastVideoId: String? = null
    @Volatile var lastHdUrl: String? = null
    @Volatile var lastSdUrl: String? = null
    @Volatile var lastAudioUrl: String? = null
    @Volatile var lastIsDashVideo: Boolean = false
    private val activeDownloads = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile private var lastDownloadKey: String? = null
    @Volatile private var lastDownloadAtMs: Long = 0L

    private fun isLikelyVideoUrl(u: String): Boolean {
        val low = u.lowercase()
        if (low.contains(".jpg") || low.contains(".jpeg") || low.contains(".png") || low.contains(".webp") ||
            low.contains("dst-jpg") || low.contains("dst-png") || low.contains("sprite") ||
            low.contains("thumb") || low.contains("scontent.")
        ) return false
        return low.contains(".mp4") || (low.contains("video.") && low.contains("fbcdn.net"))
    }
    private val URL_REGEX = Regex("""https?://[^\s"'<>\\]+""")
    private val REP_REGEX = Regex("""<Representation\b([^>]*)>([\s\S]*?)</Representation>""", RegexOption.IGNORE_CASE)
    private val BASE_URL_REGEX = Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)

    private fun isXheAacUrl(url: String): Boolean {
        val low = url.lowercase()
        if (low.contains("mp4a.40.42") || low.contains("xheaac") || low.contains("usac")) return true
        val efg = Regex("""[?&]efg=([^&]+)""").find(url)?.groupValues?.getOrNull(1) ?: return false
        return runCatching {
            val decoded = String(android.util.Base64.decode(java.net.URLDecoder.decode(efg, "UTF-8"), android.util.Base64.DEFAULT)).lowercase()
            decoded.contains("xheaac") || decoded.contains("usac") || decoded.contains("mp4a.40.42")
        }.getOrDefault(false)
    }

    private fun isAudioOnlyUrl(url: String): Boolean {
        val low = url.lowercase()
        if (low.contains("dash_ln_heaac") ||
            low.contains("heaac") ||
            low.contains("_audio") ||
            low.contains("mime=audio") ||
            low.contains("vbr_aac") ||
            low.contains("audio_only") ||
            low.contains("mp4a")
        ) return true
        // Facebook Reels CDN encodes stream tag in base64 `efg=` query param.
        val efg = Regex("""[?&]efg=([^&]+)""").find(url)?.groupValues?.getOrNull(1) ?: return false
        return runCatching {
            val decoded = String(android.util.Base64.decode(java.net.URLDecoder.decode(efg, "UTF-8"), android.util.Base64.DEFAULT)).lowercase()
            decoded.contains("audio") || decoded.contains("heaac") || decoded.contains("aac")
        }.getOrDefault(false)
    }

    private fun isDashVideoOnlyUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("dash_r2") ||
            low.contains("dash_ln_av1") ||
            low.contains("dash_vp9") ||
            low.contains("dash_h264") ||
            low.contains("bytestart=") ||
            low.contains("v2_dash")
    }

    fun captureFromObject(obj: Any?) {
        if (obj == null) return
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        captureFromObjectInternal(obj, 0, visited)
    }

    private fun captureFromObjectInternal(obj: Any, depth: Int, visited: MutableSet<Any>) {
        if (depth > 3 || !visited.add(obj)) return
        val dump = runCatching { obj.toString() }.getOrNull().orEmpty()
        if (dump.contains("VideoId:") || dump.contains("<MPD") || dump.contains("<BaseURL") || dump.contains(".mp4")) {
            captureFromDump(dump)
        }
        runCatching {
            val allFields = (obj.javaClass.fields + obj.javaClass.declaredFields).distinctBy { "${it.declaringClass.name}.${it.name}" }
            for (f in allFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                f.isAccessible = true
                val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                when (v) {
                    is String -> {
                        if (v.contains("<AdaptationSet", ignoreCase = true) ||
                            v.contains("<Representation", ignoreCase = true) ||
                            v.contains("<BaseURL", ignoreCase = true) ||
                            v.contains("<MPD", ignoreCase = true)
                        ) {
                            captureFromDump(v)
                        } else if (v.startsWith("http") && isAudioOnlyUrl(v)) {
                            val clean = v.replace("&amp;", "&").trim()
                            if (lastAudioUrl.isNullOrBlank() || (isXheAacUrl(lastAudioUrl!!) && !isXheAacUrl(clean))) {
                                lastAudioUrl = clean
                            }
                        }
                    }
                    is android.net.Uri -> {
                        val u = v.toString()
                        if (u.startsWith("http") && isAudioOnlyUrl(u)) {
                            if (lastAudioUrl.isNullOrBlank() || (isXheAacUrl(lastAudioUrl!!) && !isXheAacUrl(u))) {
                                lastAudioUrl = u
                            }
                        } else if (isLikelyVideoUrl(u) && !isDashVideoOnlyUrl(u) && lastAudioUrl.isNullOrBlank()) {
                            lastHdUrl = u
                            if (lastSdUrl == null) lastSdUrl = u
                            lastIsDashVideo = false
                        }
                    }
                    else -> {
                        val cn = v.javaClass.name
                        if (cn.contains("VideoPlayerParams") ||
                            cn.contains("VideoDataSource") ||
                            cn.contains("DashManifest") ||
                            cn.contains("GraphQLVideo") ||
                            cn.contains("VideoData")
                        ) {
                            captureFromObjectInternal(v, depth + 1, visited)
                        }
                    }
                }
            }
        }
    }

    private fun attrValue(attrs: String, name: String): String? =
        Regex("""\b$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)

    private fun qualityRankFromUrl(url: String): Long {
        val low = url.lowercase()
        var score = 0L
        if (low.contains("2160") || low.contains("4k")) score += 4_000_000_000L
        else if (low.contains("1440") || low.contains("2k")) score += 2_000_000_000L
        else if (low.contains("1080") || low.contains("fhd")) score += 1_000_000_000L
        else if (low.contains("720") || low.contains("_hd") || low.contains("hd_") || low.contains("/hd/")) score += 720_000_000L
        else if (low.contains("540")) score += 540_000_000L
        else if (low.contains("480")) score += 480_000_000L
        else if (low.contains("360") || low.contains("_sd")) score += 360_000_000L
        val efg = Regex("""[?&]efg=([^&]+)""").find(url)?.groupValues?.getOrNull(1)
        if (efg != null) {
            runCatching {
                val decoded = String(android.util.Base64.decode(java.net.URLDecoder.decode(efg, "UTF-8"), android.util.Base64.DEFAULT)).lowercase()
                when {
                    decoded.contains("1080") -> score += 108_000L
                    decoded.contains("720") -> score += 72_000L
                    decoded.contains("hd") -> score += 50_000L
                }
                Regex("""(\d+)p""").find(decoded)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { p ->
                    score += p * 100L
                }
            }
        }
        return score
    }

    fun captureFromDump(dump: String) {
        if (dump.isBlank()) return
        val vid = Regex("""VideoId:\s*([A-Za-z0-9_-]+)""").find(dump)?.groupValues?.getOrNull(1)
        data class DashRep(val url: String, val pixels: Long, val bandwidth: Long, val isXhe: Boolean)
        val dashVideoReps = mutableListOf<DashRep>()
        val dashAudioReps = mutableListOf<DashRep>()

        for (m in REP_REGEX.findAll(dump)) {
            val attrs = m.groupValues[1]
            val attrsLow = attrs.lowercase()
            val body = m.groupValues[2]
            val u = BASE_URL_REGEX.find(body)?.groupValues?.getOrNull(1)
                ?.replace("&amp;", "&")?.trim()
                ?.takeIf { it.startsWith("http") } ?: continue
            val w = attrValue(attrs, "width")?.toLongOrNull() ?: 0L
            val h = attrValue(attrs, "height")?.toLongOrNull() ?: 0L
            val bw = attrValue(attrs, "bandwidth")?.toLongOrNull() ?: 0L
            val qLabel = attrValue(attrs, "FBQualityLabel")?.lowercase().orEmpty()
            val labelBonus = Regex("""(\d+)p""").find(qLabel)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val pixels = if (w > 0 && h > 0) w * h else labelBonus * labelBonus
            if (attrsLow.contains("audio") || attrsLow.contains("mp4a") || isAudioOnlyUrl(u)) {
                dashAudioReps += DashRep(u, pixels, bw, isXheAacUrl(u) || attrsLow.contains("mp4a.40.42"))
            } else {
                dashVideoReps += DashRep(u, pixels, bw, false)
            }
        }
        val allBaseUrls = BASE_URL_REGEX.findAll(dump)
            .map { it.groupValues[1].replace("&amp;", "&").trim() }
            .filter { it.startsWith("http") }
            .toList()
        if (dashAudioReps.isEmpty() && dashVideoReps.isEmpty()) {
            for (u in allBaseUrls) {
                if (isAudioOnlyUrl(u)) {
                    dashAudioReps += DashRep(u, 0L, 0L, isXheAacUrl(u))
                } else {
                    dashVideoReps += DashRep(u, qualityRankFromUrl(u), 0L, false)
                }
            }
        }

        // Sort highest resolution first, then highest bitrate — always original/max quality.
        val sortedDashVideo = dashVideoReps.sortedWith(
            compareByDescending<DashRep> { it.pixels }
                .thenByDescending { it.bandwidth }
                .thenByDescending { qualityRankFromUrl(it.url) },
        )
        val sortedDashAudio = dashAudioReps.sortedWith(
            compareBy<DashRep> { it.isXhe }
                .thenByDescending { it.bandwidth },
        )

        val rawUrls = URL_REGEX.findAll(dump)
            .map { it.value.replace("\\u0026", "&").replace("\\/", "/").replace("&amp;", "&").trimEnd(',', ')', ']', '}') }
            .filter { isLikelyVideoUrl(it) }
            .distinct()
            .toList()
        val baseSet = allBaseUrls.toSet()
        // Progressive URLs (not inside DASH <BaseURL>) already contain muxed audio+video.
        val progressiveUrls = rawUrls
            .filter { it !in baseSet && !isAudioOnlyUrl(it) && !isDashVideoOnlyUrl(it) }
            .sortedByDescending { qualityRankFromUrl(it) }

        // Prefer universally-playable AAC-LC / HE-AAC over xHE-AAC (mp4a.40.42 / usac), which many gallery players play silently.
        val igBestAudio = runCatching {
            io.github.a092devs.nexfusion.extras.instagram.download.DashManifest.bestAudioUrl(dump)
        }.getOrNull()
        val nonXheRawAudio = rawUrls.filter { isAudioOnlyUrl(it) && !isXheAacUrl(it) }
        val audioUrl = igBestAudio?.takeIf { !isXheAacUrl(it) }
            ?: sortedDashAudio.firstOrNull { !it.isXhe }?.url
            ?: nonXheRawAudio.firstOrNull()
            ?: igBestAudio
            ?: sortedDashAudio.firstOrNull()?.url
            ?: rawUrls.firstOrNull { isAudioOnlyUrl(it) }

        val pickVideo = progressiveUrls.firstOrNull()
        val pickDashVideo = sortedDashVideo.firstOrNull()?.url
        val bestProgRank = pickVideo?.let { qualityRankFromUrl(it) } ?: -1L
        val bestDashPixels = sortedDashVideo.firstOrNull()?.pixels ?: 0L

        // Prefer DASH video when it has an explicitly higher HD resolution than progressive (e.g. 1080p story/reel).
        val preferDash = pickDashVideo != null && (
            pickVideo == null ||
                (bestDashPixels >= 720L * 720L && bestProgRank < 1_000_000_000L && !audioUrl.isNullOrBlank())
            )
        val chosenVideo = if (preferDash) pickDashVideo else (pickVideo ?: pickDashVideo ?: rawUrls.firstOrNull { !isAudioOnlyUrl(it) })
        if (chosenVideo.isNullOrBlank()) return

        val newVid = vid ?: lastVideoId ?: System.currentTimeMillis().toString()
        if (vid != null && vid != lastVideoId) {
            // New video/reel — clear stale audio URL from previous reel before applying the new one.
            lastAudioUrl = null
        }
        lastVideoId = newVid
        lastHdUrl = chosenVideo
        lastSdUrl = progressiveUrls.lastOrNull()
            ?: sortedDashVideo.lastOrNull()?.url
            ?: chosenVideo
        if (!audioUrl.isNullOrBlank()) lastAudioUrl = audioUrl
        lastIsDashVideo = preferDash || (pickVideo == null)
    }

    fun downloadFromDump(context: Context, dump: String): Boolean {
        captureFromDump(dump)
        if (lastHdUrl.isNullOrBlank() && lastSdUrl.isNullOrBlank()) return false
        downloadLast(context)
        return true
    }

    private fun downloadToFile(url: String, dest: java.io.File) {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            setRequestProperty("User-Agent", "Mozilla/5.0")
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
        }
        conn.inputStream.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        conn.disconnect()
    }

    private fun isXheAacFormat(fmt: android.media.MediaFormat): Boolean {
        val csd0 = runCatching { fmt.getByteBuffer("csd-0") }.getOrNull() ?: return false
        return csd0.remaining() > 16
    }

    /**
     * Decodes xHE-AAC (mp4a.40.42 / USAC) audio via Android's built-in MediaCodec and re-encodes
     * it to universally-playable AAC-LC (mp4a.40.2) inside an M4A container.
     */
    private fun transcodeAudioToAacLc(srcFile: java.io.File, dstFile: java.io.File): Boolean {
        val ex = android.media.MediaExtractor()
        var decoder: android.media.MediaCodec? = null
        var encoder: android.media.MediaCodec? = null
        var muxer: android.media.MediaMuxer? = null
        return try {
            ex.setDataSource(srcFile.absolutePath)
            var inFmt: android.media.MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    ex.selectTrack(i)
                    inFmt = f
                    break
                }
            }
            if (inFmt == null) return false
            val inMime = inFmt.getString(android.media.MediaFormat.KEY_MIME) ?: return false
            val sampleRate = runCatching { inFmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100)
            val channelCount = runCatching { inFmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)

            decoder = android.media.MediaCodec.createDecoderByType(inMime)
            decoder.configure(inFmt, null, null, 0)
            decoder.start()

            val outMime = android.media.MediaFormat.MIMETYPE_AUDIO_AAC
            val encFmt = android.media.MediaFormat.createAudioFormat(outMime, sampleRate, channelCount).apply {
                setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(android.media.MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = android.media.MediaCodec.createEncoderByType(outMime)
            encoder.configure(encFmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = android.media.MediaMuxer(dstFile.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var outTrackIdx = -1
            var muxStarted = false

            val decInfo = android.media.MediaCodec.BufferInfo()
            val encInfo = android.media.MediaCodec.BufferInfo()
            var exDone = false
            var decDone = false
            var encDone = false
            var pcmSamplesWritten = 0L

            while (!encDone) {
                if (!exDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val size = ex.readSampleData(inBuf, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            exDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size, ex.sampleTime.coerceAtLeast(0L), 0)
                            ex.advance()
                        }
                    }
                }
                if (!decDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000)
                    if (outIdx >= 0) {
                        val decBuf = decoder.getOutputBuffer(outIdx)!!
                        var offset = decInfo.offset
                        val end = decInfo.offset + decInfo.size
                        val isEos = (decInfo.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val bytesPerFrame = (2 * channelCount).coerceAtLeast(2)

                        fun drainEncoderOutput() {
                            while (true) {
                                val eOutIdx = encoder.dequeueOutputBuffer(encInfo, 2_000)
                                when {
                                    eOutIdx == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                        if (!muxStarted) {
                                            outTrackIdx = muxer.addTrack(encoder.outputFormat)
                                            muxer.start()
                                            muxStarted = true
                                        }
                                    }
                                    eOutIdx >= 0 -> {
                                        val encOutBuf = encoder.getOutputBuffer(eOutIdx)!!
                                        if (muxStarted && encInfo.size > 0 && (encInfo.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                            encOutBuf.position(encInfo.offset)
                                            encOutBuf.limit(encInfo.offset + encInfo.size)
                                            muxer.writeSampleData(outTrackIdx, encOutBuf, encInfo)
                                        }
                                        if ((encInfo.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                            encDone = true
                                        }
                                        encoder.releaseOutputBuffer(eOutIdx, false)
                                    }
                                    else -> break
                                }
                            }
                        }

                        var retries = 0
                        while (offset < end && retries < 200) {
                            val encInIdx = encoder.dequeueInputBuffer(5_000)
                            if (encInIdx >= 0) {
                                val encInBuf = encoder.getInputBuffer(encInIdx)!!
                                encInBuf.clear()
                                val toCopy = minOf(end - offset, encInBuf.remaining())
                                decBuf.position(offset)
                                decBuf.limit(offset + toCopy)
                                encInBuf.put(decBuf)
                                offset += toCopy
                                val ptsUs = (pcmSamplesWritten * 1_000_000L) / sampleRate.coerceAtLeast(1)
                                pcmSamplesWritten += (toCopy / bytesPerFrame)
                                val flags = if (isEos && offset >= end) {
                                    android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                } else 0
                                encoder.queueInputBuffer(encInIdx, 0, toCopy, ptsUs, flags)
                                retries = 0
                            } else {
                                drainEncoderOutput()
                                retries++
                            }
                        }
                        if (isEos && decInfo.size == 0) {
                            var eosRetries = 0
                            while (eosRetries < 200) {
                                val encInIdx = encoder.dequeueInputBuffer(5_000)
                                if (encInIdx >= 0) {
                                    encoder.queueInputBuffer(encInIdx, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    break
                                }
                                drainEncoderOutput()
                                eosRetries++
                            }
                        }
                        if (isEos) decDone = true
                        decoder.releaseOutputBuffer(outIdx, false)
                    }
                }
                while (true) {
                    val eOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000)
                    when {
                        eOutIdx == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxStarted) {
                                outTrackIdx = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxStarted = true
                            }
                        }
                        eOutIdx >= 0 -> {
                            val encOutBuf = encoder.getOutputBuffer(eOutIdx)!!
                            if (muxStarted && encInfo.size > 0 && (encInfo.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                encOutBuf.position(encInfo.offset)
                                encOutBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(outTrackIdx, encOutBuf, encInfo)
                            }
                            if ((encInfo.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encDone = true
                            }
                            encoder.releaseOutputBuffer(eOutIdx, false)
                        }
                        else -> break
                    }
                }
            }
            muxStarted && dstFile.exists() && dstFile.length() > 1024L
        } catch (err: Throwable) {
            android.util.Log.e("NexFusionFB", "transcodeAudioToAacLc failed", err)
            false
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { ex.release() }
        }
    }

    private fun muxVideoAndAudio(videoFile: java.io.File, audioFile: java.io.File, outFile: java.io.File) {
        val probeEx = android.media.MediaExtractor()
        var effectiveAudioFile = audioFile
        var transcodedFile: java.io.File? = null
        runCatching {
            probeEx.setDataSource(audioFile.absolutePath)
            for (i in 0 until probeEx.trackCount) {
                val f = probeEx.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    if (isXheAacFormat(f)) {
                        val tmpAac = java.io.File(audioFile.parentFile, "nf_aac_${System.currentTimeMillis()}.m4a")
                        if (transcodeAudioToAacLc(audioFile, tmpAac)) {
                            transcodedFile = tmpAac
                            effectiveAudioFile = tmpAac
                        } else {
                            tmpAac.delete()
                        }
                    }
                    break
                }
            }
        }
        runCatching { probeEx.release() }

        val videoEx = android.media.MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val audioEx = android.media.MediaExtractor().apply { setDataSource(effectiveAudioFile.absolutePath) }
        val muxer = android.media.MediaMuxer(outFile.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            var vTrackIdx = -1
            var vFmt: android.media.MediaFormat? = null
            for (i in 0 until videoEx.trackCount) {
                val f = videoEx.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    videoEx.selectTrack(i)
                    vFmt = f
                    vTrackIdx = muxer.addTrack(f)
                    break
                }
            }
            var aTrackIdx = -1
            for (i in 0 until audioEx.trackCount) {
                val f = audioEx.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioEx.selectTrack(i)
                    aTrackIdx = muxer.addTrack(f)
                    break
                }
            }
            if (vTrackIdx < 0 || aTrackIdx < 0 || vFmt == null) {
                error("Missing video/audio track (v=$vTrackIdx a=$aTrackIdx)")
            }
            muxer.start()
            val buf = java.nio.ByteBuffer.allocate(1024 * 1024)
            val info = android.media.MediaCodec.BufferInfo()

            fun copyTrack(ex: android.media.MediaExtractor, trackIdx: Int, isAudio: Boolean) {
                var lastPts = 0L
                while (true) {
                    buf.clear()
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) break
                    val sampleTime = ex.sampleTime
                    if (sampleTime < 0) {
                        ex.advance()
                        continue
                    }
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = if (sampleTime >= lastPts) sampleTime else lastPts
                    lastPts = info.presentationTimeUs
                    info.flags = if (isAudio) ex.sampleFlags else (ex.sampleFlags and android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(trackIdx, buf, info)
                    ex.advance()
                }
            }
            copyTrack(videoEx, vTrackIdx, isAudio = false)
            copyTrack(audioEx, aTrackIdx, isAudio = true)
        } finally {
            runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { videoEx.release() }
            runCatching { audioEx.release() }
            runCatching { transcodedFile?.delete() }
        }
    }

    private fun fileHasAudioTrack(file: java.io.File): Boolean {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).any { i ->
                ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { ex.release() }
        }
    }

    private fun fileHasXheAacAudio(file: java.io.File): Boolean {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).any { i ->
                val f = ex.getTrackFormat(i)
                f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true &&
                    isXheAacFormat(f)
            }
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { ex.release() }
        }
    }

    fun downloadLast(context: Context) {
        val url = lastHdUrl ?: lastSdUrl
        val audioUrl = lastAudioUrl
        android.util.Log.i("NexFusionFB", "downloadLast vid=$lastVideoId dash=$lastIsDashVideo url=$url audio=$audioUrl")
        if (url.isNullOrBlank()) {
            Toast.makeText(context, "Play a Facebook video or reel first", Toast.LENGTH_SHORT).show()
            return
        }
        val fileName = "fb_${lastVideoId ?: System.currentTimeMillis()}.mp4"
        val now = android.os.SystemClock.uptimeMillis()
        if (fileName == lastDownloadKey && now - lastDownloadAtMs < 4000L) return
        if (!activeDownloads.add(fileName)) return
        lastDownloadKey = fileName
        lastDownloadAtMs = now

        val hasSeparateAudio = !audioUrl.isNullOrBlank() && audioUrl != url
        if (hasSeparateAudio) {
            val appCtx = context.applicationContext
            Toast.makeText(context, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
            Thread {
                val tmpDir = appCtx.cacheDir
                val vFile = java.io.File(tmpDir, "nf_v_${System.currentTimeMillis()}.mp4")
                val aFile = java.io.File(tmpDir, "nf_a_${System.currentTimeMillis()}.m4a")
                val outDir = java.io.File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "NexFusion/Facebook",
                ).apply { mkdirs() }
                val outFile = java.io.File(outDir, fileName)
                runCatching {
                    downloadToFile(url, vFile)
                    if (fileHasAudioTrack(vFile)) {
                        if (fileHasXheAacAudio(vFile)) {
                            // Already muxed, but uses xHE-AAC — transcode audio track to AAC-LC for compatibility.
                            muxVideoAndAudio(vFile, vFile, outFile)
                        } else {
                            vFile.copyTo(outFile, overwrite = true)
                        }
                    } else {
                        downloadToFile(audioUrl!!, aFile)
                        muxVideoAndAudio(vFile, aFile, outFile)
                    }
                    android.media.MediaScannerConnection.scanFile(appCtx, arrayOf(outFile.absolutePath), arrayOf("video/mp4"), null)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(appCtx, "Saved $fileName to Download/NexFusion/Facebook", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { err ->
                    android.util.Log.e("NexFusionFB", "download/mux failed, falling back to DownloadManager", err)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        enqueueSingle(appCtx, url, fileName)
                    }
                }.also {
                    vFile.delete()
                    aFile.delete()
                    activeDownloads.remove(fileName)
                }
            }.start()
            return
        }
        enqueueSingle(context, url, fileName)
        mainHandlerClear(fileName)
    }

    private fun mainHandlerClear(fileName: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            activeDownloads.remove(fileName)
        }, 4000L)
    }

    private fun enqueueSingle(context: Context, url: String, fileName: String) {
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("Downloading Facebook video")
                .addRequestHeader("User-Agent", "Mozilla/5.0")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NexFusion/Facebook/$fileName")
            dm.enqueue(req)
            Toast.makeText(context, "Downloading $fileName to Download/NexFusion/Facebook", Toast.LENGTH_SHORT).show()
        }.onFailure {
            android.util.Log.e("NexFusionFB", "downloadLast failed", it)
            Toast.makeText(context, "Download failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

internal object FacebookPrefs {
    private const val PREFS_NAME = "nexfusion_facebook_prefs"

    private fun init(context: Context): android.content.SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
            io.github.a092devs.nexfusion.extras.common.SafeModeGuard.attach(
                context = context,
                namespace = "facebook",
                appPrefs = it,
            ) { activity -> FacebookSettingsDialog.show(activity) }
        }

    fun getBool(context: Context, key: String, defaultValue: Boolean): Boolean {
        val sp = init(context)
        if (io.github.a092devs.nexfusion.extras.common.SafeModeGuard.isSafeMode("facebook")) return false
        return sp.getBoolean(key, defaultValue)
    }

    fun putBool(context: Context, key: String, value: Boolean) {
        val sp = init(context)
        io.github.a092devs.nexfusion.extras.common.SafeModeGuard.recordToggleChange(
            context = context,
            namespace = "facebook",
            prefKey = key,
            oldValue = sp.getBoolean(key, false),
            newValue = value,
            label = key,
        )
        sp.edit().putBoolean(key, value).apply()
    }
}

internal object FacebookFeatureState {
    @Volatile var adsNewsFeed = true
    @Volatile var adsStories = true
    @Volatile var adsReels = true
    @Volatile var adsMarketplace = true
    @Volatile var adsGame = true
    @Volatile var adsOptOut = true

    @Volatile var feedSuggestions = false
    @Volatile var feedPymk = false
    @Volatile var feedReels = false
    @Volatile var feedThreads = false
    @Volatile var feedStories = false
    @Volatile var feedAiContent = false
    @Volatile var feedSuggestedReels = false
    @Volatile var storiesHideTray = false
    @Volatile var storiesHideSuggested = false
    @Volatile var storiesHideSeen = false

    @Volatile var dlReels = true
    @Volatile var dlStories = true
    @Volatile var dlFeedMedia = true

    @Volatile var navHideReels = false
    @Volatile var navHideMarketplace = false
    @Volatile var navHideGames = false
    @Volatile var feedNoAutoRefresh = false
    @Volatile var backExits = false
    @Volatile var hideAffiliateLinks = false
    @Volatile var disableAutoPlay = false

    @Volatile var cleanUrls = true
    @Volatile var externalBrowser = false
    @Volatile var allowScreenshots = false
    @Volatile var noHdr = false
    @Volatile var amoledDark = false
    @Volatile var backgroundPlayback = false

    fun syncFromPrefs(context: Context) {
        adsNewsFeed = FacebookPrefs.getBool(context, "fb_ads_news_feed", adsNewsFeed)
        adsStories = FacebookPrefs.getBool(context, "fb_ads_stories", adsStories)
        adsReels = FacebookPrefs.getBool(context, "fb_ads_reels", adsReels)
        adsMarketplace = FacebookPrefs.getBool(context, "fb_ads_marketplace", adsMarketplace)
        adsGame = FacebookPrefs.getBool(context, "fb_ads_game", adsGame)
        adsOptOut = FacebookPrefs.getBool(context, "fb_ads_opt_out", adsOptOut)

        feedSuggestions = FacebookPrefs.getBool(context, "fb_feed_suggestions", feedSuggestions)
        feedPymk = FacebookPrefs.getBool(context, "fb_feed_pymk", feedPymk)
        feedReels = FacebookPrefs.getBool(context, "fb_feed_reels", feedReels)
        feedThreads = FacebookPrefs.getBool(context, "fb_feed_threads", feedThreads)
        feedStories = FacebookPrefs.getBool(context, "fb_feed_stories", feedStories)
        feedAiContent = FacebookPrefs.getBool(context, "fb_feed_ai", feedAiContent)
        feedSuggestedReels = FacebookPrefs.getBool(context, "fb_feed_suggested_reels", feedSuggestedReels)
        storiesHideTray = FacebookPrefs.getBool(context, "fb_stories_hide_tray", storiesHideTray)
        storiesHideSuggested = FacebookPrefs.getBool(context, "fb_stories_hide_suggested", storiesHideSuggested)
        storiesHideSeen = FacebookPrefs.getBool(context, "fb_stories_hide_seen", storiesHideSeen)

        dlReels = FacebookPrefs.getBool(context, "fb_dl_reels", dlReels)
        dlStories = FacebookPrefs.getBool(context, "fb_dl_stories", dlStories)
        dlFeedMedia = FacebookPrefs.getBool(context, "fb_dl_feed", dlFeedMedia)

        navHideReels = FacebookPrefs.getBool(context, "fb_nav_hide_reels", navHideReels)
        navHideMarketplace = FacebookPrefs.getBool(context, "fb_nav_hide_marketplace", navHideMarketplace)
        navHideGames = FacebookPrefs.getBool(context, "fb_nav_hide_games", navHideGames)
        feedNoAutoRefresh = FacebookPrefs.getBool(context, "fb_feed_no_auto_refresh", feedNoAutoRefresh)
        backExits = FacebookPrefs.getBool(context, "fb_back_exits", backExits)
        hideAffiliateLinks = FacebookPrefs.getBool(context, "fb_hide_affiliate", hideAffiliateLinks)
        disableAutoPlay = FacebookPrefs.getBool(context, "fb_disable_autoplay", disableAutoPlay)

        cleanUrls = FacebookPrefs.getBool(context, "fb_clean_urls", cleanUrls)
        externalBrowser = FacebookPrefs.getBool(context, "fb_external_browser", externalBrowser)
        allowScreenshots = FacebookPrefs.getBool(context, "fb_allow_screenshots", allowScreenshots)
        noHdr = FacebookPrefs.getBool(context, "fb_no_hdr", noHdr)
        amoledDark = FacebookPrefs.getBool(context, "fb_amoled_dark", amoledDark)
        backgroundPlayback = FacebookPrefs.getBool(context, "fb_background_playback", backgroundPlayback)
    }
}

internal object FacebookSettingsDialog {
    private var activeDialogRef: WeakReference<AlertDialog>? = null

    fun show(context: Context) {
        val prev = activeDialogRef?.get()
        if (prev != null && prev.isShowing) return
        val ctx = (context as? Activity) ?: context
        FacebookFeatureState.syncFromPrefs(ctx)

        val isDark = (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) Color.parseColor("#18191A") else Color.parseColor("#F0F2F5")
        val cardColor = if (isDark) Color.parseColor("#242526") else Color.WHITE
        val textColor = if (isDark) Color.parseColor("#E4E6EB") else Color.parseColor("#050505")
        val subColor = if (isDark) Color.parseColor("#B0B3B8") else Color.parseColor("#65676B")
        val accentColor = Color.parseColor("#1877F2")

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            ctx.resources.displayMetrics,
        ).toInt()

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(dp(16), dp(16), dp(16), dp(14))
        }

        val titleTv = TextView(ctx).apply {
            text = "NexFusion"
            setTextColor(textColor)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        val subtitleTv = TextView(ctx).apply {
            text = "Facebook Ad Remover, Feed Filters & Tweaks"
            setTextColor(subColor)
            textSize = 12f
            setPadding(0, dp(2), 0, dp(12))
        }
        root.addView(titleTv)
        root.addView(subtitleTv)

        val searchBox = EditText(ctx).apply {
            hint = "Search features..."
            setHintTextColor(subColor)
            setTextColor(textColor)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(12).toFloat()
            }
        }
        root.addView(
            io.github.a092devs.nexfusion.extras.shared.SearchClearHelper.wrap(searchBox, subColor),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10) },
        )

        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
        }
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))

        data class RowEntry(val title: String, val desc: String, val row: LinearLayout)
        val allRows = mutableListOf<RowEntry>()

        fun makeCard(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }

        val fbSections = mutableListOf<Triple<TextView, LinearLayout, MutableList<Pair<String, View>>>>()
        val cardToRows = HashMap<LinearLayout, MutableList<Pair<String, View>>>()

        fun addSection(title: String): LinearLayout {
            val hdr = TextView(ctx).apply {
                text = title
                setTextColor(accentColor)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(4), dp(10), dp(4), dp(4))
            }
            list.addView(hdr)
            val card = makeCard()
            list.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            val secRows = mutableListOf<Pair<String, View>>()
            fbSections += Triple(hdr, card, secRows)
            cardToRows[card] = secRows
            return card
        }

        fun addRow(
            card: LinearLayout,
            key: String,
            title: String,
            desc: String,
            initial: Boolean,
            onChange: (Boolean) -> Unit,
        ) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
            }
            val tView = TextView(ctx).apply {
                text = title
                setTextColor(textColor)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }
            val dView = TextView(ctx).apply {
                text = desc
                setTextColor(subColor)
                textSize = 11.5f
            }
            textCol.addView(tView)
            textCol.addView(dView)
            row.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val sw = Switch(ctx).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, checked ->
                    FacebookPrefs.putBool(ctx, key, checked)
                    onChange(checked)
                }
            }
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            card.addView(row)
            cardToRows[card]?.add(title.lowercase() to row)
            allRows += RowEntry(title.lowercase(), desc.lowercase(), row)
        }

        val adsCard = addSection("ADS & SPONSORED")
        addRow(adsCard, "fb_ads_news_feed", "Hide News Feed ads", "Remove sponsored posts and ad units in News Feed", FacebookFeatureState.adsNewsFeed) { FacebookFeatureState.adsNewsFeed = it }
        addRow(adsCard, "fb_ads_stories", "Hide Stories ads", "Block sponsored ads inside Stories viewer", FacebookFeatureState.adsStories) { FacebookFeatureState.adsStories = it }
        addRow(adsCard, "fb_ads_reels", "Hide Reels ads", "Remove sponsored ads in Reels", FacebookFeatureState.adsReels) { FacebookFeatureState.adsReels = it }
        addRow(adsCard, "fb_ads_marketplace", "Hide Marketplace ads", "Remove sponsored listings in Marketplace", FacebookFeatureState.adsMarketplace) { FacebookFeatureState.adsMarketplace = it }
        addRow(adsCard, "fb_ads_game", "Hide in-app Game ads", "Block ads inside Facebook Instant Games", FacebookFeatureState.adsGame) { FacebookFeatureState.adsGame = it }
        addRow(adsCard, "fb_ads_opt_out", "Spoof ad-free session", "Tell Facebook an ad-free session is active", FacebookFeatureState.adsOptOut) { FacebookFeatureState.adsOptOut = it }

        val feedCard = addSection("FEED & STORIES")
        addRow(feedCard, "fb_feed_suggestions", "Hide Suggested for you", "Filter suggested posts from News Feed", FacebookFeatureState.feedSuggestions) { FacebookFeatureState.feedSuggestions = it }
        addRow(feedCard, "fb_feed_pymk", "Hide People you may know", "Remove friend suggestion cards", FacebookFeatureState.feedPymk) { FacebookFeatureState.feedPymk = it }
        addRow(feedCard, "fb_feed_reels", "Hide Reels in feed", "Remove Reels carousels from News Feed", FacebookFeatureState.feedReels) { FacebookFeatureState.feedReels = it }
        addRow(feedCard, "fb_feed_threads", "Hide Threads promos", "Remove Threads cross-promotion cards", FacebookFeatureState.feedThreads) { FacebookFeatureState.feedThreads = it }
        addRow(feedCard, "fb_feed_stories", "Hide Stories in feed", "Remove in-feed multi-story blocks", FacebookFeatureState.feedStories) { FacebookFeatureState.feedStories = it }
        addRow(feedCard, "fb_feed_ai", "Hide AI-generated content", "Filter AI content cards from News Feed", FacebookFeatureState.feedAiContent) { FacebookFeatureState.feedAiContent = it }
        addRow(feedCard, "fb_feed_suggested_reels", "Hide suggested reels", "Remove suggested Reels blocks in feed and Reels tab", FacebookFeatureState.feedSuggestedReels) { FacebookFeatureState.feedSuggestedReels = it }
        addRow(feedCard, "fb_hide_affiliate", "Hide affiliate links", "Strip and hide shopping/affiliate link promos", FacebookFeatureState.hideAffiliateLinks) { FacebookFeatureState.hideAffiliateLinks = it }
        addRow(feedCard, "fb_stories_hide_tray", "Hide Stories tray", "Hide the top Stories bar on News Feed", FacebookFeatureState.storiesHideTray) { FacebookFeatureState.storiesHideTray = it }
        addRow(feedCard, "fb_stories_hide_suggested", "Hide suggested stories", "Remove suggested stories and PYMK cards from the Stories tray", FacebookFeatureState.storiesHideSuggested) { FacebookFeatureState.storiesHideSuggested = it }
        addRow(feedCard, "fb_stories_hide_seen", "Hide seen story status", "View stories without marking them as seen", FacebookFeatureState.storiesHideSeen) { FacebookFeatureState.storiesHideSeen = it }

        val dlCard = addSection("DOWNLOADS")
        addRow(dlCard, "fb_dl_reels", "Download Reels", "Unlock and add Download in Reels menu / sidebar", FacebookFeatureState.dlReels) { FacebookFeatureState.dlReels = it }
        addRow(dlCard, "fb_dl_stories", "Download Stories", "Unlock Save / Download in any story menu", FacebookFeatureState.dlStories) { FacebookFeatureState.dlStories = it }
        addRow(dlCard, "fb_dl_feed", "Download Feed videos & photos", "Add Download option to post 3-dot menus", FacebookFeatureState.dlFeedMedia) { FacebookFeatureState.dlFeedMedia = it }

        val navCard = addSection("NAVIGATION & BEHAVIOR")
        addRow(navCard, "fb_nav_hide_reels", "Hide Reels tab", "Hide Reels icon from navigation bar", FacebookFeatureState.navHideReels) { FacebookFeatureState.navHideReels = it }
        addRow(navCard, "fb_nav_hide_marketplace", "Hide Marketplace tab", "Hide Marketplace icon from navigation bar", FacebookFeatureState.navHideMarketplace) { FacebookFeatureState.navHideMarketplace = it }
        addRow(navCard, "fb_nav_hide_games", "Hide Games tab", "Hide Games icon from navigation bar", FacebookFeatureState.navHideGames) { FacebookFeatureState.navHideGames = it }
        addRow(navCard, "fb_feed_no_auto_refresh", "Disable feed auto-refresh", "Prevent News Feed from auto-reloading on resume", FacebookFeatureState.feedNoAutoRefresh) { FacebookFeatureState.feedNoAutoRefresh = it }
        addRow(navCard, "fb_disable_autoplay", "Disable video autoplay", "Stop videos from auto-playing in feed", FacebookFeatureState.disableAutoPlay) { FacebookFeatureState.disableAutoPlay = it }
        addRow(navCard, "fb_back_exits", "Back exits on News Feed", "Pressing Back on feed exits instead of scrolling up", FacebookFeatureState.backExits) { FacebookFeatureState.backExits = it }

        val mediaCard = addSection("LINKS, PRIVACY & APPEARANCE")
        addRow(mediaCard, "fb_clean_urls", "Clean tracking URLs", "Unwrap l.php redirects and strip fbclid", FacebookFeatureState.cleanUrls) { FacebookFeatureState.cleanUrls = it }
        addRow(mediaCard, "fb_external_browser", "Open links in external browser", "Bypass Facebook in-app browser for external links", FacebookFeatureState.externalBrowser) { FacebookFeatureState.externalBrowser = it }
        addRow(mediaCard, "fb_allow_screenshots", "Allow screenshots", "Remove FLAG_SECURE across Facebook screens", FacebookFeatureState.allowScreenshots) { FacebookFeatureState.allowScreenshots = it }
        addRow(mediaCard, "fb_no_hdr", "Disable HDR playback", "Show HDR videos and photos in SDR", FacebookFeatureState.noHdr) { FacebookFeatureState.noHdr = it }
        addRow(mediaCard, "fb_amoled_dark", "AMOLED black theme", "Use true black backgrounds in dark mode", FacebookFeatureState.amoledDark) { FacebookFeatureState.amoledDark = it }
        addRow(mediaCard, "fb_background_playback", "Background video playback", "Keep playing videos when switching apps", FacebookFeatureState.backgroundPlayback) { FacebookFeatureState.backgroundPlayback = it }

        fbSections.sortBy { it.first.text.toString().lowercase() }
        for ((hdr, card, secRows) in fbSections) {
            list.removeView(hdr)
            list.removeView(card)
            list.addView(hdr)
            list.addView(card)
            card.removeAllViews()
            secRows.sortedBy { it.first }.forEach { (_, row) -> card.addView(row) }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim()?.lowercase().orEmpty()
                for (entry in allRows) {
                    entry.row.visibility = if (q.isEmpty() || entry.title.contains(q) || entry.desc.contains(q)) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val btnScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val btnBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        lateinit var dialog: AlertDialog
        val closeBtn = TextView(ctx).apply {
            text = "Close"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(20).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(ctx).apply {
            text = "Restart App"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                setColor(accentColor)
                cornerRadius = dp(20).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10) }
            setOnClickListener {
                Toast.makeText(ctx, "Restarting…", Toast.LENGTH_SHORT).show()
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(launch)
                }
                (ctx as? Activity)?.finishAffinity()
                exitProcess(0)
            }
        }
        btnBar.addView(closeBtn)
        btnBar.addView(restartBtn)
        btnScroll.addView(btnBar)
        root.addView(btnScroll)

        dialog = AlertDialog.Builder(ctx)
            .setView(root)
            .create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(18).toFloat()
        })
        activeDialogRef = WeakReference(dialog)
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}
