# Project Index — Aniyomi Extensions

> Quick top-level pointer. Read `STARTUP_PROMPT.md` for the full startup prompt.

## Extensions

| Extension | Status | Version |
|---|---|---|
| **AniKoto 180** | ✅ Stable | v16.17 (Build 17) |
| **AnimePahe 180** | ✅ Stable | v16.10 (Build 10) |
| **MKissa 180** | 🚧 In progress (3/6 servers) | v16.17 (Build 17) |

## Quick links

- **Build guide**: `EXTENSIONS/HOW_TO_BUILD_EXTENSION/README.md`
- **Extensions registry**: `MEMORY/EXTENSIONS.md`
- **Project rules**: `MEMORY/PROJECT_RULES.md`
- **Shared worklog**: `worklog.md`
- **Startup prompt**: `STARTUP_PROMPT.md`
- **Restore guide**: `RESTORE.md`
- **Repo**: https://github.com/Khurram00964/Extensions
- **Download webpage**: https://khurram00964.github.io/Extensions/
- **Environment**: `.android-env.sh` (source before every build)

## Environment setup

```bash
source /home/z/my-project/.android-env.sh
# JDK 17 at /home/z/my-project/JDK/jdk-17.0.13+11
# Android SDK at /home/z/my-project/ANDROID_SDK
```

## Current focus (session 65)

AniKoto v16.17 — multi-audio tracks (HLS audio renditions + kind="audio" player
tracks → `Video.audioTracks`), per-episode proxy registry (concurrent downloads),
self-healing segment URLs, ladder merge across CDN candidates, AJAX retries.
See `EXTENSIONS/anikoto/MEMORY/session-logs/2026-12-12_session-65_multi-audio-concurrency.md`.
