package eu.kanade.tachiyomi.animeextension.en.anikoto.video

import eu.kanade.tachiyomi.animeextension.en.anikoto.AnikotoLog
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A local HTTP proxy server that serves rewritten m3u8 playlists + PNG-stripped segments.
 *
 * Per MEMORY/research/apk-reference/02-video-pipeline-and-proxy.md §5 + ADR 03 point 7.
 *
 * Design:
 * - Raw `java.net.ServerSocket` on 127.0.0.1:0 (OS-assigned port).
 * - Index-based URL scheme using STREAM INDEX (not audioType) to avoid collisions:
 *   `/variant/{streamIndex}/{quality}.m3u8` → build-from-scratch media playlist
 *   `/seg/{streamIndex}/{quality}/{index}`   → fetch upstream, strip PNG, serve
 *   `/sub/{streamIndex}/{subIndex}`          → subtitle passthrough (with proper headers)
 *   `/audio/{streamIndex}/{trackIndex}.m3u8` → ★ session 65: HLS audio rendition playlist (rewritten)
 *   `/aseg/{streamIndex}/{trackIndex}/{n}`   → ★ session 65: audio rendition segment
 *   `/amap/{streamIndex}/{trackIndex}`       → ★ session 65: audio rendition init segment (#EXT-X-MAP)
 *   `/atrack/{streamIndex}/{trackIndex}`     → ★ session 65: direct audio file passthrough
 * - LRU segment cache (200 entries) + prefetch (configurable %, generation-cancellable).
 * - ★ session 65: SELF-HEALING segment URLs (yuzono/anikototheme parity) — when a segment
 *   fetch fails, the variant playlist (and, failing that, the MASTER playlist) is re-fetched
 *   and the segment list re-minted in place, so long downloads survive expiring CDN URLs.
 *   A 2-minute proactive refresh keeps URLs fresh before they expire.
 * - ★ session 65: multi-episode support — the server no longer assumes it is the only one
 *   alive; Anikoto.kt keeps a per-episode registry of these servers, so concurrent
 *   downloads of different episodes each get their own instance.
 * - Idle auto-stop after 10 minutes.
 */
class LocalProxyServer(
    private val fetchClient: OkHttpClient,
    private val segmentHeaders: Headers,
    private val webViewFetcher: WebViewFetcher? = null,
) {
    companion object {
        private const val IDLE_TIMEOUT_MS = 600_000L
        private const val MAX_CACHE_ENTRIES = 200 // ★ increased from 50 → 200 (enough for full episode)
        private const val SOCKET_TIMEOUT_MS = 120_000
        private const val PREFETCH_CAP = 5
        // ★ session 65: proactive variant refresh cadence (segment URLs can expire mid-download).
        private const val VARIANT_REFRESH_INTERVAL_MS = 120_000L
        // ★ session 65: how long a caller waits for another thread's in-flight variant refresh.
        private const val REFRESH_WAIT_MAX_MS = 10_000L
        // ★ session 65: audio rendition playlist cache TTL.
        private const val AUDIO_PLAYLIST_TTL_MS = 120_000L
        private const val AUDIO_PLAYLIST_WAIT_MS = 10_000L
        // ★ session 29: DESKTOP Chrome UA (not mobile). cdn.mewstream.buzz WAF rejects mobile UAs.
        // Matches the reference Next.js project's UA exactly (proven working).
        private const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private val QUALITY_LADDER = intArrayOf(144, 240, 360, 480, 720, 1080, 1440, 2160)
    }

    /** ★ session 65: mutable, refreshable segment list for one (stream × quality) variant. */
    class VariantState(
        @Volatile var segments: List<SegmentInfo>,
        @Volatile var refreshedAtMs: Long = System.currentTimeMillis(),
    ) {
        val refreshInProgress = AtomicBoolean(false)
    }

    /** ★ session 65: cached parse of one audio rendition playlist. */
    private class AudioPlaylistState(
        @Volatile var segments: List<String>,
        @Volatile var initUrl: String?, // #EXT-X-MAP:URI (init segment), if present
        @Volatile var originalLines: List<String>,
        @Volatile var fetchedAtMs: Long,
    ) {
        val fetchInProgress = AtomicBoolean(false)
    }

    private var serverSocket: ServerSocket? = null
    private var playlist: Playlist? = null
    var prefetchCount: Int = 10 // percentage of total segments to prefetch ahead
    /** ★ session 65: public — the owner lookup in Anikoto.resolveVideo matches videoUrl
     *  prefixes against each registered server's base URL. */
    var baseUrl: String = ""
        private set

    private val running = AtomicBoolean(false)
    private val lastActivity = AtomicLong(System.currentTimeMillis())
    private val prefetchGeneration = AtomicLong(0)

    // LRU segment cache: key = "{streamIndex}/{quality}/{index}" or "a/{si}/{ti}/{n}" (audio)
    private val segmentCache = ConcurrentHashMap<String, ByteArray>()
    private val cacheOrder = Collections.synchronizedList(mutableListOf<String>())
    private val fetching = ConcurrentHashMap<String, Boolean>()

    // ★ session 65: self-healing state
    private val variantStates = ConcurrentHashMap<String, VariantState>() // key "$si/$quality"
    private val audioPlaylistStates = ConcurrentHashMap<String, AudioPlaylistState>() // key "$si/$ti"

    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "AnikotoProxy-Worker").apply { isDaemon = true }
    }
    private var acceptThread: Thread? = null
    private var idleThread: Thread? = null

    /** Set the in-memory playlist before calling [start]. */
    fun setPlaylist(p: Playlist) {
        this.playlist = p
    }

    /** Start the server. Returns the base URL (e.g. "http://127.0.0.1:12345"). */
    fun start(): String {
        if (running.get()) return baseUrl
        val sock = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        serverSocket = sock
        baseUrl = "http://127.0.0.1:${sock.localPort}"
        running.set(true)
        lastActivity.set(System.currentTimeMillis())

        acceptThread = Thread({ acceptLoop() }, "AnikotoProxy-Accept").apply { isDaemon = true; start() }
        idleThread = Thread({ idleMonitor() }, "AnikotoProxy-Idle").apply { isDaemon = true; start() }
        AnikotoLog.i("Proxy started at $baseUrl (prefetch=$prefetchCount%, cache=$MAX_CACHE_ENTRIES)")
        return baseUrl
    }

    /** Stop the server and release all resources. */
    fun stop() {
        if (!running.getAndSet(false)) return
        try { serverSocket?.close() } catch (_: Exception) {}
        acceptThread?.interrupt()
        executor.shutdownNow()
        segmentCache.clear()
        cacheOrder.clear()
        fetching.clear()
        variantStates.clear()
        audioPlaylistStates.clear()
        prefetchGeneration.incrementAndGet()
        AnikotoLog.i("Proxy stopped ($baseUrl)")
    }

    /** ★ session 65: for the per-episode proxy registry (idle eviction + liveness checks). */
    fun isRunning(): Boolean = running.get()

    /** ★ session 65: milliseconds since the last client request. */
    fun idleMs(): Long = System.currentTimeMillis() - lastActivity.get()

    /** Cancel in-flight prefetches (call on quality switch). */
    fun onQualitySwitch() {
        prefetchGeneration.incrementAndGet()
    }

    /** Get the proxied subtitle track URLs for a given stream index. */
    fun getSubtitleTracks(streamIndex: Int): List<eu.kanade.tachiyomi.animesource.model.Track> {
        val p = playlist ?: return emptyList()
        if (streamIndex < 0 || streamIndex >= p.streams.size) return emptyList()
        val stream = p.streams[streamIndex]
        return stream.subtitles.mapIndexed { i, sub ->
            // ★ Track(url, lang) — the second param is the DISPLAY LABEL (e.g., "English"),
            // NOT the ISO code. The reference v16.4 uses the label, not ISO code.
            eu.kanade.tachiyomi.animesource.model.Track(
                "$baseUrl/sub/$streamIndex/$i",
                sub.label,
            )
        }
    }

    /**
     * ★ session 65: get the proxied AUDIO track URLs for a given stream index —
     * the player-visible multi-audio surface (Video.audioTracks).
     * HLS renditions (m3u8) are proxied through /audio/…; direct files through /atrack/….
     * Both are same-origin and header-free from the player's point of view.
     *
     * ★ session 67: [playlistOnly] — HLS renditions are now BAKED into the /master/
     * playlist (internal mpv tracks, default-selectable), so only DIRECT-FILE tracks
     * are handed to the app as external audio. Passing playlistOnly=true returns just
     * those (prevents each language appearing twice in the player).
     */
    fun getAudioTracks(streamIndex: Int, playlistOnly: Boolean = false): List<eu.kanade.tachiyomi.animesource.model.Track> {
        val p = playlist ?: return emptyList()
        if (streamIndex < 0 || streamIndex >= p.streams.size) return emptyList()
        val stream = p.streams[streamIndex]
        // ★ original indices must be preserved — the /audio/ + /atrack/ routes index into
        // stream.audioTracks, so filter AFTER pairing (i, track), never before.
        return stream.audioTracks
            .mapIndexed { i, track -> i to track }
            .filter { (_, track) -> !playlistOnly || !track.isPlaylist }
            .map { (i, track) ->
                val url = if (track.isPlaylist) {
                    "$baseUrl/audio/$streamIndex/$i.m3u8"
                } else {
                    "$baseUrl/atrack/$streamIndex/$i"
                }
                eu.kanade.tachiyomi.animesource.model.Track(url, track.label)
            }
    }

    private fun acceptLoop() {
        val sock = serverSocket ?: return
        while (running.get()) {
            try {
                val client = sock.accept()
                client.soTimeout = SOCKET_TIMEOUT_MS
                executor.execute { handleClient(client) }
            } catch (e: Exception) {
                if (running.get()) AnikotoLog.e("accept error", e)
            }
        }
    }

    private fun idleMonitor() {
        while (running.get()) {
            try {
                Thread.sleep(5000)
                if (System.currentTimeMillis() - lastActivity.get() > IDLE_TIMEOUT_MS) {
                    AnikotoLog.i("Idle timeout — stopping ($baseUrl)")
                    stop()
                    break
                }
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            lastActivity.set(System.currentTimeMillis())
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            // Read request line
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 3 || parts[0] != "GET") {
                sendError(output, 405, "Method Not Allowed")
                return
            }
            val path = parts[1]
            // Drain headers
            while (true) {
                val headerLine = readLine(input) ?: break
                if (headerLine.isEmpty()) break
            }
            routeRequest(path, output)
        } catch (e: Exception) {
            AnikotoLog.e("handleClient error", e)
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun routeRequest(path: String, output: OutputStream) {
        try {
            val clean = path.trim('/').removeSuffix(".m3u8")
            val segments = clean.split("/")
            when {
                segments.size == 3 && segments[0] == "variant" -> {
                    serveVariantPlaylist(segments[1].toInt(), segments[2], output)
                }
                // ★ session 67: baked master playlist (video variant + audio renditions)
                segments.size == 3 && segments[0] == "master" -> {
                    serveMasterPlaylist(segments[1].toInt(), segments[2], output)
                }
                segments.size == 4 && segments[0] == "seg" -> {
                    serveSegment(segments[1].toInt(), segments[2], segments[3].toInt(), output)
                }
                segments.size == 3 && segments[0] == "sub" -> {
                    serveSubtitle(segments[1].toInt(), segments[2].toInt(), output)
                }
                // ★ session 65: multi-audio routes
                segments.size == 3 && segments[0] == "audio" -> {
                    serveAudioPlaylist(segments[1].toInt(), segments[2].toInt(), output)
                }
                segments.size == 4 && segments[0] == "aseg" -> {
                    serveAudioSegment(segments[1].toInt(), segments[2].toInt(), segments[3].toInt(), output)
                }
                segments.size == 3 && segments[0] == "amap" -> {
                    serveAudioInitSegment(segments[1].toInt(), segments[2].toInt(), output)
                }
                segments.size == 3 && segments[0] == "atrack" -> {
                    serveAudioFile(segments[1].toInt(), segments[2].toInt(), output)
                }
                else -> sendError(output, 404, "Not Found")
            }
        } catch (e: java.net.SocketException) {
            AnikotoLog.d("route: connection closed by player for $path (normal)")
        } catch (e: Exception) {
            AnikotoLog.e("route error for $path", e)
            try { sendError(output, 500, "Internal Server Error") } catch (_: Exception) {}
        }
    }

    // ── Variant playlist: build-from-scratch from in-memory Playlist ──────────
    private fun serveVariantPlaylist(streamIndex: Int, quality: String, output: OutputStream) {
        val p = playlist ?: return sendError(output, 503, "No playlist")
        if (streamIndex < 0 || streamIndex >= p.streams.size) return sendError(output, 404, "Bad stream index")
        val stream = p.streams[streamIndex]
        val variant = stream.variants.find { it.quality == quality }
            ?: return sendError(output, 404, "No variant for quality=$quality")

        // ★ session 65: use the refreshed segment list when a re-mint happened.
        val segs = effectiveSegments(streamIndex, variant)
        val maxDuration = segs.maxOfOrNull { it.duration }?.toInt()?.plus(1) ?: 10
        val totalDuration = segs.sumOf { it.duration }
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("#EXT-X-VERSION:3\n")
        sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n")
        sb.append("#EXT-X-TARGETDURATION:$maxDuration\n")
        sb.append("#EXT-X-MEDIA-SEQUENCE:0\n")
        for ((i, seg) in segs.withIndex()) {
            sb.append("#EXTINF:${seg.duration},\n")
            sb.append("$baseUrl/seg/$streamIndex/$quality/$i\n")
        }
        sb.append("#EXT-X-ENDLIST\n")
        AnikotoLog.d("Proxy: serving variant playlist $streamIndex/$quality — ${segs.size} segments, total=${totalDuration.toInt()}s")
        sendText(output, "application/vnd.apple.mpegurl", sb.toString().toByteArray())
    }

    // ── ★ session 67: Master playlist — video variant + BAKED audio renditions ──
    //
    // The video URL for a stream with HLS audio renditions points HERE instead of the
    // bare /variant/ media playlist. mpv then treats the languages as INTERNAL tracks:
    //   - the DEFAULT:YES rendition (English when present, else the first) is selected
    //     automatically on open — fixes "no language selected by default";
    //   - every rendition shows in the track sheet with NAME + LANGUAGE;
    //   - downloads still work: the app's ffmpeg maps `-map 0:a?` from this input,
    //     so the renditions are muxed into the mkv.
    private fun serveMasterPlaylist(streamIndex: Int, quality: String, output: OutputStream) {
        val p = playlist ?: return sendError(output, 503, "No playlist")
        if (streamIndex < 0 || streamIndex >= p.streams.size) return sendError(output, 404, "Bad stream index")
        val stream = p.streams[streamIndex]
        val variant = stream.variants.find { it.quality == quality }
            ?: return sendError(output, 404, "No variant for quality=$quality")

        val renditions = stream.audioTracks.filter { it.isPlaylist }
        // English default (user expectation: "it should by default select the English
        // language"); fall back to the first rendition when English is absent.
        val defaultIdx = renditions.indexOfFirst {
            it.lang.equals("eng", true) || it.label.contains("English", true)
        }.takeIf { it >= 0 } ?: 0

        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("#EXT-X-VERSION:3\n")
        renditions.forEachIndexed { i, track ->
            val name = track.label.ifBlank { "Audio ${i + 1}" }
            val lang = if (track.lang.isBlank() || track.lang.equals("und", true)) "und" else track.lang
            val isDefault = if (i == defaultIdx) "YES" else "NO"
            sb.append(
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"$name\",LANGUAGE=\"$lang\"," +
                    "DEFAULT:$isDefault,AUTOSELECT=YES,URI=\"$baseUrl/audio/$streamIndex/${stream.audioTracks.indexOf(track)}.m3u8\"\n",
            )
        }
        // RESOLUTION is intentionally omitted (width is unknown; the app labels the
        // quality itself from Video.videoTitle/resolution).
        sb.append("#EXT-X-STREAM-INF:BANDWIDTH=${variant.bandwidth},AUDIO=\"audio\"\n")
        sb.append("$baseUrl/variant/$streamIndex/$quality.m3u8\n")
        AnikotoLog.d(
            "Proxy: serving master playlist $streamIndex/$quality — 1 video variant + ${renditions.size} audio renditions " +
                "(default=${renditions.getOrNull(defaultIdx)?.label ?: "none"})",
        )
        sendText(output, "application/vnd.apple.mpegurl", sb.toString().toByteArray())
    }

    // ── Per-stream headers ─────────────────────────────────────────────────────
    // ★ session 27: each stream carries its own Referer (derived from the iframe host).
    // ★ session 29: desktop Chrome UA + no Accept-Language (minimal headers, matches
    //   reference project). Extra headers can trigger WAF rules on cdn.mewstream.buzz.
    // Falls back to the constructor segmentHeaders if the stream has no referer set.
    private fun headersForStream(streamIndex: Int): Headers {
        val p = playlist ?: return segmentHeaders
        if (streamIndex < 0 || streamIndex >= p.streams.size) return segmentHeaders
        val referer = p.streams[streamIndex].referer
        if (referer.isBlank()) return segmentHeaders
        return Headers.Builder()
            .set("User-Agent", BROWSER_UA)
            .set("Referer", referer)
            .set("Accept", "*/*")
            .build()
    }

    private fun streamAt(streamIndex: Int): AudioStream? {
        val p = playlist ?: return null
        return p.streams.getOrNull(streamIndex)
    }

    /** ★ session 65: current segment list for a variant (refreshed state wins). */
    private fun effectiveSegments(streamIndex: Int, variant: VariantData): List<SegmentInfo> {
        val state = variantStates["$streamIndex/${variant.quality}"]
        return if (state != null && state.segments.isNotEmpty()) state.segments else variant.segments
    }

    // ── Segment: fetch upstream, strip PNG, validate, cache, serve ────────────
    private fun serveSegment(streamIndex: Int, quality: String, index: Int, output: OutputStream) {
        lastActivity.set(System.currentTimeMillis())
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        val variant = stream.variants.find { it.quality == quality }
            ?: return sendError(output, 404, "No variant")
        var segs = effectiveSegments(streamIndex, variant)
        if (index < 0 || index >= segs.size) {
            // ★ session 65: a re-mint may have changed the count — refresh once before 404ing.
            refreshVariantBlocking(streamIndex, variant, fromMaster = false)
            segs = effectiveSegments(streamIndex, variant)
            if (index < 0 || index >= segs.size) return sendError(output, 404, "Bad index")
        }

        // ★ per-stream headers (correct Referer for this stream's CDN)
        val fetchHeaders = headersForStream(streamIndex)

        val cacheKey = "$streamIndex/$quality/$index"
        var data = segmentCache[cacheKey]

        if (data == null) {
            // ★ session 65: single-flight fetch (fixes the check-then-act TOCTOU — the first
            // thread to claim the key fetches; others poll the cache for up to 15s).
            val iAmFetcher = fetching.putIfAbsent(cacheKey, true) == null
            if (!iAmFetcher) {
                val deadline = System.currentTimeMillis() + 15000
                while (data == null && System.currentTimeMillis() < deadline && fetching[cacheKey] == true) {
                    Thread.sleep(50)
                    data = segmentCache[cacheKey]
                }
            } else {
                try {
                    data = fetchSegmentValidated(segs[index].url, fetchHeaders)
                    cacheSegment(cacheKey, data)
                    AnikotoLog.d("STRIPPED: $cacheKey size=${data.size}")
                } catch (e: Exception) {
                    // ★ session 65: SELF-HEALING — re-mint the variant (then the master) and retry.
                    AnikotoLog.w("seg $cacheKey fetch failed (${e.message?.take(60)}) — re-minting URLs")
                    try {
                        data = fetchSegmentWithRemint(streamIndex, variant, index, fetchHeaders)
                        cacheSegment(cacheKey, data)
                    } catch (e2: Exception) {
                        AnikotoLog.e("fetch seg failed (post re-mint): $cacheKey", e2)
                        return sendError(output, 502, "Upstream fetch failed")
                    }
                } finally {
                    fetching.remove(cacheKey)
                }
            }
        }

        if (data == null) {
            // The wait-poll timed out without the claiming fetcher succeeding.
            return sendError(output, 502, "Segment unavailable")
        }
        sendBytes(output, "video/MP2T", data)

        // Trigger prefetch (non-blocking) — pass per-stream headers
        triggerPrefetch(stream, variant, streamIndex, quality, index, fetchHeaders)
        // ★ session 65: proactive refresh if this variant's URLs are getting stale.
        maybeBackgroundRefresh(streamIndex, variant)
    }

    /**
     * ★ session 65: fetch + strip + VALIDATE. Anti-bot/error pages (HTML/JSON text with
     * HTTP 200) must never be cached and served as video data — they corrupt downloads
     * and crash decoders. yuzono/anikototheme parity (requireValidSegment).
     */
    private fun fetchSegmentValidated(url: String, headers: Headers): ByteArray {
        val data = stripPngHeader(fetchSegment(url, headers))
        requireValidSegment(data, url)
        return data
    }

    private fun requireValidSegment(data: ByteArray, url: String) {
        if (data.size < 8) {
            throw RuntimeException("segment too small (${data.size}B) — not video data")
        }
        val b0 = data[0]
        if (b0 == '<'.code.toByte() || b0 == '{'.code.toByte() || b0 == '['.code.toByte()) {
            throw RuntimeException("upstream returned a text page (not a segment) for ${AnikotoLog.trunc(url, 60)}")
        }
        if (data.size >= 4 &&
            data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte() &&
            data[2] == 'F'.code.toByte() && data[3] == '8'.code.toByte()
        ) {
            throw RuntimeException("upstream returned a GIF (not a segment) for ${AnikotoLog.trunc(url, 60)}")
        }
    }

    /**
     * ★ session 65: SELF-HEALING fetch — tier 1 (plain fetch) failed, so:
     * tier 2: re-fetch the VARIANT playlist → fresh segment URLs → retry;
     * tier 3: re-fetch the MASTER playlist → find the variant → fresh URLs → retry.
     * Single-flight per variant: concurrent failures wait for the winner.
     */
    private fun fetchSegmentWithRemint(
        streamIndex: Int,
        variant: VariantData,
        index: Int,
        fetchHeaders: Headers,
    ): ByteArray {
        // Tier 2: variant playlist re-mint
        refreshVariantBlocking(streamIndex, variant, fromMaster = false)
        var segs = effectiveSegments(streamIndex, variant)
        if (index < segs.size) {
            try {
                return fetchSegmentValidated(segs[index].url, fetchHeaders)
            } catch (e: Exception) {
                AnikotoLog.w("re-minted variant URL also failed — escalating to master re-mint")
            }
        }
        // Tier 3: master playlist re-mint
        refreshVariantBlocking(streamIndex, variant, fromMaster = true)
        segs = effectiveSegments(streamIndex, variant)
        if (index >= segs.size) throw RuntimeException("no segment $index after master re-mint")
        return fetchSegmentValidated(segs[index].url, fetchHeaders)
    }

    /**
     * ★ session 65: re-mint one variant's segment URLs in place.
     * @param fromMaster when true, re-fetch the stream's MASTER playlist first and resolve
     *   the variant playlist URL from it (tier 3); when false, re-fetch the variant playlist
     *   directly (tier 2). Blocking; concurrent callers wait for the in-flight refresh.
     */
    private fun refreshVariantBlocking(streamIndex: Int, variant: VariantData, fromMaster: Boolean) {
        val key = "$streamIndex/${variant.quality}"
        val state = variantStates.getOrPut(key) { VariantState(variant.segments) }
        // Wait for an in-flight refresh (up to REFRESH_WAIT_MAX_MS)
        if (!state.refreshInProgress.compareAndSet(false, true)) {
            val deadline = System.currentTimeMillis() + REFRESH_WAIT_MAX_MS
            while (state.refreshInProgress.get() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
            return
        }
        try {
            doRefreshVariant(streamIndex, variant, state, fromMaster)
        } finally {
            state.refreshInProgress.set(false)
        }
    }

    private fun doRefreshVariant(streamIndex: Int, variant: VariantData, state: VariantState, fromMaster: Boolean) {
        val stream = streamAt(streamIndex) ?: return
        val fetchHeaders = headersForStream(streamIndex)
        try {
            var variantUrl = variant.url
            if (fromMaster || variantUrl.isBlank()) {
                val masterUrl = stream.masterUrl
                if (masterUrl.isBlank()) {
                    AnikotoLog.w("proxy: cannot re-mint ${variant.quality} — no master URL stored")
                    return
                }
                val masterText = fetchPlaylistText(masterUrl, fetchHeaders)
                if (!masterText.startsWith("#EXTM3U")) {
                    AnikotoLog.w("proxy: master re-fetch not m3u8 (${masterText.take(20)})")
                    return
                }
                variantUrl = findVariantUrlInMaster(masterText, masterUrl, variant.quality) ?: run {
                    AnikotoLog.w("proxy: quality ${variant.quality} missing from re-fetched master")
                    return
                }
            }
            val varText = fetchPlaylistText(variantUrl, fetchHeaders)
            val segs = parseSegments(varText, variantUrl)
            if (segs.isNotEmpty()) {
                state.segments = segs
                state.refreshedAtMs = System.currentTimeMillis()
                AnikotoLog.i("proxy: re-minted $streamIndex/${variant.quality} → ${segs.size} fresh segments")
            } else {
                AnikotoLog.w("proxy: re-mint for $streamIndex/${variant.quality} produced 0 segments — keeping old URLs")
            }
        } catch (e: Exception) {
            AnikotoLog.w("proxy: variant re-mint failed for $streamIndex/${variant.quality} — ${e.message?.take(60)}")
        }
    }

    /** ★ session 65: background refresh when URLs are older than the refresh interval. */
    private fun maybeBackgroundRefresh(streamIndex: Int, variant: VariantData) {
        val key = "$streamIndex/${variant.quality}"
        val state = variantStates[key] ?: return
        if (System.currentTimeMillis() - state.refreshedAtMs < VARIANT_REFRESH_INTERVAL_MS) return
        if (!state.refreshInProgress.compareAndSet(false, true)) return
        executor.execute {
            try {
                doRefreshVariant(streamIndex, variant, state, fromMaster = false)
            } finally {
                state.refreshInProgress.set(false)
            }
        }
    }

    // ── ★ session 65: multi-audio routes ───────────────────────────────────────

    /** Serve a rewritten HLS audio-rendition playlist (/audio/{si}/{ti}.m3u8). */
    private fun serveAudioPlaylist(streamIndex: Int, trackIndex: Int, output: OutputStream) {
        lastActivity.set(System.currentTimeMillis())
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        val track = stream.audioTracks.getOrNull(trackIndex)
            ?: return sendError(output, 404, "Bad audio track index")
        if (!track.isPlaylist) return sendError(output, 404, "Not a playlist track")
        try {
            val headers = headersForStream(streamIndex)
            val parsed = getAudioPlaylist(streamIndex, trackIndex, track.url, headers)
            val sb = StringBuilder()
            sb.append("#EXTM3U\n")
            sb.append("#EXT-X-VERSION:3\n")
            sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n")
            parsed.initUrl?.let { sb.append("#EXT-X-MAP:URI=\"$baseUrl/amap/$streamIndex/$trackIndex\"\n") }
            var idx = 0
            for (line in parsed.originalLines) {
                val t = line.trim()
                if (t.isEmpty()) continue
                if (t.startsWith("#")) {
                    if (!t.startsWith("#EXT-X-MAP")) sb.append(t).append('\n')
                    continue
                }
                sb.append("$baseUrl/aseg/$streamIndex/$trackIndex/$idx\n")
                idx++
            }
            sb.append("#EXT-X-ENDLIST\n")
            AnikotoLog.d("Proxy: serving audio playlist $streamIndex/$trackIndex (${track.label}) — $idx segments")
            sendText(output, "application/vnd.apple.mpegurl", sb.toString().toByteArray())
        } catch (e: Exception) {
            AnikotoLog.e("audio playlist fetch failed: ${track.label}", e)
            sendError(output, 502, "Audio playlist fetch failed")
        }
    }

    private class ParsedAudioPlaylist(
        val segments: List<String>,
        val initUrl: String?,
        val originalLines: List<String>,
    )

    /** Fetch + parse (and cache) one audio rendition playlist. Blocking with single-flight. */
    private fun getAudioPlaylist(streamIndex: Int, trackIndex: Int, url: String, headers: Headers): ParsedAudioPlaylist {
        val key = "$streamIndex/$trackIndex"
        val cached = audioPlaylistStates[key]
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs < AUDIO_PLAYLIST_TTL_MS) {
            return ParsedAudioPlaylist(cached.segments, cached.initUrl, cached.originalLines)
        }
        val state = audioPlaylistStates.getOrPut(key) {
            AudioPlaylistState(emptyList(), null, emptyList(), 0L)
        }
        if (!state.fetchInProgress.compareAndSet(false, true)) {
            val deadline = System.currentTimeMillis() + AUDIO_PLAYLIST_WAIT_MS
            while (state.fetchInProgress.get() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
            if (state.segments.isNotEmpty()) return ParsedAudioPlaylist(state.segments, state.initUrl, state.originalLines)
        }
        try {
            val text = fetchPlaylistText(url, headers)
            if (!text.startsWith("#EXTM3U")) throw RuntimeException("audio playlist is not m3u8")
            val base = url.substringBeforeLast("/") + "/"
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val segs = mutableListOf<String>()
            var initUrl: String? = null
            val keep = mutableListOf<String>()
            for (line in lines) {
                when {
                    line.startsWith("#EXT-X-MAP") -> {
                        // ★ session 66 FIX: escaped-string form — the raw-string version carried
                        // a trailing literal quote (four-trailing-quotes trap) and never matched.
                        val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                        initUrl = uri?.let { if (it.startsWith("http")) it else base + it }
                        keep.add(line)
                    }
                    line.startsWith("#") -> keep.add(line)
                    else -> {
                        val abs = if (line.startsWith("http")) line else base + line
                        segs.add(abs)
                        keep.add(line)
                    }
                }
            }
            state.segments = segs
            state.initUrl = initUrl
            state.originalLines = keep
            state.fetchedAtMs = System.currentTimeMillis()
            return ParsedAudioPlaylist(segs, initUrl, keep)
        } finally {
            state.fetchInProgress.set(false)
        }
    }

    /** Serve one audio rendition segment (/aseg/{si}/{ti}/{n}). */
    private fun serveAudioSegment(streamIndex: Int, trackIndex: Int, index: Int, output: OutputStream) {
        lastActivity.set(System.currentTimeMillis())
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        val track = stream.audioTracks.getOrNull(trackIndex)
            ?: return sendError(output, 404, "Bad audio track index")
        try {
            val headers = headersForStream(streamIndex)
            val parsed = getAudioPlaylist(streamIndex, trackIndex, track.url, headers)
            if (index < 0 || index >= parsed.segments.size) return sendError(output, 404, "Bad audio segment index")
            val segUrl = parsed.segments[index]
            val cacheKey = "a/$streamIndex/$trackIndex/$index"
            var data = segmentCache[cacheKey]
            if (data == null) {
                data = stripPngHeader(fetchSegment(segUrl, headers))
                cacheSegment(cacheKey, data)
            }
            sendBytes(output, contentTypeFor(segUrl), data)
        } catch (e: Exception) {
            AnikotoLog.e("audio segment fetch failed: $streamIndex/$trackIndex/$index", e)
            sendError(output, 502, "Audio segment fetch failed")
        }
    }

    /** Serve the audio rendition init segment (#EXT-X-MAP) (/amap/{si}/{ti}). */
    private fun serveAudioInitSegment(streamIndex: Int, trackIndex: Int, output: OutputStream) {
        lastActivity.set(System.currentTimeMillis())
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        val track = stream.audioTracks.getOrNull(trackIndex)
            ?: return sendError(output, 404, "Bad audio track index")
        try {
            val headers = headersForStream(streamIndex)
            val parsed = getAudioPlaylist(streamIndex, trackIndex, track.url, headers)
            val initUrl = parsed.initUrl ?: return sendError(output, 404, "No init segment")
            val data = fetchSegment(initUrl, headers)
            sendBytes(output, contentTypeFor(initUrl), data)
        } catch (e: Exception) {
            AnikotoLog.e("audio init segment fetch failed: $streamIndex/$trackIndex", e)
            sendError(output, 502, "Audio init fetch failed")
        }
    }

    /** Passthrough for a direct audio file track (/atrack/{si}/{ti}). */
    private fun serveAudioFile(streamIndex: Int, trackIndex: Int, output: OutputStream) {
        lastActivity.set(System.currentTimeMillis())
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        val track = stream.audioTracks.getOrNull(trackIndex)
            ?: return sendError(output, 404, "Bad audio track index")
        if (track.isPlaylist) return sendError(output, 404, "Track is a playlist — use /audio/")
        try {
            val headers = headersForStream(streamIndex)
            val data = fetchSegment(track.url, headers)
            sendBytes(output, contentTypeFor(track.url), data)
        } catch (e: Exception) {
            AnikotoLog.e("audio file fetch failed: ${track.label}", e)
            sendError(output, 502, "Audio file fetch failed")
        }
    }

    private fun contentTypeFor(url: String): String = when {
        url.contains(".ts", ignoreCase = true) -> "video/MP2T"
        url.contains(".aac", ignoreCase = true) -> "audio/aac"
        url.contains(".m4s", ignoreCase = true) || url.contains(".mp4", ignoreCase = true) -> "audio/mp4"
        else -> "application/octet-stream"
    }

    // ── Subtitle: passthrough with proper headers ──────────────────────────────
    private fun serveSubtitle(streamIndex: Int, subIndex: Int, output: OutputStream) {
        val stream = streamAt(streamIndex) ?: return sendError(output, 503, "No playlist")
        if (subIndex < 0 || subIndex >= stream.subtitles.size) return sendError(output, 404, "Bad sub index")
        try {
            val subUrl = stream.subtitles[subIndex].url
            // ★ per-stream Referer for subtitle fetch (same CDN as segments)
            val fetchHeaders = headersForStream(streamIndex)
            AnikotoLog.d("Proxy: serving subtitle $streamIndex/$subIndex from ${AnikotoLog.trunc(subUrl, 60)}")
            val req = Request.Builder().url(subUrl).headers(fetchHeaders).build()
            fetchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return sendError(output, resp.code, "Upstream ${resp.code}")
                val body = resp.body?.bytes() ?: return sendError(output, 502, "Empty body")
                sendText(output, "text/vtt", body)
            }
        } catch (e: Exception) {
            AnikotoLog.e("sub fetch failed", e)
            sendError(output, 502, "Sub fetch failed")
        }
    }

    // ── Fetch + cache helpers ──────────────────────────────────────────────────
    // ★ session 30-31: falls back to WebViewFetcher (Chrome TLS) on ANY error for WAF-blocked CDNs.
    // session 31: broadened from 403-only to ANY exception — fixes UnknownHostException for
    // segment CDN hosts (g5vh.voltara.click, f4qh.zaptrix.buzz) that OkHttp's DNS can't resolve.
    private fun fetchSegment(url: String, headers: Headers, retry: Boolean = true): ByteArray {
        // ★ session 31: for known WAF-blocked CDN hosts, skip OkHttp entirely and go straight
        // to WebView (saves the 1-2s wasted on the OkHttp 403/DNS-failure attempt).
        val isWafHost = isWafBlockedHost(url)
        if (isWafHost && webViewFetcher != null) {
            try {
                return webViewFetcher.fetchBytes(url)
            } catch (e: Exception) {
                AnikotoLog.e("fetchSegment: WebView fetch failed for ${AnikotoLog.trunc(url, 60)}", e)
                throw e
            }
        }

        var lastError: Exception? = null
        val maxAttempts = if (retry) 2 else 1
        for (attempt in 0 until maxAttempts) {
            try {
                val req = Request.Builder().url(url).headers(headers).build()
                fetchClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw RuntimeException("Upstream ${resp.code}")
                    return resp.body?.bytes() ?: throw RuntimeException("Empty body")
                }
            } catch (e: Exception) {
                lastError = e
                // ★ session 31: fall back to WebView on ANY error if the host is WAF-blocked
                // (covers 403, UnknownHostException, SocketTimeoutException, etc.)
                if (isWafHost && webViewFetcher != null) {
                    AnikotoLog.i("fetchSegment: OkHttp failed (${e.message?.take(50)}), falling back to WebView for ${AnikotoLog.trunc(url, 60)}")
                    try {
                        return webViewFetcher.fetchBytes(url)
                    } catch (wve: Exception) {
                        AnikotoLog.e("fetchSegment: WebView fallback also failed", wve)
                        throw wve
                    }
                }
                if (retry && attempt == 0 && !e.message.isNullOrEmpty() &&
                    (e.message!!.contains("Unable to resolve host") || e.message!!.contains("Failed to connect"))) {
                    throw e
                }
                if (attempt < maxAttempts - 1) Thread.sleep(500)
            }
        }
        throw lastError ?: RuntimeException("fetch failed")
    }

    /**
     * ★ session 65: fetch a playlist TEXT with the WebView fallback (CDNs that 403 OkHttp's
     * TLS fingerprint at the master/variant level also serve the re-mint fetches).
     */
    private fun fetchPlaylistText(url: String, headers: Headers): String {
        if (isWafBlockedHost(url) && webViewFetcher != null) {
            return webViewFetcher.fetchText(url)
        }
        try {
            val req = Request.Builder().url(url).headers(headers).build()
            fetchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw RuntimeException("Upstream ${resp.code}")
                return resp.body?.string() ?: throw RuntimeException("Empty body")
            }
        } catch (e: Exception) {
            if (isWafBlockedHost(url) && webViewFetcher != null) {
                AnikotoLog.i("fetchPlaylistText: OkHttp failed (${e.message?.take(50)}) — WebView fallback for ${AnikotoLog.trunc(url, 60)}")
                return webViewFetcher.fetchText(url)
            }
            throw e
        }
    }

    /** ★ session 31: WAF-blocked CDN hosts that require WebView (Chrome TLS) for segment fetches. */
    private fun isWafBlockedHost(url: String): Boolean {
        return url.contains("mewstream.buzz") ||
            url.contains("voltara.click") ||
            url.contains("zaptrix.buzz")
    }

    /** ★ session 65: race-free LRU — check + evict + insert all under the same lock. */
    private fun cacheSegment(key: String, data: ByteArray) {
        synchronized(cacheOrder) {
            while (cacheOrder.size >= MAX_CACHE_ENTRIES && cacheOrder.isNotEmpty()) {
                val evict = cacheOrder.removeAt(0)
                segmentCache.remove(evict)
            }
            cacheOrder.remove(key)
            cacheOrder.add(key)
        }
        segmentCache[key] = data
    }

    private fun triggerPrefetch(
        stream: AudioStream,
        variant: VariantData,
        streamIndex: Int,
        quality: String,
        currentIndex: Int,
        fetchHeaders: Headers,
    ) {
        val segs = effectiveSegments(streamIndex, variant)
        val total = segs.size
        val end = minOf(currentIndex + maxOf(prefetchCount * total / 100, 1), total - 1)
        val gen = prefetchGeneration.get()
        var enqueued = 0
        for (i in (currentIndex + 1)..end) {
            if (enqueued >= PREFETCH_CAP) break
            val key = "$streamIndex/$quality/$i"
            if (segmentCache.containsKey(key) || fetching[key] == true) continue
            enqueued++
            executor.execute {
                if (prefetchGeneration.get() != gen) return@execute
                if (segmentCache.containsKey(key)) return@execute
                fetching[key] = true
                try {
                    val data = fetchSegmentValidated(segs[i].url, fetchHeaders)
                    cacheSegment(key, data)
                } catch (e: Exception) {
                    AnikotoLog.w("prefetch failed: $key — ${e.message}")
                } finally {
                    fetching.remove(key)
                }
            }
        }
    }

    // ── Minimal m3u8 parsing for self-healing re-mints ─────────────────────────

    /** Parse a media playlist into [SegmentInfo]s (no ad filtering — CDNs here are all real). */
    private fun parseSegments(text: String, playlistUrl: String): List<SegmentInfo> {
        val base = playlistUrl.substringBeforeLast("/") + "/"
        val segments = mutableListOf<SegmentInfo>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            if (lines[i].startsWith("#EXTINF:")) {
                val duration = lines[i].substringAfter("#EXTINF:").substringBefore(",").toDoubleOrNull() ?: 0.0
                val nextLine = lines.getOrNull(i + 1)?.trim() ?: ""
                if (nextLine.isNotEmpty() && !nextLine.startsWith("#")) {
                    val url = if (nextLine.startsWith("http")) nextLine else base + nextLine
                    segments.add(SegmentInfo(url, duration))
                    i += 2
                } else { i++ }
            } else { i++ }
        }
        return segments
    }

    /** Find the variant playlist URL for [quality] inside a master playlist (label snap parity). */
    private fun findVariantUrlInMaster(text: String, masterUrl: String, quality: String): String? {
        val base = masterUrl.substringBeforeLast("/") + "/"
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val nextLine = lines.getOrNull(i + 1)?.trim() ?: ""
                if (nextLine.isNotEmpty() && !nextLine.startsWith("#")) {
                    val resStr = Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)?.groupValues?.get(2) ?: ""
                    // ★ session 66 FIX: escaped-string form — the raw-string version carried
                    // a trailing literal quote (four-trailing-quotes trap) and never matched,
                    // so NAME-based quality labels were always lost.
                    val name = Regex("NAME=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    val snapped = QUALITY_LADDER.minByOrNull { kotlin.math.abs(it - (resStr.toIntOrNull() ?: 0)) }
                    val resolution = snapped ?: 0
                    val nameHeight = name?.let { Regex("(\\d{3,4})").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                    val label = when {
                        resolution > 0 -> "${resolution}p"
                        nameHeight != null -> "${QUALITY_LADDER.minByOrNull { kotlin.math.abs(it - nameHeight) }}p"
                        !name.isNullOrBlank() && name != "Unknown" -> name
                        else -> "auto"
                    }
                    if (label == quality) {
                        return if (nextLine.startsWith("http")) nextLine else base + nextLine
                    }
                    i += 2
                } else { i++ }
            } else { i++ }
        }
        return null
    }

    // ── PNG header stripping ───────────────────────────────────────────────────
    private fun stripPngHeader(data: ByteArray): ByteArray {
        if (data.size < 8) return data
        if (!(data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte() &&
                data[2] == 'N'.code.toByte() && data[3] == 'G'.code.toByte())) {
            return data
        }
        var cut = -1
        for (i in 0 until data.size - 4) {
            if (data[i] == 'I'.code.toByte() && data[i + 1] == 'E'.code.toByte() &&
                data[i + 2] == 'N'.code.toByte() && data[i + 3] == 'D'.code.toByte()) {
                cut = i + 8
                break
            }
        }
        if (cut < 0 || cut >= data.size) return data
        val scanLimit = minOf(data.size - 188, 400)
        for (i in cut until scanLimit) {
            if (data[i] == 0x47.toByte() && data[i + 188] == 0x47.toByte()) {
                return data.copyOfRange(i, data.size)
            }
        }
        return data.copyOfRange(cut, data.size)
    }

    // ── HTTP response helpers ──────────────────────────────────────────────────
    private fun readLine(input: java.io.InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun sendText(output: OutputStream, contentType: String, body: ByteArray) {
        val header = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n" +
            "Cache-Control: no-cache\r\n" +
            "Access-Control-Allow-Origin: *\r\n\r\n"
        output.write(header.toByteArray())
        output.write(body)
        output.flush()
    }

    private fun sendBytes(output: OutputStream, contentType: String, body: ByteArray) {
        sendText(output, contentType, body)
    }

    private fun sendError(output: OutputStream, code: Int, message: String) {
        val body = "$code: $message\n".toByteArray()
        val header = "HTTP/1.1 $code $message\r\n" +
            "Content-Type: text/plain\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray())
        output.write(body)
        output.flush()
    }
}
