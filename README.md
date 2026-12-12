# SuperFiles

A file manager for Supernote tablets (Manta, Nomad), made to be sideloaded.

Supernote's own file manager shows only its own folders, and plugins may look inside only six of them. SuperFiles is an ordinary Android app with access to all files, so it sees the whole of the tablet's storage, hidden files and folders included, any SD card, and whatever of the system Android lets an app read.

- **Browse** Internal storage, an SD card, Android's own Documents folder or the whole system. Sort by name, newest or largest; show or hide hidden files.
- **Move, copy, rename, delete and make folders.** Long-press an item for what can be done with it, or tap **Choose** to pick several. Move and copy work like cut and paste: pick, open the folder it should go to, tap **Move here** or **Copy here**. Nothing is ever written over: a name that's taken gets " (2)". A document's annotations (`book.pdf.mark`) go wherever the document goes.
- **Open** notes, PDFs and books in the Supernote's own apps from wherever they are. Other files show their size and date, and their text when they have any.

One use: keep a private notebook out of the Note folder, where sync and plugins see it, by moving it to a folder that isn't synced, and open it from there.

**Mind the sync.** Moving a notebook out of a synced folder (Note, Document, MyStyle…) counts as deleting it there: the cloud and your other tablets lose it too. Moving it back brings it back.

## Install

1. Settings → Security & Privacy → **Sideloading** on.
2. Copy `SuperFiles.apk` to the tablet and install it (or `adb install SuperFiles.apk`).
3. Open SuperFiles and allow access to all files. If the tablet shows no screen for that, run `adb shell appops set io.github.weedwhitesandwine.superfiles MANAGE_EXTERNAL_STORAGE allow`.

## Build

No Gradle: `android/build.sh` runs javac, d8, aapt2, zipalign and apksigner. It needs a JDK (17+) and the Android SDK with build-tools 35.0.0 and platform android-35. Set `SUPERFILES_KEYSTORE` and `SUPERFILES_KS_PASS` to sign with your own key; without them a throwaway key is made in `android/build/`. `android/icon-src/make_icon.py` redraws the icon (needs `rsvg-convert`).

## Licence

MIT
