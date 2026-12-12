# AniKoto 180 — Extension APK Information Sheet

> Generated: 2026-06-26 (session 49) · Updated: 2026-12-12 (sessions 65–67) · By: Confused_Creature (180)
> Current version: v16.19 (versionCode=19) — published 2026-12-12 from Khurram00964/Extensions

---

## APK Details

| Property | Value |
|----------|-------|
| **File name** | `aniyomi-en.anikoto180-v16.19-release.apk` |
| **File size** | 314,522 B (~307 KB) |
| **APK SHA-256** | `51baa902a6e5e89222aeeeb14876a99a09f0a8664c75f933f9f772d7d0a4d022` |
| **Download** | `https://github.com/Khurram00964/Extensions/releases/latest/download/aniyomi-en.anikoto180-v16.19-release.apk` |
| **App label** | AniKoto 180 |
| **Package name** | `eu.kanade.tachiyomi.animeextension.en.anikoto180` |
| **Version** | `16.19` (versionCode=19) — all servers visible again + ~2.5× faster resolution (two-phase token→iframe grouping), default audio language pre-selected (renditions baked into the master playlist with DEFAULT:YES on English), Jikan title pagination for long shows, placeholder-title guard, details Episodes row + duration cleanup |
| **Extension versionId** | `11` (STABLE — do NOT change) |
| **Extension class** | `eu.kanade.tachiyomi.animeextension.en.anikoto.Anikoto` (FULL path, no leading dot) |
| **ext-lib version** | 16 (versionName must start with "16.") |
| **Language** | English (en) |
| **NSFW** | false |
| **Min SDK** | 21 (Android 5.0) |
| **Target SDK** | 34 (Android 14) |
| **Compile SDK** | 34 |
| **Java version** | 17 |

---

## Signing Information

| Property | Value |
|----------|-------|
| **Signing scheme v1** (JAR) | ✅ Enabled |
| **Signing scheme v2** (APK Signature) | ✅ Enabled |
| **Signing scheme v3** | ❌ Not enabled (not needed for Aniyomi) |
| **Keystore file** | `anikoto-release.jks` |
| **Keystore type** | PKCS12 |
| **Keystore alias** | `anikoto` |
| **Keystore password** | `$KEYSTORE_PASSWORD` |
| **Key password** | `$KEYSTORE_PASSWORD` |
| **Key algorithm** | RSA 2048-bit |
| **Validity** | 10,000 days (expires ~2053) |
| **Certificate DN** | `CN=AniKoto 180, OU=Extensions, O=Khurram00964, C=PK` |
| **Certificate SHA-256** | `6D:7B:1F:80:59:ED:96:E8:E3:0A:14:EF:44:C5:A3:1C:72:91:75:31:04:08:2A:99:D2:BA:3E:F6:D4:A3:45:38` |

> ★ session 65 SIGNING CHANGE: releases published from `Khurram00964/Extensions` (v16.17+)
> sign with the NEW keystore above. The ORIGINAL `Confused_Creature` key (cert SHA-256
> `B4:67:CA:64:…:6A:5A`, signed everything up to v16.16) exists only as Actions secrets on
> the old `testplay-byte/EXTENSIONS` repo — that account has Actions disabled at the billing
> level, so the secrets cannot be extracted (verified exhaustively: no keystore copy in any
> repo/gist/branch/tag/history of either account, nor the dist repo). Consequence: devices on
> OLD-key APKs must uninstall ONCE before installing v16.17+; from v16.17 onward every
> update installs in place (same key). If the original `anikoto-release.jks` + password ever
> resurface, updating the three Actions secrets makes old installs update in place again.

### ⚠️ CRITICAL — Keep the keystore safe

The keystore file (`anikoto-release.jks`) and password (`$KEYSTORE_PASSWORD`) are required for ALL future updates. If you lose them:

- You **cannot** publish an update with the same package signature
- Users must **uninstall** the old extension before installing a new one (Android sees a different signature as a different app)
- Saved anime and watch progress linked to the old signature would be **orphaned**
- The extension ID would change (new keystore = new MD5 = new source ID)

**Back up the keystore to multiple secure locations.** The keystore file is at:
```
EXTENSIONS/anikoto/DEV/anikoto-release.jks
```

Keystore info is also saved at:
```
EXTENSIONS/anikoto/DEV/keystore-info.txt
```

The keystore is in `.gitignore` — it will NOT be committed to git.

---

## Build Configuration

| Property | Value |
|----------|-------|
| **Build type** | Release |
| **R8 minification** | Enabled (`isMinifyEnabled = true`) |
| **ProGuard rules** | Keep ALL `...anikoto.**` classes + `$$serializer` classes + serialization infrastructure |
| **debuggable** | `false` |
| **usesCleartextTraffic** | `true` (required for localhost proxy on 127.0.0.1) |
| **allowBackup** | `false` |
| **WRITE_EXTERNAL_STORAGE** | Not declared (logcat-only logging — no file I/O) |

---

## Manifest Meta-Data

| Key | Value |
|-----|-------|
| `tachiyomi.animeextension.class` | `eu.kanade.tachiyomi.animeextension.en.anikoto.Anikoto` |
| `tachiyomi.animeextension.nsfw` | `0` |
| `tachiyomi.animeextension.versionId` | `11` |

---

## Extension ID Stability

The Aniyomi app links saved anime to extensions via a source ID:
```
source ID = MD5("anikoto 180/en/11")
```

This ID is derived from the extension **name** (lowercase), **language**, and **versionId**. As long as:
- The extension name stays `"AniKoto 180"` (lowercased to `anikoto 180`)
- The versionId stays `11`

...the source ID is stable, and saved anime are preserved across updates.

**IMPORTANT**: 
- Do NOT change `override val name = "AniKoto 180"` — changing it changes the source ID → orphans saved anime.
- Do NOT change `versionId = 11` — same reason.
- The **package name** (`...anikoto180`) does NOT affect the source ID — it's safe to change (but users must uninstall the old package first, since Android treats different package names as different apps).

---

## Features

### Video Servers (all visible since v16.19 — identical streams are served under every site server name)
1. HD-1 (megaplay.buzz) — OkHttp (bcdn/tcdn candidates)
2. HD-2 (megaplay.buzz) — OkHttp
3. Vidstream-1 (megaplay.buzz/videojs player skin) — OkHttp
4. Vidstream-2 (megaplay.buzz) — OkHttp
5. VidPlay (vidtube.site) — OkHttp (bcdn master 403s with a vidtube Referer — skipped via the recorded-bad-selector memory, tcdn wins)
6. Kiwi-Stream + other mapper servers (mewcdn.online → vibeplayer.site) — OkHttp (when mapper provides streaming; toggleable)

> ★ session 67: the site lists 10–15 entries (SUB/HSUB/DUB × servers) that collapse to a
> few unique data-ids. Two-phase resolution extracts ONE representative per unique
> stream and relabels it for every server name — the full list shows, and resolution
> is ~2.5× faster. See `MEMORY/session-logs/2026-12-12_session-67_all-servers-visible-fast-resolution.md`.

### Audio Types
- SUB (subbed)
- HSUB (hardsub)
- DUB (dubbed)

### Resolutions
- 1080p, 720p, 360p (availability depends on the anime)
- Quality labels derive from the master-m3u8 `RESOLUTION=WxH` attribute (s56 fix — playlists
  can lie, e.g. `RESOLUTION=640x360 NAME="480p"` is labeled 360p).

### Episode Metadata Enrichment
Multi-source fetching (all toggleable in settings, all default ON):
- **Thumbnails**: Anikage.cc → AniList streamingEpisodes → Kitsu → AniList banner → anime cover
- **Titles**: Jikan (MyAnimeList) → Anikage → Kitsu — format: "EP N - title"
- **Descriptions**: Anikage → Kitsu

### Settings (5 categories)
**Playback:**
- Preferred domain (6 verified mirrors) — shows "Currently: %s"
- Preferred quality (1080p/720p/360p) — shows "Currently: %s"
- Preferred audio (Sub/Dub/Hardsub) — shows "Currently: %s"
- Pre-fetch buffer (10%/20%/30%/50%/100%) — shows "Currently: %s"
- Preferred server (Auto/VidPlay-1/HD-1/Vidstream-2/VidCloud-1/Kiwi-Stream) — shows "Currently: %s"

**Servers:**
- Enable Kiwi-Stream (ON/OFF, default ON) — gates the mapper API call

**Episode metadata:**
- Load episode thumbnails / titles / descriptions (ON/OFF, default ON each)

**Smart Search (s56–s58; ON by default, engine = Google AI Search):**
- Smart Search master toggle (default ON)
- Activation phrase (default `?`; case-insensitive, must be followed by a space; empty = always AI)
- AI engine: Google search / Gemini API
- Gemini API key (user's own key; stored in preference, never shipped)
- Gemini model: **Gemini 3.1 Flash Lite (default, top)** / Gemini 3.5 Flash Light / Gemini 3.8 Flash / Custom model ID
- Test connection (validates key + model with a real generateContent call)
- **Copy response** (default OFF; bottom of the section) — auto-copies query+result on success, query+error+raw response on failure

**Details:**
- Usage instructions (activation-phrase text with the live phrase substituted + examples + latency note)

### Promotional Credit
Every anime's description ends with:
```
[empty line]
Thank the Confused_creature_180
```

### Technical Architecture
- **Self-sustained**: no backend server required — runs entirely on-device
- **LocalProxyServer**: 127.0.0.1 (on-device), PNG header stripping, LRU cache (200 entries), prefetch
- **WebViewFetcher**: uses Android WebView (Chrome's BoringSSL TLS) for Cloudflare WAF-blocked CDNs
- **Per-stream Referer**: each AudioStream carries its own Referer (derived from the iframe host)
- **CloudflareInterceptor**: inherited `client` handles 403/503 from Cloudflare servers
- **Desktop Chrome UA**: `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36`
- **Fork compatibility**: `getVideoList(SEpisode)` override delegates to `getHosterList` + flattens (prevents DNS errors in legacy-pipeline forks)
- **episode.url format**: `/watch/slug/ep-N#fragment` (valid URL path + metadata in fragment)

### Logging
- **Logcat only** (tag "Anikoto"). Capture with: `adb logcat -s Anikoto:*`
- No file logging (no `Download/1118000/` folder, no `WRITE_EXTERNAL_STORAGE` permission)
- `AnikotoLog` object: `i()`, `d()`, `w()`, `e(msg, throwable?)`, `trunc()` methods

---

## DEX Verification

| Check | Result |
|-------|--------|
| Stub! count | 0 ✅ |
| Anikoto class | Present at `eu.kanade.tachiyomi.animeextension.en.anikoto.Anikoto` ✅ |
| extClass | `eu.kanade.tachiyomi.animeextension.en.anikoto.Anikoto` (full path, no dot) ✅ |
| `$$serializer` classes | 23 refs ✅ (prevents R8 serialization crash) |
| WebViewFetcher class | Present ✅ |
| EpisodeMetadataFetcher class | Present ✅ |
| LocalProxyServer class | Present ✅ |
| AnikotoExtractors class | Present ✅ |
| R8 obfuscation | Active (internal classes obfuscated, extension classes kept) ✅ |
| Icons | 5 densities (mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi) ✅ |
| "Thank the Confused_creature_180" | Present ✅ |
| 5 settings categories (Playback, Servers, Episode metadata, Smart Search, Details) | Present ✅ |
| "Currently: %s" on all dropdowns | Present ✅ |
| v16.14 WebView-URL fix markers (`getAnimeUrl`, `animeSlug`, `SINGLE variant`, `best partial`) | Present ✅ (session 61 dex check) |
| v16.15 domain-logic + ladder-scan markers (`already-verified master`, `richer ladder`, `About missing qualities`, `Vidstream-1`) | Present ✅ (session 62 dex check) |
| v16.16 yuzono-alignment markers (`animeWatchPath`, `docHeaders`, `resolveDirectM3u8`, `mapperServerDisplayName`, `HOST_MAP`, MegaPlay HMAC secret) | Present ✅ (session 63 dex check) |
| v16.18 four-quotes-fix markers (`data-id=["']`, `NAME="([^"]+)"` escaped forms) | Present ✅ (session 66 dex check) |
| v16.19 markers (`resolveIframeForTask`, `streamGroupKey`, `serveMasterPlaylist`, `EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio"`, `skipping recorded-bad selectors`, `has_more` Jikan pagination) | Present ✅ (session 67 dex check) |
| v16.12 Smart Search strings (`wrap the anime title in`, `Copy response`, `gemini-3.1-flash-lite`, `Your phrase`, `Query: `) | Present ✅ (session 58 dex check) |

---

## Source Code Location

| Component | Path |
|-----------|------|
| Extension source | `EXTENSIONS/anikoto/DEV/src/en/anikoto/src/main/kotlin/eu/kanade/tachiyomi/animeextension/en/anikoto/` |
| Video pipeline | `.../anikoto/video/` — AnikotoExtractors.kt, LocalProxyServer.kt, WebViewFetcher.kt, Models.kt |
| Metadata fetcher | `.../anikoto/metadata/` — EpisodeMetadataFetcher.kt |
| Episode meta encoding | `.../anikoto/EpisodeMeta.kt` |
| RC4 encoding | `.../anikoto/AnikotoRC4.kt` |
| Filters | `.../anikoto/AnikotoFilters.kt` |
| Logger | `.../anikoto/AnikotoLog.kt` |
| DTOs | `.../anikoto/AnikotoDto.kt` |
| Smart search | `.../anikoto/smartsearch/` — SmartSearch.kt (dual engine, bracket convention) |
| Stubs module | `EXTENSIONS/anikoto/DEV/stubs/` |
| Build config | `EXTENSIONS/anikoto/DEV/src/en/anikoto/build.gradle.kts` |
| Manifest | `EXTENSIONS/anikoto/DEV/common/AndroidManifest.xml` |
| ProGuard rules | `EXTENSIONS/anikoto/DEV/common/proguard-rules.pro` |
| Keystore | `EXTENSIONS/anikoto/DEV/anikoto-release.jks` |
| Keystore info | `EXTENSIONS/anikoto/DEV/keystore-info.txt` |

---

## Build Commands

> ⚠️ **All builds happen on GitHub Actions** (`testplay-byte/EXTENSIONS` → `release.yml`).
> NEVER install the Android SDK in a sandbox (no space). The gradle commands below are
> historical reference only.

```bash
# Test build: dispatch release.yml with {tag: v16.X, publish: false} → artifact only
# Release: tag v16.X → CI builds + creates the GitHub Release
# Full recipe: EXTENSIONS/anikoto/AGENT_ONBOARDING.md §5–§6

# Verify a built APK's signature locally (no SDK build needed):
keytool -printcert -jarfile aniyomi-en.anikoto180-v16.16-release.apk | grep SHA256
# Should show: B4:67:CA:64:0B:A7:...:6A:5A
```

---

## Security Notes

### What protects the extension from copying
1. **R8 minification** — obfuscates internal code (extension classes kept for Aniyomi compatibility, but internal logic is harder to read)
2. **Signed keystore** — someone can't repackage the APK with their own key without changing the package signature (Android rejects signature mismatches on update)
3. **The code is compiled to DEX** — not source code, requires reverse engineering (jadx) to read

### What does NOT protect it
1. **API endpoints** — visible via network proxy (mitmproxy) regardless of code protection
2. **The extension logic** — a determined reverse engineer with jadx + frida can read the code
3. **The keystore password** — stored in the build config (but not in the APK itself)

---

## Author

**Confused_Creature** (code name: 180 / 1118000)

---

*This document contains all critical information about the AniKoto 180 extension APK v16.19. Keep it with the keystore backup.*
