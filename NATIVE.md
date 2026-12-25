# Bolt Server Native Android

Native Kotlin UI, not a WebView. Connects to the configured, existing HTTPS Bolt Server endpoint; it never starts or modifies the server automatically.

- Native Drive folder navigation, search, refresh, file options, device downloads, explicit confirmation for deletion and folder locking.
- Android Media3 / ExoPlayer with native TV remote controls, media buffer and resume playback. Alternate audio uses one merged media timeline; SRT, VTT and ASS/SSA subtitle selection.
- Socket.IO live task progress, pause/resume/cancel, direct/torrent selection, audio/subtitle extraction and YouTube format selection. The server owns the actual downloads and uploads.
- Native server streaming settings and offline state. Requires an online Bolt Server session.
- Original Bolt icon, Android phone, tablet and TV launcher, API 24–35, package com.boltserver.app. Branch-only test signing; never for Play Store production distribution without a private release key.
- No on-device playback or TV hardware verification is implied by a successful Gradle build. The initial native client does not implement parity for every optional website interaction (e.g. subtitle timing offset editing, local subtitle uploads, manual ZIP extraction).

## UI parity update (v1.2.0)
The app uses native Android Views styled with the original light/dark Bootstrap palette, BOLT DOWNLOADER branding, mobile full-width menu and persistent tablet/TV sidebar. The Dashboard includes Direct URL Downloader, Drive Link Generator, Active Tasks, and Library in the original order. Library uses expandable nested folders, five root items per page, search, sort, and the local arithmetic unlock challenge. Native Media3 fullscreen controls use a blue progress bar, translucent overlays, audio/subtitle selection and fit/fill. No WebView is used. Exact browser CSS rendering and pixel-perfect device parity are not claimed.
