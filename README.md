# Tunehall

*Every song you own, one tap away.*

**An Android music player for your own music collection.** It plays straight from a Samba (SMB) share on your home server and from folders on your phone. It has synced lyrics, a lyrics editor, romaji for Japanese lyrics and a full tag editor. There is no database: everything the app knows lives in your music files and in small files next to them, so nothing is lost if you reinstall or switch phones.

> Personal project, installed as a sideloaded APK. Built in Kotlin with Jetpack Compose and Media3. Android 8.0+ (API 26).

---

## Features

### Playback
- Streams directly from an SMB share (no server software beyond Samba), with seeking, plus phone folders picked with Android's folder picker.
- Home address with a **Tailscale** fallback, so the same share works away from home.
- Queue (play next, add to queue, drag to reorder), shuffle, repeat, gapless playback, and the queue is restored after a restart.
- Notification, lock-screen and headset controls; **Android Auto** browse tree (Favorites, Recently added, Most played, Playlists, Albums, Artists).
- Sleep timer (15–90 min with a fade-out, or end of the current song) and playback speed (0.5–2×).
- **Sound**: the phone's equalizer with presets, bass boost, virtualizer, and **ReplayGain** (track/album, from `REPLAYGAIN_*` or Opus `R128_*` tags).

### Library
- Songs, Albums, Artists, Genres, **custom Tags** (multi-valued) and a Folders view of each source.
- The first scan shows songs as they are found, and later scans only read new or changed files.
- Search across title, artist, album, genres and tags, with genre and tag filter chips.
- Playlists saved as plain **`.m3u8`** files in `Music/Playlists/`, plus smart lists (Favorites, Recently added, Most played, Recently played).
- Favorites and play counts in `Music/.musicplayer/stats.json`, merged when several phones change it.

### Lyrics
- Synced lyrics that follow playback; tap a line to jump there. Unsynced lyrics are shown as plain text.
- Lookup order: `Song.lrc` next to the song → lyrics in the file's tags → [LRCLIB](https://lrclib.net). Lyrics found online are saved as `Song.lrc`.
- Manual LRCLIB search, and a **lyrics editor** with a "tap to sync" mode, offset and undo.
- **Romaji for Japanese lyrics**: a button on the lyrics screen shows each line in romaji with the original underneath. It runs offline: [Kuromoji](https://github.com/atilika/kuromoji) reads the kanji and the app converts the result to Hepburn romaji.

### Tag editor
- Edit title, artist, album, album artist, year, track, disc, composer, genres, custom tags and cover art.
- Batch edit a whole album, artist, genre or tag; fields that differ are left alone unless you type in them.
- Safe writes: the file is edited as a copy, checked, then swapped in over the original. Supports MP3, FLAC, M4A, OGG and Opus (via TagLib).

## Where your data lives

| What | Where |
|---|---|
| Tags, genres, custom tags, cover art | Inside the audio files |
| Lyrics | `Song.lrc` next to `Song.flac` (or embedded in the file) |
| Playlists | `Music/Playlists/*.m3u8` |
| Favorites and play counts | `Music/.musicplayer/stats.json` |
| Library index | `library-index.json` in app storage: a cache, safe to delete, rebuilt by a rescan |

Custom tags are stored as a `TAGS` field: repeated Vorbis comments in FLAC/OGG/Opus, `TXXX:TAGS` in MP3, and a freeform `----:com.apple.iTunes:TAGS` atom in M4A.

## Build

Needs **JDK 17+** and an **Android SDK with platform 36**. Set `sdk.dir` in `local.properties`.

```powershell
./gradlew test
```

```powershell
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r` (adb is in the SDK's `platform-tools` folder) or copy it to the phone.

## Server setup (Samba)

The app needs one SMB share of your music folder that it can **read and write**, because it edits tags, writes `.lrc` files, playlists and `stats.json`. In short, on Ubuntu:

1. `sudo apt install samba`, then `sudo smbpasswd -a youruser`.
2. Add a `[Music]` share to `/etc/samba/smb.conf` with `read only = no`, and set `server min protocol = SMB2` in `[global]`.
3. `sudo systemctl restart smbd`, and allow port 445 **only** from your home network (and Tailscale). Never open it to the internet.
4. Give the server a fixed IP in your router.

The full steps are in [PLAN.md, section 7](PLAN.md#7-ubuntu-server-setup-samba). [server-setup-prompt.md](server-setup-prompt.md) is a prompt you can give an AI assistant on the server to do the setup step by step, including Tailscale.

## First run on the phone

1. Open **Settings** in the bottom bar (sources are managed there).
2. Fill in **Add network folder**: home address (`smb://192.168.1.20/Music`), optional Tailscale address, Samba username and password.
3. Tap **Test connection**. The write test must pass (tags, lyrics and playlists need it).
4. Tap **Save source**. The first scan reads every file's tags; later scans only read new or changed files.

Phone folders can be added from the same screen.

## Test against your Samba share from the PC

`SmbFileSystemIntegrationTest` lists the share, reads the start and end of one audio file, then writes and deletes `.musicplayer/integration-test.txt`. It is skipped unless these are set:

```powershell
$env:SMB_TEST_URL = "smb://192.168.1.20/Music"
$env:SMB_TEST_USER = "youruser"
$env:SMB_TEST_PASSWORD = "your samba password"
./gradlew :core:test --tests "*SmbFileSystemIntegrationTest*" -i
```

## Project layout

| Module | What's in it |
|---|---|
| `core/` | Plain Kotlin, unit-tested on the JVM: song model, SMB file system (smbj), library scanner and index file, library queries, tag mapping, LRC parser, LRCLIB client, romaji, M3U8, stats |
| `app/` | Android: phone folders (SAF), TagLib tag reader/writer, Media3 playback service, Android Auto, Compose UI |

**Built with:** Kotlin · Jetpack Compose (Material 3) · AndroidX Media3 · smbj · TagLib · OkHttp · kotlinx.serialization · Kuromoji

## Status

All planned phases are written and the unit tests pass. It runs on a real phone, but some parts are not fully checked yet: Android Auto, and tag writing on real files over SMB (**back up your Music folder before using the tag editor**). See the progress log in [PLAN.md](PLAN.md).
