# Bolt Downloader Native Android

Native Kotlin UI, not a WebView. Connects to the production endpoint https://az-curl-v2.bsr-builds.workers.dev; it never starts or modifies the server automatically. The package is com.boltdownloader.app and the permanent signing certificate is retained. The new release channel (bolt-downloader-native-v*) is separate from the previous com.boltserver.app channel; first installation is separate and subsequent releases support in-place upgrades.

- Native Drive folder navigation, search, refresh, file options, device downloads, explicit confirmation for deletion and folder locking.
- Android Media3 / ExoPlayer with native TV remote controls, media buffer and resume playback. Alternate audio uses one merged media timeline; SRT, VTT and ASS/SSA subtitle selection.
- Socket.IO live task progress, pause/resume/cancel, direct/torrent selection, audio/subtitle extraction and YouTube format selection. The server owns the actual downloads and uploads.
- Native server streaming settings and offline state. Requires an online Bolt Server session.
- Original Bolt icon, Android phone, tablet and TV launcher, API 24–35, package com.boltdownloader.app. Permanently signed native APK.
- No on-device playback or TV hardware verification is implied by a successful Gradle build. The initial native client does not implement parity for every optional website interaction (e.g. manual ZIP extraction).

## UI parity update (v1.2.0)
The app uses native Android Views styled with the original light/dark Bootstrap palette, BOLT DOWNLOADER branding, mobile full-width menu and persistent tablet/TV sidebar. The Dashboard includes Direct URL Downloader, Drive Link Generator, Active Tasks, and Library in the original order. Library uses expandable nested folders, five root items per page, search, sort, and the local arithmetic unlock challenge. Native Media3 fullscreen controls use a blue progress bar, translucent overlays, audio/subtitle selection and fit/fill. No WebView is used. Exact browser CSS rendering and pixel-perfect device parity are not claimed.


## v1.7.8 subtitle controls
The Subtitles menu accepts local SRT/VTT/ASS/SSA documents (read privately on the device, no server upload) and direct HTTPS links. Up to 8 MiB per subtitle, bounded device cache, persisted selected track and per-video/per-track sync. +5s delays cues, −5s advances them; Reset restores 0 seconds. The existing Drive track offset is used until a local timing override is set. No video seek or restart is required.

## v1.7.9 subtitle upload
Validated local files and direct HTTPS links are uploaded through the dedicated native subtitle endpoint into the current video’s Drive parent. Existing URL escapes are preserved and raw path brackets are encoded. The returned Drive ID is listed and selected immediately; the Drive track list is refreshed. Failed uploads keep a local pending track and can be manually retried using the cloud icon. Upload, link, timing, reset and text-size actions are icon-only with accessible descriptions. The server must support the private native subtitle upload endpoint.

## v1.8.0 VobSub extraction
Library → Extract subtitles includes server-advertised VobSub original IDX/SUB and optional SRT OCR formats. Text tracks remain unchanged. Original is the default, OCR can contain recognition mistakes. Matching IDX/SUB files in the same Drive folder can be queued together from the Library file actions; the app uses a unique matching filename prefix for the two downloads. The backend must advertise available bitmap extraction/OCR capabilities.
