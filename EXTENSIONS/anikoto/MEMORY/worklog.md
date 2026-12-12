
---
Task ID: anikoto-session-58
Agent: Main Agent (Z.ai Code)
Task: v16.12 RELEASE — user feedback on v16.13 test build: fix Google-engine title extraction (bracket convention [{[Title]}]), fix Test-Connection HTTP 400, model list reorder (3.1 Flash Lite default, no Recommended label), defaults (Smart Search ON / Google engine), new "Copy response" toggle, Details section rewrite, publish as 16.12 (not 16.13).

Work Log:
- Test key experiments: 3.x models REJECT thinkingConfig.thinkingBudget (bare 400 INVALID_ARGUMENT — the exact user-reported Test-Connection error); without it, payloads pass validation (geo-block FAILED_PRECONDITION only); bogus model 404s → all three 3.x ids exist. thinkingConfig now gated to gemini-2.5* + retry-on-400.
- Google-engine failure root-caused from the user's pasted response: S2's 80-char cap included the "(Japanese title: …)" parenthetical (118-char sentence never matched); S7 skipped " is " lines. Fix: S0 lenient [{[ ]}] parser (both engines bracket-instructed; Google gets a SHORT query suffix — live-verified AI Mode compliance via scrapling), S1/S2 stop at "(" + cap 100, S2c + S6b added, S7 parenthetical-first + cap 120. Validator: 3/3 PASS on real responses.
- Settings: model list 3.1/3.5/3.8+custom (3.1 default, top, no Recommended text), Smart Search ON default, engine default google, "Copy response" toggle (default OFF; query+title on success, query+error+raw on failure), Details category with the user's exact usage text (live phrase substitution).
- Release chain: commit 1153651 → tag v16.12 → Actions run 34767453979 SUCCESS → dist repo 0ff5f25 (repo branch, surgical) + 8cb181d (main/Pages) → distro Release v16.12 with APK asset.
- Verified: APK sha256 e014d92d… == staging, cert B4:67:CA:…:6A:5A == repo.json, manifest 16.12, new strings in dex, index.min.json code=12, old APKs still 200.
- Docs: session log 58, module 06 update, worklogs, AGENT_ONBOARDING, TOOLS.md session-58 tool report.

Stage Summary:
- v16.12 RELEASE is LIVE (index code 12 / version 16.12). Both user-reported bugs fixed with hard evidence; all UI changes per the user's verbatim spec. Testers on the v16.13 test build must sideload 16.12 manually (13 > 12 so no in-app update prompt).

---
Task ID: anikoto-session-59
Agent: Main Agent (Z.ai Code)
Task: CLOSE-OUT per user ("everything is working… stopping here… let's meet again when something breaks") — verify GitHub backup, finalize all documentation, guarantee next-agent startup readiness, ntfy.

Work Log:
- Verified backup end-to-end: dev repo main == origin (31bc0bb); dist repo repo/main == origin (0ff5f25 / 8cb181d, clean); v16.12 Releases on both repos; index.min.json code 12 live; secrets not tracked in git.
- Fixed every stale "START HERE" doc to v16.12 facts: EXTENSION.md (identity/hashes, GH-Actions-only build, session-58 status, 5 categories), APK_INFO.md (v16.12 sheet w/ MD5+SHA256, full Smart Search + Details settings), EXTENSIONS/README.md + repo-root MEMORY/EXTENSIONS.md registries (v16.12 Build 12).
- Module docs: 05-settings.md corrected (Smart Search default ON, engine google, Copy response, pointer to 06's current spec), 06-smart-search.md header bumped (content already s58-current).
- Workflow folder: REFERENCE.md current-facts → code 12/16.12 + 16.12 release-history row + release-chain line + v16.13-sideload warning; TROUBLESHOOTING.md open-items → CLOSE-OUT state (nothing open) + next-time watchpoints; WORKFLOW.md header + Golden-Rule-6 number-reuse exception; README.md step 0 = committed AGENT_ONBOARDING.md entry point. All 5 files re-synced byte-identical to MEMORY/workflow/sandbox/.
- Wrote session log 59 (close-out) + this worklog entry + repo-root worklog.
- Sent ntfy THE-TASK-IS-DONE close-out ping.

Stage Summary:
- Project CLOSED in fully working state: v16.12 RELEASE live, everything user-confirmed, all docs at v16.12 facts, backup verified. Next agent: clone → EXTENSIONS/anikoto/AGENT_ONBOARDING.md → MEMORY/workflow/ → latest session logs.

---
Task ID: anikoto-session-60
Agent: Main Agent (Z.ai Code)
Task: User bug report — Exiled Heavy Knight ep-12 (latest) resolves NO streams; plus improve metadata fetching (some series never load), handle AniList outages gracefully; TEST BUILD only (no release).

Work Log:
- Sandbox restored from scratch: both repos cloned with fresh user PATs, workflow docs copied from repo mirror to /home/z/anikoto-workflow/, SECRETS.md rewritten, tree-sitter(+kotlin)+pycryptodome installed, git identity set.
- Live recon (paced Python, artifacts /home/z/recon/): traced watch page → episode list → server list → per-server resolve → iframe → getSources×2 → AES decrypt → master → variant → segment for ep-12 AND ep-11. Found new server lineup (Vidstream-2, Vidstream-1beta, HD-2; VidPlay-1/HD-1/VidCloud-1 gone), all three = same megaplay data-id 179714; enc constants unchanged (newclient.min.js?v=4.17 still has i?LMTAx0Q6,:}50U / W0;27ToaUpl_P%'c); bcdn→ncdn.imgnex.top fully OkHttp-friendly (200/200/200); tcdn/default→fetch.nexabloom.top master 403 (variants fine, master-only block).
- Root cause: v16.12 candidate loop accepted a candidate at master-stage (WebView-verified) then died on variants without trying bcdn. Post-mortem: MEMORY/issues-resolutions/05-no-streams-fresh-episodes-candidate-loop-trap.md.
- Fixed streams: candidate loop verifies master AND variants, falls through; bcdn-first order; per-variant WebView fallback (loadVariantPlaylists); dedup identical streams; server picker refreshed.
- Fixed metadata: no poisoned empty cache; parallel Jikan∥AniList∥Kitsu; short-timeout client (8/12/20s); AniList OkHttp-first + WebView fallback + cached-id outage degradation; Jikan 429 retry; Kitsu 8s deadline; 25s enrich ceiling.
- Quality gate: tree-sitter parse OK ×4 files; static audit (leftover refs cleaned, nullable-dedup pattern fixed, imports verified).
- Pushed 1b46982 to main; dispatched release.yml (tag v16.13, publish=false) → run 35263287060; artifact test-build-apks-v16.13 for the user. NO tag/Release/dist-repo changes.
- Docs: session log 60, this worklog, post-mortem 05, sites/servers.md addendum.

Stage Summary:
- v16.13 TEST BUILD: 0-stream fresh episodes root-caused (candidate-loop trap) + fixed; metadata pipeline hardened (cache poisoning + AniList outages + timeouts); three duplicate server entries now collapse to one. Awaiting user test; release as v16.14 after confirmation.

---
Task ID: anikoto-session-67
Agent: Main Agent (Z.ai Code)
Task: User report after testing v16.18 — (1) only HD1/HD2 show (Vidstream-1/2 missing), (2) resolution takes very long, (3) no language selected by default on the dub entry (expect English pre-selected), (4) "some things issues with the metadata" — look into them. All work in the NEW repo.

Work Log:
- Sandbox restored (repos re-cloned, SDK/licenses/platform-34 reinstalled; Maven Central 429-limited this IP → aliyun-mirror init script for local gradle builds only).
- Live recon (harness19 — real extension sources, 3 shows: Dorohedoro S2, Dr Stone SF P3, Kusunoki's Garden): the site lists 10–15 server entries (SUB/HSUB/DUB × HD-2/Vidstream-2/HD-1/Vidstream-1/VidPlay) that collapse to a few unique data-ids (sub 174612 / dub 174629 / 174730). v16.18 resolved ALL tasks then ladder-deduped the identical streams away → only HD-1/HD-2 visible, at 5× the extraction cost. Also live-verified: vidtube.site+bcdn master 403s EVERY call (Referer-dependent).
- Aniyomi app-source analysis (sparse clone aniyomiorg/aniyomi): PlayerActivity.setupTracks adds extension Video.audioTracks via `audio-add <url> auto <title>` (mpv "auto" = never auto-selected); onFinishLoadingTracks sets aid once and can run BEFORE async external tracks register → nothing selected by default. Root cause of the default-language report lives in that race — fixed extension-side by baking renditions into the playlist.
- Fixes (Anikoto.kt, AnikotoExtractors.kt, LocalProxyServer.kt, EpisodeMetadataFetcher.kt, build.gradle.kts):
  1. Two-phase resolution: resolveIframeForTask (tokens→iframes) → streamGroupKey (host+path minus ?s=, #fragment, /videojs skin; mapper keeps full URL) → ONE representative extraction per group (member fallback, preferred-server iframe first) → relabel copies for every member name. Cross-name ladder dedup REMOVED. All server names visible again; extractions 10→6 / 15→9.
  2. Speed: WebView master fetch gated to the LAST s-candidate; definitive master-403 (playerHost, s) pairs remembered process-wide (hostBadSelectors) and skipped (blank default CDN never recorded; full-list self-heal).
  3. Default audio: /master/<stream>/<quality>.m3u8 route serves a real master (EXT-X-MEDIA per rendition, DEFAULT:YES on English-when-present else first, AUTOSELECT=YES, LANGUAGE=ISO) → mpv internal tracks, auto-selected on open; Video.videoUrl points there for rendition streams; getAudioTracks(playlistOnly=true) returns only direct-file tracks externally (no doubles); downloads ride -map 0:a?.
  4. Metadata: Jikan pagination (has_more/last_visible_page, ≤6 pages); placeholder-title guard ("Episode 12" no longer overrides real titles); details gains Episodes row + "24m min"→"24m" cleanup.
- Verified: harness19 live — all server names visible on every show, groups 6+9+3, 0 failures, 403-memory works across shows, proxy variant+segment+master serving OK (English=DEFAULT:YES). Gradle assembleRelease OK (v16.19, code 19). Tag v16.19 → Actions Release success; APK 314,522 B, cert SHA-256 6d7b1f80…538 (SAME as v16.17/18 — in-place update works), APK SHA-256 51baa902…4d022. DEX markers verified (resolveIframeForTask/streamGroupKey/serveMasterPlaylist/EXT-X-MEDIA/skipping recorded-bad/has_more).
- Signing-secrets question (user asked): original pre-v16.17 keystore still unrecoverable (session-65 verdict unchanged) — devices on old-key builds uninstall once; v16.17+ chain confirmed working by the user's own 16.17→16.18 update.

Stage Summary:
- v16.19 RELEASE live: full server list restored, resolution ~2.5× faster, English auto-selected by default where renditions exist, long-show metadata fixed. Awaiting user test.
