/**
 * Site configuration — shared constants for the download webpage.
 * Served at https://khurram00964.github.io/Extensions/ (GitHub Pages project site).
 */

// The GitHub repo (owner/name) — used for release/download URLs.
export const GITHUB_REPO = "Khurram00964/Extensions";

// Base path matches next.config.ts `basePath`. Prepend to raw asset URLs
// (e.g. <img src={`${BASE_PATH}/icon.png`} />). next/image & next/link handle
// basePath automatically — this is only for raw <img>/<a> tags.
export const BASE_PATH = "/Extensions";

// The GitHub Releases base URL. APKs are attached to releases as assets.
// "latest/download/<filename>" always serves the most recent release's asset.
export const RELEASES_BASE = `https://github.com/${GITHUB_REPO}/releases/latest/download`;
export const ALL_RELEASES_URL = `https://github.com/${GITHUB_REPO}/releases`;
export const REPO_URL = `https://github.com/${GITHUB_REPO}`;

// Per-extension metadata. `version` MUST match the versionName in
// EXTENSIONS/<id>/DEV/src/en/<id>/build.gradle.kts (versionName = "16." + extVersionCode).
// The apk filename comes from base.archivesName.set("aniyomi-en.<id>180-v$versionName").
export type BuildType = "release" | "debug";
export type ExtStatus = "stable" | "beta" | "wip";

export interface ExtensionMeta {
  id: string;
  name: string;
  tagline: string;
  version: string; // e.g. "v16.9"
  build: number;
  date: string;
  status: ExtStatus;
  availableBuilds: BuildType[];
  icon: string; // path under /public, served at `${BASE_PATH}/${icon}`
  letter: string; // 2-letter fallback for avatar
  site: string; // target site domain
  accent: "lime" | "sky" | "coral"; // DESIGN.md neon accent for this card
  features: string[]; // short feature bullets
}

export const EXTENSIONS: ExtensionMeta[] = [
  {
    id: "anikoto",
    name: "AniKoto 180",
    tagline:
      "Anime streaming extension for anikototv.to — 4+ video servers, true multi-audio tracks, concurrent episode downloads, self-healing CDN pipeline, smart search.",
    // ★ v16.17 (session 65): multi-audio (HLS audio renditions + kind="audio" tracks →
    // Video.audioTracks), per-episode proxy registry (concurrent downloads), self-healing
    // segment URLs, ladder merge across CDN candidates, AJAX retries.
    version: "v16.17",
    build: 17,
    date: "December 12, 2026",
    status: "stable",
    // ★ s62: the Release workflow publishes only the signed RELEASE APK for AniKoto
    // (debug APKs exist only for WIP extensions) — advertising "debug" produced a 404 link.
    availableBuilds: ["release"],
    icon: "/icon.png",
    letter: "AK",
    site: "anikototv.to",
    accent: "lime",
    features: ["True multi-audio tracks", "Concurrent downloads", "Self-healing CDN pipeline", "Smart search"],
  },
  {
    id: "animepahe",
    name: "AnimePahe 180",
    tagline:
      "Anime streaming extension for animepahe.pw — popular, latest, search, filters, details, episodes + Kwik HLS video playback.",
    version: "v16.10",
    build: 10,
    date: "June 28, 2027",
    status: "stable",
    availableBuilds: ["release", "debug"],
    icon: "/animepahe-icon.png",
    letter: "AP",
    site: "animepahe.pw",
    accent: "sky",
    features: ["Popular + latest", "Search + filters", "Kwik HLS playback", "Metadata enrichment"],
  },
  {
    id: "mkissa",
    name: "MKissa 180",
    tagline:
      "Anime streaming extension for mkissa.to — catalog, details, episodes, metadata enrichment + 6 video servers (3 working).",
    version: "v16.17",
    build: 21,
    date: "June 29, 2027",
    status: "wip",
    availableBuilds: ["debug"],
    icon: "/mkissa-icon.png",
    letter: "MK",
    site: "mkissa.to",
    accent: "coral",
    features: ["Catalog + details", "6 video servers", "Server toggle settings", "In progress"],
  },
  {
    id: "anidb",
    name: "AniDB 180",
    tagline:
      "Anime streaming extension for anidb.app — catalog, filters, details, episodes + single HLS video server with sub/dub support.",
    version: "v16.1",
    build: 1,
    date: "July 14, 2026",
    status: "wip",
    availableBuilds: ["debug"],
    icon: "/anidb-icon.png",
    letter: "AD",
    site: "anidb.app",
    accent: "lime",
    features: ["Catalog + filters", "Sub/Dub support", "HLS video playback", "In progress"],
  },
  {
    id: "reanime",
    name: "Re:ANIME 180",
    tagline:
      "Anime streaming extension for reanime.to — catalog, search, filters, details, episodes + flixcloud.cc HLS video playback (HD-1/HD-2 × sub/dub).",
    version: "v16.1",
    build: 3,
    date: "July 14, 2026",
    status: "wip",
    availableBuilds: ["debug"],
    icon: "/reanime-icon.png",
    letter: "RE",
    site: "reanime.to",
    accent: "lime",
    features: ["Catalog + search", "Year/season/format filters", "flixcloud HLS playback", "Sub + Dub support"],
  },
  {
    id: "miruro",
    name: "Miruro 180",
    tagline:
      "Anime streaming extension for miruro.tv — 11 providers (AnimePahe, AniKoto, Zoro, 9Anime…), 4 audio types (Sub/Dub/Soft Sub/Hard Sub), AniList metadata, Cloudflare bypass.",
    version: "v16.1",
    build: 1,
    date: "July 14, 2027",
    status: "wip",
    availableBuilds: ["debug"],
    icon: "/miruro-icon.png",
    letter: "MR",
    site: "miruro.tv",
    accent: "sky",
    features: ["11 providers", "Sub/Dub/Soft/Hard Sub", "AniList metadata", "Cloudflare bypass"],
  },
];

// Build the download URL for an extension's APK.
//
// APKs are built + signed by the Release workflow and attached to a GitHub
// Release. The Deploy Pages workflow then copies the latest release's APKs
// into the Pages site at /downloads/<filename>, so download links are
// SAME-ORIGIN. This is important: cross-origin <a download> (pointing at
// github.com) is ignored by browsers and the GitHub release CDN sends no CORS
// headers — so neither the download attribute nor fetch() would work. Serving
// the APKs same-origin from Pages makes <a download> download directly,
// in-page, with no navigation.
//
// Filename pattern: aniyomi-en.<id>180-v<version>-<type>.apk
// (matches base.archivesName.set("aniyomi-en.<id>180-v$versionName") in build.gradle.kts)
export function apkUrl(ext: ExtensionMeta, type: BuildType): string {
  const filename = `aniyomi-en.${ext.id}180-${ext.version}-${type}.apk`;
  return `${BASE_PATH}/downloads/${filename}`;
}
