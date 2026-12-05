# RDM — Minimal Android Download Manager

A black-and-white, no-bloat Android download manager inspired by ADM, rebuilt from scratch.

## Features
- Multi-connection download engine (up to 16/32 parts per file), pause / resume
- Simultaneous downloads, speed limiter, automatic file categorisation (video, music, archive, document, app)
- Scheduled mobile-data ON/OFF — the core feature — via **Shizuku** (non-root shell access, `svc data enable/disable`) with verified before/after state readout: no silent buttons, every action reports its result
- Custom Doran typeface, minimal luxury UI

## Tech
Kotlin / Java, Android SDK, Shizuku API (13.1.5), no Gradle bloat — built with a custom `build.sh` pipeline (aapt2 → javac → d8 → zipalign → apksigner)

## Status
Working APK v1.1 (package `com.rez.rdm`). Built and tested on a non-rooted device.
