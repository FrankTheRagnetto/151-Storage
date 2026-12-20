# 151 Storage

An Android file manager and universal viewer for your phone and your own cloud (WebDAV or SFTP), with a twin desktop app for Linux. No ads, no tracking.

Part of The 151 Universe family of apps.

## Download

Version 0.11.19, from the [latest release](https://github.com/FrankTheRagnetto/151-Storage/releases/latest):

- **Android**: [151-storage-0.11.19.apk](https://github.com/FrankTheRagnetto/151-Storage/releases/latest/download/151-storage-0.11.19.apk)
- **Linux (x64)**: [151-storage-0.11.19-linux-x64.tar.gz](https://github.com/FrankTheRagnetto/151-Storage/releases/latest/download/151-storage-0.11.19-linux-x64.tar.gz) – unpack it and run `./151-storage` (Java is included). For the cloud tab it uses `rclone`; `mpv` plays videos.

**Android** – download the APK on the phone, open it and allow your browser to install apps when Android asks. If you already have a copy of this app that you built yourself, uninstall it first: Android does not update an app signed with a different key. Release APKs are signed with the certificate SHA-256 `BA:F6:6C:75:55:C0:EE:8A:72:ED:FF:86:93:2B:78:A5:97:37:A5:8E:F8:B0:FE:D2:27:D2:D9:D6:8C:64:8F:B1` (`apksigner verify --print-certs <file>.apk`).

Every release lists the SHA-256 of its files in its notes.

<img src="docs/screenshots/storage-phone.png" alt="First start on a clean phone" width="720">

*First start on a clean phone.*

## Known limits

- No Windows or macOS build: the desktop app plays video through mpv on X11 and talks to KDE for the phone over USB.

## What it does
- **Media** – photos and videos by album, newest/oldest/largest, from the phone and from the cloud, with thumbnails made on the phone.
- **Docs** – opens almost any file offline: PDF, Word, Excel, PowerPoint, OpenDocument, EPUB, comics (CBZ/CBR), Markdown (Obsidian-style), code, archives (ZIP, RAR, 7z), mail (EML/MSG), e-invoices, diagrams, GeoJSON and more.
- **Phone** – the phone's folders like a classic file manager: select (folders too), sort, search, rename, move, copy, info, open with, favourites, trash.
- **Cloud** – browse any WebDAV service (Nextcloud and others): stream videos, download, keep folders "on the phone" for offline use, delete to the cloud's trash.
- **Upload** – sends photos to a folder named after the month they were taken, skips duplicates, and keeps its queue across restarts.

## Desktop (Linux)
`desktop/` is the PC twin of the phone app (Compose for Desktop), on the same rules (`core/`, shared by phone and PC):
the same Media, Docs, Phone and Cloud places, the cloud read through `rclone` (an SFTP remote with a key file in your
`rclone.conf`). Optional helpers it calls when present: `rclone` (cloud), `mpv` (video), `bsdtar` (archives),
`kioclient` (phone over USB, KDE), `gio` (system trash).

```
./gradlew :desktop:run                    # start it from the source
./gradlew :desktop:createDistributable    # self-contained app with its own Java runtime:
                                          # desktop/build/compose/binaries/main/app/151-storage/bin/151-storage
```

## Build
Requirements: JDK 21 and the Android SDK (compileSdk 36); the Android SDK is needed for the desktop build too, because
`core/` is a Kotlin Multiplatform module with an Android target.

```
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease      # unsigned unless you add a key (below)
./gradlew :app:testDebugUnitTest :core:jvmTest :desktop:test   # unit tests on the JVM
```

Signing is optional: put `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and your keystore in `.signing/` (ignored by git) to sign debug and release with your key. Without it, debug uses the Android debug key and release is unsigned.

## Tests
- `tools/web-test/` – the document viewer pages, in a real Chromium (Playwright): `PW_CORE=<path to playwright-core> bash tools/web-test/run-all.sh`. The first run makes the synthetic samples (needs Ghostscript and Pillow) and downloads the public sample files listed in `tools/web-test/fetch-real-samples.sh`.
- `tools/emu-test/` – cloud, uploads and thumbnails on an Android emulator against a throwaway Apache WebDAV server in Docker.
- `bash tools/test-all.sh` runs the Gradle unit tests (core, desktop, phone) and the viewer pages, and exits non-zero if anything fails. The emulator tests are run by hand.

All test files are synthetic (`tools/web-test/make-samples*.py`, `tools/emu-test/make-*-fixtures.py`). Code comments are in Italian.

## License
The app code is released under the MIT License (see `LICENSE`).

Bundled third-party code keeps its own license, each next to it:
- `app/src/main/assets/pdfjs/` – PDF.js (Apache 2.0) and its fonts and decoders.
- `app/src/main/assets/lib/*/LICENSE` – docx-preview, DOMPurify, fflate, highlight.js, JSZip, KaTeX, libarchive.js, mammoth, markdown-it (+ footnote, mark), Mermaid, UTIF, SheetJS.
- Fonts Archivo, EB Garamond and JetBrains Mono – SIL Open Font License, see `app/src/main/assets/viewer/fonts/OFL-*.txt` (the same fonts are in `app/src/main/res/font/`).
- AndroidX, Material Components, OkHttp, JSch, Compose Multiplatform, JNA, metadata-extractor, kxml2, org.json – fetched by Gradle under their own licenses.

A personal project, shared as is: no support, but issues are welcome.
