# Session 65 — Multi-Audio, Concurrent Downloads, Self-Healing Pipeline (v16.17)

**Date:** 2026-12-12
**Task:** User-reported issues: (1) audio versions / multiple audio streams not implemented,
(2) downloading multiple episodes at once crashes the old download, (3) many servers not
working, (4) qualities missing on many servers. Also: move the repo to
`Khurram00964/Extensions`, set up CI + signing, use the yuzono references (their Anikoto
extension + Anichi) as the model.

## Reference analysis (what the yuzono side does)

- **Yuzono "Anikoto" (anikototheme multisrc)** — source recovered via the
  `salmanbappi/sb-extensions-source` mirror (`lib-multisrc/anikototheme`, versionCode 65;
  the original `yuzono/aniyomi-extensions` repo is DMCA-blocked since 2026-02-05).
  Robustness: #EXTM3U master verification before advertising a server, three-tier
  self-healing segment URLs, per-audio-type pipeline, WebView fallback layer.
  Their LocalProxyServer is also swap-and-stop (single instance) — concurrent multi-episode
  downloads were NOT supported there either.
- **Anichi (decompiled APK v16.14)** — same theme family, site anichi.cz. The decisive
  findings: (a) **in-video multi-audio via HLS `#EXT-X-MEDIA TYPE=AUDIO` renditions →
  `audioTracks: List<Track>`** per variant (GROUP-ID matching), (b) audio VERSIONS surface
  as separate Hosters (type tokens Sub/HSub/H-Sub/S-Sub/Dub/A-Dub; mapper sub→H-Sub,
  dub→A-Dub), (c) titles `"<Server> - <Type> - <Quality>"`, (d) `force_mpegts` mpv/ffmpeg
  args, (e) a stateless `/_kp/<sourceId>/...` proxy URL scheme + singleton port manager.
  (In the shipped Anichi build the proxy gate is a constant empty list, so videos are
  emitted direct + headers — but the URL-scheme design supports shared-instance serving.)

## Changes (all in EXTENSIONS/anikoto/DEV/src/en/anikoto/)

1. **Multi-audio (user issue 1):**
   - `Models.kt`: new `AudioTrackData(url, label, lang, isPlaylist)`; `AudioStream` gains
     `audioTracks`, `masterUrl`, `iframeUrl`; `VariantData` gains `url` (variant playlist URL).
   - `AnikotoExtractors.kt`: `parseAudioRenditions()` parses `#EXT-X-MEDIA TYPE=AUDIO`
     (URI/NAME/LANGUAGE) from every master (all three flows); getSources `tracks` now honor
     `kind` — `kind="audio"` → audio track (was: silently treated as a SUBTITLE and served
     as text/vtt), `kind|label="thumbnails"` → skipped (was: shown as a subtitle).
   - `LocalProxyServer.kt`: new routes `/audio/{si}/{ti}.m3u8` (rewritten rendition
     playlist), `/aseg/{si}/{ti}/{n}` (rendition segments), `/amap/{si}/{ti}` (init
     segment), `/atrack/{si}/{ti}` (direct audio file passthrough); `getAudioTracks(si)`
     exposes proxied same-origin `Track`s.
   - `Anikoto.kt`: `Video.audioTracks` now populated (was hard-coded `emptyList()`).
     SUB/DUB/HSUB separate entries stay — this adds IN-STREAM language switching on top.

2. **Concurrent downloads (user issue 2):**
   - `Anikoto.kt`: single `activeProxyServer` swap-and-stop replaced by a
     `proxyServers` registry keyed by `episode.url` (cap 4, idle-most eviction;
     `synchronized(proxyServerLock)`). Re-opening the SAME episode replaces only its own
     server; other episodes' downloads keep their proxy alive. `resolveVideo` calls
     `onQualitySwitch()` only on the OWNING server (found by `videoUrl.startsWith(baseUrl)`).
   - `LocalProxyServer.kt`: `isRunning()`, `idleMs()` accessors; race-free
     `cacheSegment` (check+evict+insert under one lock); single-flight segment fetch via
     `fetching.putIfAbsent` (fixes the check-then-act TOCTOU).

3. **Self-healing (yuzono parity):**
   - `VariantState` per (stream×quality): on segment failure → re-fetch variant playlist
     (tier 2) → re-fetch MASTER + resolve variant (tier 3) → retry; plus 2-minute proactive
     background refresh. `effectiveSegments()` makes playlists serve the re-minted URLs.
   - `requireValidSegment()`: HTTP-200 anti-bot HTML/JSON/GIF payloads are rejected before
     caching (no more corrupted downloads).
   - `fetchPlaylistText()` with WebView fallback for the re-mint fetches.

4. **Servers (user issue 3):**
   - `fetchWithRetry()` (2 attempts + 500ms backoff) on `/ajax/server/list`,
     `/ajax/server?get=`, and the mapper API — a single transient error no longer drops
     every server.
   - `DATA_ID_REGEX` now `data-id=["']([^"']+)["']` (alphanumeric + single/double quotes;
     the numeric-only pattern would break on base64-style ids).
   - Dedup key now includes the FULL quality ladder (audioLabel + qualities + first
     segment) — a thin mirror can no longer collapse a rich CDN's entry.

5. **Qualities (user issue 4):**
   - LADDER MERGE: every CDN candidate's loaded variants are kept; the winner's ladder is
     topped up with qualities other candidates loaded (transient 720p/360p playlist 403 on
     the winning CDN no longer removes those qualities).
   - Quality labels snap to the standard ladder (1088→1080p); height extracted from NAME
     when RESOLUTION is missing.

6. **Version:** extVersionCode 13 → 17 (versionName 16.17; supersedes dist 16.13 + test
   14–16). extVersionId stays 11 (STABLE). `AnikotoLog` version string updated.

## Repo / CI changes

- Repo moved to **Khurram00964/Extensions** (pristine import commit + separate feature
  commits). All functional `testplay-byte` references updated (workflows, site-config,
  next.config basePath `/EXTENSIONS`→`/Extensions` — Pages paths are case-sensitive,
  README, AGENTS_START_HERE, PROJECT_INDEX, EXTENSION.md). Historical MEMORY/session logs
  intentionally left as written.
- `build.yml`: converted to a parallel matrix (7 extensions × own runner, fail-fast off) +
  a collect job aggregating all debug APKs into one `debug-apks` artifact.
- `release.yml`: repo refs updated; tag docs updated to v16.17.
- **Signing**: the old keystores exist ONLY as Actions secrets on the old repo (not
  recoverable from this workspace). NEW `anikoto-release.jks` + `animepahe-release.jks`
  generated (RSA-2048, 10000-day validity) and uploaded as repo secrets
  (`ANIKOTO_KEYSTORE_BASE64`, `ANIMEPAHE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`).
  Consequence (documented in EXTENSION.md + keystores/README.md): devices on APKs signed
  with the OLD key must uninstall once before installing v16.17+; all future releases
  update in place. Backup copy of the keystores handed to the project owner.
- **GitHub Pages**: enabling via API failed (PAT lacks pages:write) — the repo owner must
  do the one-click step: Settings → Pages → Source: "GitHub Actions", then re-run
  `deploy-pages.yml`. After that the download page is live at
  https://khurram00964.github.io/Extensions/ .

## Local verification

- Local Android SDK (cmdline-tools + platform-34 + build-tools 34.0.0) + Temurin JDK 17
  installed in the sandbox; `:src:en:anikoto:compileDebugKotlin` used as the pre-push
  compile gate. Full pipeline verification is on CI (build.yml) as designed.

## Files changed

- `video/Models.kt`, `video/AnikotoExtractors.kt`, `video/LocalProxyServer.kt`,
  `Anikoto.kt`, `AnikotoLog.kt` (version string), `DEV/src/en/anikoto/build.gradle.kts`
- `.github/workflows/{build,release,deploy-pages}.yml`, `next.config.ts`,
  `src/lib/site-config.ts`, `README.md`, `AGENTS_START_HERE.md`, `PROJECT_INDEX.md`,
  `EXTENSIONS/anikoto/EXTENSION.md`
