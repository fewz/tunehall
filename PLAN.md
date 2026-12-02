# Android Music Player — Project Plan (v3)

A Symfonium-style Android music player, written in **native Kotlin**, that plays music from:
- **Phone folders** (music stored on the phone), and
- **Network folders**: the `Music` folder on your Ubuntu server, reached **directly over SMB (Samba)**. No Emby.

It has synced lyrics, a lyrics editor and a tag editor. All data is stored **in the music files and files next to them**, not in a database.

> Status: **Phase 0–6 code done (2026-12-02), not yet tested on a phone or against the real Samba share.** Design approved: [design canvas](https://claude.ai/artifact/2UmNTGRZWXTgA9jKjm6T6f).

### Progress log
- **Done (builds, 26 unit tests pass):** Gradle project (`:core` pure Kotlin + `:app` Android); SMB file system with home + Tailscale fallback and safe temp-file + rename writes; phone folders (SAF); TagLib tag reading (over SMB through a proxy file descriptor, so only tag bytes are fetched); scanner + disposable `library-index.json`; in-memory library (albums, artists, genres, tags, filters); Media3 playback service streaming from SMB with seeking, notification and queue restore; Compose screens: Library tabs, song lists, Now Playing, mini player, Sources (add SMB with connection + write test, add phone folder). Also ready in `:core` for later phases: LRC parser/writer, LRCLIB client, `.m3u8` read/write, tag edit mapping.
- **Phase 2 done (builds, 35 unit tests pass; the Samba integration test is skipped without a server):** bottom navigation (Library / Playlists / Search / Settings) with the mini player above it; Search over title, artist, album, genres and tags with genre chips (any) and tag chips (any/all), plus Play all / Shuffle; Library gets a Folders tab (browse each source as laid out on disk, from the index, no network) and sort menus for Songs and Albums; playlists as `.m3u8` files in each source's `Playlists/` folder (create, add from any song, reorder, remove, rename, delete; entries not in the library are shown, not dropped); smart lists (Favorites, Recently added, Most played, Recently played); favorites and play counts in `Music/.musicplayer/stats.json` (play counted after 30 s or half the song, merged with other phones' changes, local copy kept while the share is offline, file only written when something changed); song menu (⋮ or long-press): play next, add to queue, add to playlist, favorite, go to album/artist; heart on Now Playing.
- **Phase 3 done (builds, 42 unit tests pass):** lyrics screen (open from the Lyrics button or by tapping the artwork) with synced lines that follow playback, smooth position between player updates, tap a line to jump there, auto-scroll that pauses for 4 s after you scroll by hand, plain-text fallback; lookup order `Song.lrc` → lyrics in the file's tags → LRCLIB, and LRCLIB results are saved as `Song.lrc` (with `[ti:]/[ar:]/[al:]` header); "no lyrics on LRCLIB" remembered 7 days in app storage (network errors are not remembered; Reload asks again); manual LRCLIB search screen (shows synced/plain, duration in red if more than 5 s off, a preview) where the pick is always saved; Settings → Lyrics switches for "Find lyrics online" and "Save found lyrics"; old Windows-1252 `.lrc` files decode. The Sources screen is now the Settings screen.
- **Phase 4 done (builds, 47 unit tests pass, installed on the phone):** lyrics editor (pencil on the lyrics screen). **Text** tab: edit the lyrics with their timestamps in a monospace box. **Tap to sync** tab: lines with their times; the big button stamps the selected line with the current play position and moves to the next; tap a line to select it (to redo it), long-press to jump to its time, Clear removes one time; −2s / play / +2s, offset −/+ in 0.1 s steps, Undo (100 steps). Lines not synced yet are kept in the file (saving partly synced lyrics asks first), and `[ti]/[ar]/[al]` tags are kept or filled in from the song. Saves to `Song.lrc`; closing with unsaved changes asks first.
- **Scan shows songs as it goes (after Phase 4):** new files appear in the library about once a second while scanning, first under their file name (folder name as album, "Reading tags…" under the title), and fill in as tags are read. They can be played straight away. The partial index is saved every 20 s and when a scan fails, and songs whose tags weren't read yet (`tagsPending`) are read on the next scan, so an interrupted first scan doesn't start over.
- **Phase 5 done (builds, 53 unit tests pass, installed on the phone):** tag editor, opened from a song's menu (**Edit tags**) or for every song in an album/artist/genre/tag list (pencil in the top bar). Edits title, artist, album, album artist, year, track, disc, composer, genres and custom tags (chips with suggestions from the library), and the front cover (picked images over 1 MB / 1200 px are scaled to a 1000 px JPEG; other embedded pictures are kept). Batch edit: fields where the songs differ say "Different values" and are left alone unless typed in; genres/tags are added or removed per song, so each song keeps its other values. Saving: the song is copied to app storage, TagLib edits the copy, the copy is read back and checked, the original is checked for changes made meanwhile, then the copy replaces it (temp file + rename on SMB, streamed on phone folders). Writes run one at a time in the background with a "Saving tags 3 of 12" bar above the mini player; the index is updated per song; errors show as a message. The lyrics editor's "Also embed in the music file" uses the same queue.
- **Phase 6 done (builds, 56 unit tests pass, installed on the phone):** Now Playing has a row of actions: Lyrics, **Queue** (tap to jump, drag the handle to reorder, × to remove, "Clear up next"), **Sleep** (15–90 min with a 15 s fade-out, or end of this song) and **Sound**. The Sound screen (also in Settings) has the phone's equalizer with its presets and per-band sliders, bass boost and virtualizer when the phone supports them, **ReplayGain** (Off/Track/Album with pre-amp; read from `REPLAYGAIN_*` or Opus `R128_*` tags as each song starts, next song read ahead; the player can only turn down, peaks are respected) and **playback speed** (0.5–2×). Settings are saved and applied by the playback service. **Android Auto**: the service is now a media library service with a browse tree (Favorites, Recently added, Most played, Playlists, Albums, Artists); picking a song plays its whole list from there. **Errors in plain words** for scans, playback and the connection test: wrong password, server unreachable (with a Tailscale hint), no write permission, missing share or file, disk full. Gapless playback is ExoPlayer's default.
- **Romaji lyrics (after Phase 6, builds, 74 unit tests pass, installed on the phone):** when the lyrics have kana in them, the lyrics screen shows a translate button (top bar). On, each line shows romaji in large type with the original Japanese smaller underneath; highlighting, auto-scroll and tap-to-seek work as before; lines with no Japanese (English, gaps) show once. The choice is remembered. Offline: Kuromoji (IPADIC dictionary, about 13 MB of the APK) splits words and reads kanji, then our own Hepburn table makes romaji (は/へ/を particles as wa/e/o, っ doubles the consonant, ー repeats the vowel, ん before a vowel is n', verb endings stay on the verb: *tabemashita*, *aishiteru*). The dictionary loads on first use (about a second, spinner on the button); romaji is cached per lyrics, so edited lyrics get new romaji. Known limits: readings come from the dictionary, so names and some counters can be wrong (年 after a number reads *toshi*), and を is written *o*, not *wo*.
- **No rescan on start, stream cache (2026-12-02, builds, 83 unit tests pass, not yet tried on the phone):** opening the app no longer scans the share; songs come from `library-index.json` and a source is only scanned again with Refresh (Sources or Library). Exceptions: a source never scanned, or one whose scan was cut short (songs still `tagsPending`). Songs on the SMB share now stream through a disk cache (`BlockCache`, 512 MB in the app's cache folder, oldest songs deleted first): the file is fetched in 128 KB blocks instead of one network request per small read, the network file handle is kept open 30 s so seeks don't reopen it, and while a song plays the rest of it (then the next song) is downloaded in the background, so seeking soon needs no network at all. Cache entries are named by song key + modified time + size and are dropped when the tag editor rewrites a file. The player starts after 1 s of buffered audio instead of 2.5 s. Debug builds log open and slow-read times under the `FsDataSource` tag.
- **Not verified yet:** Android Auto (needs a car or the Desktop Head Unit), the equalizer on this phone, and anything that needs a real phone or the Samba server (SMB login from Android, TagLib through the proxy descriptor, streaming, notification, writing playlists, stats.json and .lrc files to the share, LRCLIB from the phone, and above all **tag writing on real files over SMB** — back up the Music folder first, see REC-5). Run `SmbFileSystemIntegrationTest` (see README) and install the APK to check.
- **Deviations from the plan:** Genius search is not built (LRCLIB only; Genius has no official lyrics API); the lyrics auto-save setting is on/off, not on/off/ask; the playing song's title in the notification only updates on the next play after its tags are edited; a playlist belongs to one source (its entries are paths on that source), so songs from another source can't be added to it; smart lists are capped at 200 songs; two Gradle modules instead of many; manual wiring instead of Hilt (small app); TagLib binding pinned to 1.0.5 because 1.0.6 needs compileSdk 37; artwork is a coloured placeholder until embedded covers are wired up.

---

## 1. Decisions so far

| Topic | Decision |
|---|---|
| Framework | **Native Kotlin** + Jetpack Compose |
| Music sources | **Phone folder** (Android folder picker) + **network folder over SMB** (Ubuntu `Music` share). Emby later, optional |
| Server | Ubuntu Linux, Samba share of the `Music` folder |
| Min Android | **Android 8 (API 26)** |
| Library size | ~1k songs now, growing. Design for 20k+ |
| Category | **Genre + custom tags**, both multi-valued |
| Lyrics | **`.lrc`** next to the song. **LRCLIB** is the main online source; fetched lyrics are saved |
| Use | Personal, sideloaded APK |
| Offline downloads | Not planned |

---

## 2. Is "direct access only" possible? Yes — what changes

Dropping Emby makes the app **simpler**: phone folders and the network folder use the **same code** for scanning, tag editing, lyrics and playlists. Only the low-level "read/write a file" part differs (Android folder access vs SMB).

| | With Emby (old plan) | Direct SMB only (new plan) |
|---|---|---|
| Code paths | Two different systems (files + Emby API) | **One** file-based system, two backends |
| Editing tags / saving lyrics | Write over SMB **and** sync with Emby | Write over SMB, done |
| Library index | Emby provides it | App scans the share and keeps its own index file (section 6) |
| First scan of 1k songs | Instant | ~30–90 s once, then instant from the index |
| Playing **away from home** | Works through Emby | **Needs a VPN** (Tailscale). SMB must never be opened to the internet |
| Transcoding for mobile data | Emby can lower the bitrate | **None**: FLAC streams at full size (~5–10 MB/min) |
| Play counts, "recently played" | Emby tracks them | App keeps them itself (section 5) |
| Server software needed | Emby | **Only Samba** (one package) |

If you later want remote playback with lower bitrate, Emby (or Navidrome) can be added back as an extra source. The `MusicSource` design keeps that open.

---

## 3. Feature list

Priority: **P0** = MVP, **P1** = v1.0, **P2** = later.

### 3.1 Playback
| Feature | Priority |
|---|---|
| Play / pause / stop / seek / next / previous | P0 |
| Queue: play next, add to queue, drag to reorder, remove, clear | P0 |
| Shuffle and repeat (off / all / one) | P0 |
| Notification, lock-screen and Bluetooth/headset controls | P0 |
| Audio focus (pause on calls), pause when headphones unplug | P0 |
| Restore queue and position after restart | P0 |
| Streaming straight from the SMB share with seeking | P0 |
| Gapless playback | P1 |
| Sleep timer (time, or end of song) | P1 |
| Playback speed | P1 |
| ReplayGain (read from tags) | P1 |
| Android Auto | P1 |
| Crossfade, home-screen widget | P2 |

### 3.2 Library and browsing
| Feature | Priority |
|---|---|
| Add / remove sources: phone folder, SMB share | P0 |
| Songs, Albums, Artists, Album Artists, **Genres**, **Tags** | P0 / P1 (Tags) |
| Folder view (browse the share like a file tree) | P1 |
| Recently added, Favorites | P1 |
| Most played / recently played | P2 |
| Sorting and filters | P1 |
| Album / artist pages with artwork | P0 |
| One combined library across all sources, with per-source toggle | P1 |
| Pull to refresh / rescan | P0 |

### 3.3 Search
| Feature | Priority |
|---|---|
| Search across songs, albums, artists, genres and tags | P0 |
| Filter any list by genre and tag | P0 |

### 3.4 Playlists
| Feature | Priority |
|---|---|
| Create, rename, delete; add, remove, reorder | P0 |
| Stored as **`.m3u8` files** in a `Playlists` folder on the source (e.g. `Music/Playlists/`), with paths relative to the music folder | P0 |
| Smart playlists (rules such as genre = Rock AND tag = chill) | P2 |

### 3.5 Equalizer / audio
| Feature | Priority |
|---|---|
| System equalizer (5 bands on most phones) + presets + custom presets | P1 |
| Bass boost / virtualizer | P1 |
| Custom 10-band EQ inside the player (same on every phone) | P2 |

### 3.6 Lyrics
| Feature | Priority |
|---|---|
| Synced lyrics: auto-scroll + highlight; unsynced fallback | P0 |
| Tap a line to seek | P1 |
| Lookup order: `Song.lrc` next to the song → embedded lyrics tag → LRCLIB | P0 |
| **Auto-save fetched lyrics** as `Song.lrc` next to the song (setting: on / off / ask) | P1 |
| Remember "no lyrics found" for 7 days so LRCLIB isn't asked every play | P1 |
| Manual search (LRCLIB results; Genius as an optional extra) | P1 |
| Editor: edit text, "tap to sync" mode, offset adjust, save | P1 |
| Optionally also embed lyrics in the file tag | P2 |
| **Romaji** for Japanese lyrics: toggle on the lyrics screen, romaji with the original under each line (offline, Kuromoji) | P2 |

### 3.7 Tag editor
| Feature | Priority |
|---|---|
| Edit title, artist, album, album artist, **genres (multiple)**, year, track, disc, composer | P1 |
| **Custom tags** (multiple, chip input with autocomplete) | P1 |
| Edit / replace cover art | P1 |
| Batch edit (add a genre or tag to many songs) | P2 |

**How custom tags are stored in the file** (field name `TAGS`, multi-valued; name changeable in settings):

| Format | Field |
|---|---|
| FLAC / OGG / Opus | `TAGS=chill`, `TAGS=workout` (repeated Vorbis comment) |
| MP3 (ID3v2.4) | `TXXX:TAGS`, values separated by a null character |
| M4A | freeform atom `----:com.apple.iTunes:TAGS` |

### 3.8 UI
| Feature | Priority |
|---|---|
| Material 3, dark/light, dynamic colors | P0 |
| Mini player + Now Playing screen | P0 |
| Now Playing colors from album art | P1 |
| Settings screen, onboarding (add first source) | P0 |

---

## 4. Tech stack

| Area | Choice | Why |
|---|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 | |
| Player | **AndroidX Media3** (ExoPlayer + `MediaLibraryService`) | Background playback, notification, gapless, Android Auto |
| SMB | **smbj** (SMB2/SMB3) | Read/write/list the Ubuntu share; random-access reads for streaming and tags |
| Streaming from SMB | Custom Media3 **`SmbDataSource`** | Lets ExoPlayer read and seek in files on the share |
| Tags | **TagLib** via a file-descriptor JNI binding (e.g. `com.kyant:taglib`); jaudiotagger as fallback | Supports MP3, FLAC, M4A, OGG, Opus; custom multi-value fields |
| Reading tags over SMB without downloading | Android **`StorageManager.openProxyFileDescriptor`** (API 26+) wrapping smbj | Gives TagLib a real file descriptor; only the bytes it needs are read over the network |
| Phone folders | Storage Access Framework (folder picker, persistent permission) | Read/write without the "all files" permission |
| Lyrics | LRCLIB HTTP API (`/api/get`, `/api/search`), own LRC parser | |
| HTTP | OkHttp + kotlinx.serialization | |
| Images | Coil 3 with disk cache; embedded art extracted once and cached | |
| DI / async | Hilt, Coroutines + Flow | |
| Settings | Jetpack DataStore; SMB password encrypted with Android Keystore | |

---

## 5. Architecture

```
┌──────────────────────── UI (Compose) ─────────────────────────┐
│ Library · Search · Now Playing · Lyrics · Tag editor · Settings│
└──────────────┬──────────────────────────────┬──────────────────┘
               │ ViewModels                   │ MediaController
┌──────────────▼─────────────┐    ┌───────────▼─────────────────┐
│ Repositories               │    │ PlaybackService (Media3)    │
│  Library (in-memory index) │    │  ExoPlayer + EQ, ReplayGain │
│  Lyrics · Tags · Playlists │    │  SmbDataSource / SAF source │
└──────────────┬─────────────┘    └─────────────────────────────┘
               │
        FileMusicSource  ← scanning, tags, .lrc, .m3u8, index (shared logic)
               │
       FileSystem interface: list · read(offset) · write · rename · delete
        ┌──────┴────────┐
   SafFileSystem    SmbFileSystem          (later: EmbySource / NavidromeSource
   (phone folder)   (Ubuntu share)          as separate MusicSource types)
```

Everything above the `FileSystem` interface is written **once**. The two backends only know how to list, read, write and rename files.

### Where data lives (no database)

| Data | Stored in |
|---|---|
| Title, artist, album, genres, custom tags, year, track… | **Tags inside the music file** |
| Cover art | Embedded in the file, or `cover.jpg` / `folder.jpg` in the album folder |
| Lyrics | **`Song.lrc`** next to `Song.flac` |
| Playlists | `.m3u8` files in `Music/Playlists/` |
| Favorites, play counts, last played | **`Music/.musicplayer/stats.json`** on the share (see REC-3) |
| Library index (cache) | `library-index.json` in the app's private storage (section 6) |
| "No lyrics found" list | `lyrics-misses.json` in app storage |
| Queue + playback position | `queue.json` in app storage |
| Settings, sources, EQ presets | DataStore |
| SMB password | Encrypted with Android Keystore |

---

## 6. The disposable index file

**Problem:** to show "all albums" or "all songs with tag chill", the app needs every song's tags, and with no database the tags live only inside the files. Over SMB, reading one file's tags takes ~30–90 ms, so 1,000 songs ≈ 30–90 s, and 20,000 songs ≈ 10–30 min. Doing that on every app start isn't possible.

**Solution:** after the first full scan, the app writes everything it read into one JSON file in its private storage:

```json
{
  "version": 1,
  "sources": {
    "smb://192.168.1.10/Music": {
      "songs": [
        {
          "path": "Queen/A Night at the Opera/11 Bohemian Rhapsody.flac",
          "modified": 1733130000000,
          "size": 41230211,
          "title": "Bohemian Rhapsody",
          "artist": "Queen",
          "album": "A Night at the Opera",
          "albumArtist": "Queen",
          "genres": ["Rock"],
          "tags": ["classic", "singalong"],
          "year": 1975, "track": 11, "disc": 1,
          "durationMs": 354000,
          "hasLrc": true
        }
      ]
    }
  }
}
```

**On each app start:**
1. Load `library-index.json` (well under a second for 1k songs, ~1 s for 20k) and show the library right away.
2. In the background, list the folders on the share. This only fetches file names, sizes and dates, so it takes a few seconds.
3. Read tags only for files that are **new or changed** (different date or size). Remove songs whose files are gone.
4. Save the updated index. When the app edits a tag itself, it updates that entry immediately.

**Why "disposable":** it is only a copy of what's in the files. If it's deleted or broken, or an app update changes its format, the app does one full scan and rebuilds it. Nothing is lost. There are no tables, queries or migrations: sorting, filtering and search run in memory.

---

## 7. Ubuntu server setup (Samba)

Replace `youruser` with the Linux user that owns the `Music` folder, and `/home/youruser/Music` with the real path.

1. **Install Samba**
   ```bash
   sudo apt update
   sudo apt install samba
   ```
2. **Give the user a Samba password** (separate from the Linux login password; this is what the app will use)
   ```bash
   sudo smbpasswd -a youruser
   ```
3. **Add the share.** Edit `/etc/samba/smb.conf` with `sudo nano /etc/samba/smb.conf` and add at the end:
   ```ini
   [Music]
      path = /home/youruser/Music
      valid users = youruser
      read only = no
      browseable = yes
      create mask = 0664
      directory mask = 0775
   ```
   In the `[global]` section, add `server min protocol = SMB2` (turns off the old, insecure SMB1).
4. **Check the config and restart**
   ```bash
   testparm
   sudo systemctl restart smbd
   sudo systemctl enable smbd
   ```
5. **Firewall** (only if `ufw` is enabled — check with `sudo ufw status`)
   ```bash
   sudo ufw allow from 192.168.0.0/16 to any app Samba
   ```
   (Use your home network range; this only allows devices at home.)
6. **Test from the server**
   ```bash
   sudo apt install smbclient
   smbclient //localhost/Music -U youruser -c 'ls'
   ```
7. **Find the server's IP** with `hostname -I`, and give the server a **fixed IP** (a DHCP reservation in your router) so the app's address doesn't change.

In the app you then enter: `smb://<server-ip>/Music`, username `youruser`, and the Samba password. The app has a **Test** button that lists the folder and checks it can create and delete a small test file.

**If Emby is still running** on the server and watching the same folder, it will keep working and will see the app's edits (enable real-time monitoring in the Emby library settings). The app doesn't need it.

### Away from home
**Do not open port 445 to the internet.** To play or edit from outside, install **Tailscale** on the server (see tailscale.com/download/linux) and on the phone. Then add the same share using the server's Tailscale address (`100.x.x.x`). The app can hold both addresses for one source and use whichever is reachable (P2).

---

## 8. Technical notes and risks

1. **Streaming over SMB:** ExoPlayer needs a custom `SmbDataSource` that reads at any position (for seeking) and keeps the SMB connection open between songs. Buffering is set a bit higher than for local files to ride out Wi-Fi hiccups.
2. **Reading tags over SMB:** `openProxyFileDescriptor` gives TagLib a normal file descriptor whose reads go to smbj. Only the header/tag parts of the file are transferred, not the whole song. **Phase 0 spike.**
3. **Writing tags safely over SMB:** download the file → edit with TagLib locally → upload as `Song.flac.tmp` → rename over the original. A dropped connection never leaves a half-written song. A 40 MB FLAC takes about 1–3 s on home Wi-Fi. Edits run in a background queue, so the UI doesn't wait.
4. **Small files (lyrics, playlists, stats.json):** written directly (also via temp + rename).
5. **Two phones editing at the same time:** `stats.json` and playlists could clash. The app re-reads the file just before writing and merges changes. That is good enough for personal use.
6. **Phone folders on Android 11+:** the user picks the folder with the system picker. The app keeps read/write permission for it, so no "all files access" permission is needed.
7. **System equalizer** differs by phone; a custom EQ is P2.
8. **LRCLIB** asks apps to send a descriptive User-Agent. The app sends a generic app name and version (no personal info).

---

## 9. Phased delivery

### Phase 0 — Spikes (prove the risky parts first)
- [ ] Ubuntu Samba share set up (section 7) with test music in FLAC, MP3, M4A, OGG
- [ ] smbj: connect, list folders recursively, time a scan of 1k files
- [ ] `SmbDataSource`: play and seek a FLAC from the share in ExoPlayer
- [ ] TagLib over `openProxyFileDescriptor`: read tags + embedded art from the share
- [ ] Safe write: download → edit → upload `.tmp` → rename; custom `TAGS` field round-trip in all formats
- [ ] LRCLIB lookup prototype

### Phase 1 — Foundation + playback
- [ ] Project setup: modules, Hilt, Compose theme, build
- [ ] `FileSystem` interface with SAF and SMB backends
- [ ] Add a source (phone folder / SMB with Test button), scan, index file
- [ ] `PlaybackService`: notification, MediaSession, audio focus, queue saved to file
- [ ] Songs / Albums / Artists / Genres, album and artist pages
- [ ] Mini player + Now Playing (seek, shuffle/repeat, queue)

### Phase 2 — Search, genres, tags, playlists
- [ ] Global search; genre and tag browse + filters
- [ ] `.m3u8` playlists in `Music/Playlists/`
- [ ] Favorites + play stats in `stats.json`
- [ ] Sorting, folder view, combined library

### Phase 3 — Lyrics
- [x] LRC parser/writer (multi-timestamp lines, `[offset:]` tag)
- [x] Lyrics screen: synced scroll + highlight, tap to seek, unsynced fallback
- [x] Lookup chain + LRCLIB + auto-save `Song.lrc` + "not found" memory
- [x] Manual lyrics search screen

### Phase 4 — Lyrics editor
- [x] Text editing, "tap to sync" mode, offset, save to `Song.lrc`

### Phase 5 — Tag editor
- [x] Edit dialog: title, artist, album, album artist, genres, custom tags, year, track/disc, composer, cover
- [x] Background write queue (safe write over SMB, direct write for phone folders), index update
- [x] Batch edit (P2)

### Phase 6 — Audio features + polish
- [x] Equalizer + presets, ReplayGain, sleep timer, speed, gapless
- [x] Android Auto
- [x] Error handling (server offline, wrong password), empty states

### Phase 7 — Hardening
- [ ] Tests (below), test with a generated 20k-song library, signed release APK

### Later
Emby / Navidrome / Jellyfin as extra sources (remote streaming with transcoding), home + Tailscale address per source, custom EQ, crossfade, widget, smart playlists, Chromecast.

---

## 10. Testing
- **Unit:** LRC parse/write, M3U8 parse/write (relative paths), index diffing (new / changed / deleted files), stats.json merge
- **SMB:** against the real Ubuntu share, plus a Samba Docker container for repeatable tests
- **Tags:** write → read back → compare, file still plays, for each format
- **Playback:** queue/shuffle/repeat logic with Media3 test tools
- **Manual checklist:** Bluetooth, unplug headphones, phone call, Wi-Fi drop while playing, Android Auto (desktop head unit)

---

## 11. Open questions

| # | Question | Answer |
|---|---|---|
| Q1 | Play music **away from home** in v1? | **Yes, via Tailscale.** Each SMB source holds a home address and a Tailscale address; the app uses whichever answers (moved to P1) |
| Q2 | Favorites and play counts in `Music/.musicplayer/stats.json`? | **Yes** |
| Q3 | UI design | Design mockup made as an artifact first, to be reviewed before Phase 1 |

---

## 12. Recommendations

- **REC-1: Keep the `MusicSource` / `FileSystem` split** so Emby or Navidrome can be added later just for remote streaming, without touching the file code.
- **REC-2: Use Tailscale for remote access**, never port forwarding of SMB.
- **REC-3: Put favorites and play counts in `stats.json` on the share**, not in each file. Tapping the heart would otherwise rewrite a whole 40 MB file over the network each time. Title, artist, genre, tags and lyrics still go into the files, as you asked.
- **REC-4: Store playlist paths relative to the `Music` folder** so they also work in other players, and from another computer that mounts the same share.
- **REC-5: Back up the `Music` folder** (e.g. a nightly `rsync` or a snapshot) before using the tag editor heavily, at least until it has been well tested.
- **REC-6: Do Phase 0 first.** Streaming and reading tags over SMB are the only real unknowns; everything else is standard Android work.
