# Session 67 — All Servers Visible + Fast Resolution + Default Audio Language (v16.19)

**Date:** 2026-12-12
**Task:** User report after testing the v16.18 install (update to 16.18 worked, search OK,
details/metadata "somewhat" OK): (1) **only HD1 and HD2 show** — VidStream-1/VidStream-2
"did not most definitely show"; (2) **video source resolution takes a lot of time**;
(3) **no language selected by default** when playing the dub entry (user expects English
pre-selected — had to pick it manually); (4) "some things issues with the metadata — look
into them a bit"; (5) if the signing secrets could be recovered so updates install over
the ORIGINAL pre-v16.17 key, great — else bear with it (they cannot; see session-65
verdict, unchanged). User directive: take your time, handle things properly, everything in
the NEW repo.

## Live evidence gathered first (harness17 run.log + fresh probes)

The v16.17-era harness log + a fresh live run of three shows (Dorohedoro S2, Dr. Stone
Science Future Part 3, Kusunoki's Garden of Gods) show the site's server lineup is now
**10–15 entries** (SUB ×5, HSUB ×5 where present, DUB ×5 — HD-2, Vidstream-2, HD-1,
Vidstream-1, VidPlay) that collapse to very few unique streams:

| Show | Tasks | Unique streams | Live data-ids |
|---|---|---|---|
| Dorohedoro S2 ep-1 | 10 | 6 groups (sub: megaplay + videojs + vidtube; dub: same) | 174612 sub / 174629 dub |
| Dr Stone SF P3 ep-1 | 15 (SUB+HSUB+DUB) | 9 groups | — |
| Kusunoki's Garden ep-1 | 5 (SUB only) | 3 groups | 174730 |

All five SUB entries carry the same data-id (e.g. 174612) through different player URLs:
HD-2 `megaplay.buzz/stream/…/sub?s=bcdn`, Vidstream-2 bare, HD-1 `?s=tcdn`,
Vidstream-1 `megaplay.buzz/videojs/stream/…/sub`, VidPlay `vidtube.site/stream/…/sub`.

Also live-verified: **vidtube.site's bcdn master 403s OkHttp on every call** (megaplay's
bcdn is fine — the 403 is Referer-dependent), so each VidPlay extraction burned
getSourcesNew+getSources on bcdn before tcdn won.

## Fix 1 — two-phase resolution replaces the cross-name dedup

v16.18 resolved ALL tasks in parallel (≈10 full extractions, ~60–70 requests) and then
DEDUPED identical ladders away — leaving only the first server name per group (HD-1/HD-2)
visible while paying 5× the extraction time. That dedup (session 60/65, key = audioLabel +
quality ladder + first segment) is now REMOVED and replaced by:

- **Phase 1** `resolveIframeForTask` — every token → iframe URL (one cheap GET each).
- **Phase 2** `streamGroupKey` — group tasks whose iframes identify the same stream:
  same host + path after stripping `?s=` CDN selector, `#fragment`, and the `/videojs`
  page-skin prefix (live-verified to imply the same data-id). Mapper tasks keep the FULL
  URL as key (the Kiwi `#fragment` IS the encoded stream — stripping it would wrongly
  merge different streams).
- **Phase 3** — ONE representative extraction per group (parallel across groups), with
  member-iframe fallback on failure and the preferred-server member's iframe first
  (its `?s=` CDN choice is what the user's preferred server plays through).
- **Phase 4** — relabel the group's stream for EVERY member server name
  (`stream.copy(hosterName=…, audioLabel=…)`).

Harness results: **all 15/10/5 server names visible on every show** (the exact
"vidstream-1/2 don't show" bug), extractions 10→6 and 15→9.

## Fix 2 — resolution speed

1. Grouping itself (fewer extractions — above).
2. **WebView master fetch gated to the LAST s-candidate** (`allowWebView` param on
   `fetchAndVerifySources`). v16.18 attempted the 2–30s WebView fetch after EVERY failed
   OkHttp master (per candidate × per endpoint) — vidtube.site+bcdn alone could burn two
   WebView timeouts per extraction. bcdn-first order means healthy episodes never pay it.
3. **Definitive master-403 memory**: a `HTTP 403` master failure records
   (playerHost, s) in a process-wide `hostBadSelectors` set; later resolutions skip the
   pair (blank default CDN never recorded — it is the only WebView-reachable fallback for
   some episodes; if every candidate were recorded bad the full list is used — self-heal).
   Live-verified: the 2nd show's VidPlay extraction logged "skipping recorded-bad
   selectors on vidtube.site: bcdn" and went straight to tcdn.

## Fix 3 — default audio language (the root cause lives in the app's external-track race)

App-side chain (verified in aniyomiorg/aniyomi source): `PlayerActivity.setupTracks()`
adds extension `Video.audioTracks` to mpv via `audio-add <url> auto <title>` — mpv's
"auto" flag means NOT selected; the app's `onFinishLoadingTracks()` then sets
`player.aid` — but it runs once, and can run BEFORE the async external-track
registration lands (video-only playlist ⇒ first loadTracks sees no audio ⇒ aid never
set; later loads skip the default-selection pass). Result: "no language selected by
default" — exactly the user's report.

Extension-side fix (no app dependency): **bake the renditions into the playlist.**
`LocalProxyServer` gains a `/master/<stream>/<quality>.m3u8` route serving a real master
playlist: one `#EXT-X-STREAM-INF` for the quality's variant (referencing the existing
`/variant/…` media playlist) plus one `#EXT-X-MEDIA TYPE=AUDIO` per HLS audio rendition —
`NAME`, `LANGUAGE` (ISO), `AUTOSELECT=YES`, and **`DEFAULT:YES` on English when present,
else the first rendition**. `Video.videoUrl` for rendition-carrying streams now points at
`/master/…`, so mpv treats the languages as INTERNAL tracks and auto-selects the default
one on open; the track sheet lists them with NAME/LANGUAGE; the app's preferred-language
matching (TrackSelect regex `\beng|en\b`) also sees proper codes.

- Downloads unaffected: the app's ffmpeg download maps `-map 0:v` + `-map 0:a?` from the
  video input — the renditions ride along inside the master.
- `getAudioTracks(streamIndex, playlistOnly=true)` now returns ONLY direct-file tracks
  (isPlaylist=false) as external `Video.audioTracks` — renditions are baked, so surfacing
  them externally too would show every language twice.
- Streams without renditions keep the plain `/variant/…` URL and the old behavior.
- Harness: master playlist served and verified (English=DEFAULT:YES, AUTOSELECT=YES,
  variant referenced); variant + segment serving still OK.

## Fix 4 — metadata

1. **Jikan pagination**: v16.18 fetched page 1 only (100 episodes); long shows (One Piece
   = 366+ on this site) enriched only eps 1–100 — "some episodes have metadata, some
   don't". Now follows `has_more`/`last_visible_page` up to 6 pages (600 eps).
2. **Placeholder-title guard**: Jikan often lists "Episode 12"-style placeholders; those
   now count as absent so Anikage/Kitsu (or the site's own real d-title) win instead of
   overwriting the site's title with "EP 12 - Episode 12".
3. **Details page**: added the "Episodes: N" row to the description block; the site's
   "24m min" duration is cleaned to "24m" (only when the remainder still ends in "m").
4. Details-page selectors re-verified live against current HTML (binfo/poster/h1.title/
   names/synopsis/bmeta meta rows/Genres/Studios/i.rating all present; episode list
   carries real `span.d-title` titles + `li@title` fallback — unchanged).

## Signing-secrets question (unchanged verdict)

The ORIGINAL pre-v16.17 keystore is not recoverable (old account Actions disabled at the
account level; secrets unreadable via API; no copy anywhere — session 65). Devices on
old-key builds still must uninstall once; v16.17+ (current key) update in place — the
user's 16.17→16.18 in-app update confirmed this chain works.

## Verification

- **Local harness (harness19)**: real extension sources (Android-only bits patched to
  JVM equivalents), full pipeline over 3 live shows: 30 tasks → all 30 server names
  visible, groups 6+9+3, 0 failures, 403-memory working across shows, proxy variant +
  segment + master playlist serving verified. `scripts/run-harness19.sh`,
  log at `work/harness19/out/run.log`.
- **Gradle**: `:src:en:anikoto:assembleRelease` builds clean (v16.19, versionCode 19,
  314 KB release APK). NOTE: Maven Central 429-rate-limited this sandbox — builds use
  `scripts/aliyun-mirror.init.gradle.kts` (mirror-prepending init script; repo untouched).
- **GitHub Actions**: tag `v16.19` → Release workflow (signs with the repo keystore
  secrets, publishes the GitHub Release).
