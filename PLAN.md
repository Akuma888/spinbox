# Click Wheel Player for Plex: Plan

Status: **plan only, nothing built yet.** I'll write no app code until you approve it.
Working name: **"Spinbox"** (a placeholder; see Open Questions). Folder: `clickwheel\`.

---

## 1. Platforms and form

| Device | Verdict | Why |
|---|---|---|
| **Galaxy S25 Ultra (phone)** | **Primary target** | The click wheel is a thumb-on-glass thing. Portrait, one hand, strong haptic motor (supports `VibrationEffect` primitives such as `PRIMITIVE_TICK`/`LOW_TICK`), so wheel ticks will feel crisp. Lock-screen and Bluetooth controls matter most here. |
| **Galaxy Tab A 10.1 (tablet)** | **Same APK** | Same code with a larger layout: the "device" sits centered at a fixed pixel scale, with an optional landscape layout (screen on the left, wheel on the right). Its vibration motor is weak or may be missing, so it falls back to an audible click sound (a setting). |
| **NVIDIA Shield** | **Optional later milestone (M7)** | No touchscreen, so a drag wheel doesn't work there. A "TV mode" could map D-pad up/down to wheel ticks, OK to Select, Back to Menu and play/pause to Play. It's a cheap add-on later because it's the same APK with a leanback launcher entry. But the native Plex/Plexamp-style apps already do TV music well, so it's low value for v1. |
| **Roku TV** | **Not planned** | It would need a full second codebase in BrightScript/SceneGraph and has no touch, so the core idea (spinning a wheel) is lost. Revisit only if you want a "big screen Now Playing" companion. |

**Recommendation:** one Android APK for the phone and tablet in v1, with Shield TV mode as a stretch goal and Roku skipped.

---

## 2. Click wheel UI

### 2.1 Layout (portrait)
```
+---------------------------+
|  [battery-ish status bar] |   <- pixel "LCD" (top ~45%)
|  Music              >     |
|  Playlists          >     |
|  > Artists          >     |   <- highlighted row
|  Albums             >     |
|  Shuffle Songs            |
+---------------------------+
|           MENU            |
|        .-------.          |
|   |<<  ( SELECT )  >>|    |   <- wheel (bottom ~55%)
|        '-------'          |
|           > ||            |
+---------------------------+
```
Button positions on the ring: **Menu = 12 o'clock, Next = 3, Play/Pause = 6, Previous = 9**, plus the **center Select** button. Labels are drawn as original pixel-art glyphs (chunky arrow and bar icons, and a "MENU" label in our own bitmap font), not copied from any existing product.

### 2.2 Wheel input model
- **Circular drag:** use `atan2` of the touch point relative to the wheel center, accumulate the signed angle delta, and emit one **tick** every 15° (24 per revolution, tunable). Clockwise moves down or increases, counter-clockwise moves up or decreases.
- **Acceleration:** fast spins (high deg/sec) multiply ticks on long lists (×2/×4 tiers), and the big letter overlay ("M") appears when you fly through Artists.
- **Tap vs drag:** a touch that moves less than about 8 dp and lifts within 300 ms counts as a **press** on whichever zone it started in (ring quadrant or center). Once it's a drag, it never fires a button.
- **Dead zones:** ignore the inner center disc and anything outside the ring for dragging.
- **Haptics:** each tick triggers `VibrationEffect.Composition` with `PRIMITIVE_TICK` when supported (S25), else `HapticFeedbackConstants.CLOCK_TICK`, else an optional click sound. Button presses use a heavier `PRIMITIVE_CLICK`. Ticks are rate-limited so fast spins don't buzz continuously.
- **Long-presses:**
  - Hold **Select** on a song, album or artist to open a context menu: Play Next, Add to Queue, Go to Album, Go to Artist, Download.
  - Hold **Play/Pause** to stop and clear the queue (or a sleep timer, your call).
  - Hold **Menu** to jump to the main menu from anywhere.
  - Hold **Next/Prev** to scrub ±.

### 2.3 Screens
- **Main Menu:** Music · Now Playing (when active) · Shuffle Songs · Games · Downloads (if offline mode is built) · Settings · About
- **Music:** Playlists · Artists · Albums · Songs · Genres · Recently Added · Search
- **Artists → Albums → Songs:** "All Songs" sits at the top of an artist.
- **Albums:** list with small pixelated cover thumbnails (optional per theme).
- **Songs:** full library, alphabetical, with letter-jump on fast scroll.
- **Playlists:** Plex audio playlists, plus a built-in "On-The-Go" style local queue under an original name, like "Mixtape".
- **Shuffle Songs:** makes a server-side shuffled play queue of the whole library and goes straight to Now Playing.
- **Search:** the wheel spins through A–Z/0–9, Select adds a letter, Menu deletes one, and live results appear below.
- **Now Playing:**
  - Shows a pixelated (dithered) album art, title, artist and album, "3 of 12", and a progress bar with elapsed and remaining time.
  - Pressing **Select** cycles the wheel mode: **Volume**, then **Scrub**, then **Rating** (Plex stars), then **Shuffle/Repeat**.
  - The default wheel mode is volume.
- **Up Next / Queue:** reached from Now Playing via long-press Select.
- **Settings:** Server · Library · Streaming quality (Wi-Fi and cellular separately) · Shuffle · Repeat · Haptics strength · Click sound · Theme · Backlight timeout (the LCD dims after idle, as a joke) · Cache size · Sign out.
- **Sign-in screen:** shows the 4-character PIN and a "Open plex.tv/link" button (see §3.1).

### 2.4 Visual style options (all original)
Everything is drawn with `Canvas` at a low internal resolution (e.g. 160×128 "LCD" logical pixels), scaled up with nearest-neighbor for chunky pixels. It uses our own bitmap font, no system fonts and no Apple fonts.

1. **"Brick" (default):**
   - The body is a matte charcoal shell with visible chunky pixel bevels.
   - The screen is a green-gray monochrome reflective LCD with 4 shades, like an old handheld game LCD.
   - The wheel is a darker gray.
2. **"Neon Arcade":** black body, magenta/cyan glowing ring, dark CRT-blue screen with scanlines, color pixel art.
3. **"Weather Channel 95":** a crossover with Retro Weather, with a deep blue gradient screen, amber text and a brushed-steel body.
4. **"Candy Shell":** a translucent tinted plastic body (grape, lime, tangerine) with visible pixel "circuit" texture inside, and a white-on-black LCD.

Themes can be swapped in Settings. It's one renderer with palette and texture sets, so adding themes is cheap.

**Trade-dress guardrails:**
- No Apple or iPod names, no Apple logo, no "Chicago"-style font copies.
- No white-and-chrome front with a white wheel as the default.
- No copied icons, menu wording ("Cover Flow", "On-The-Go") or sounds.
- The click sound is our own synthesized tick, made the way Pressure's `make_game_music.ps1` makes audio.

---

## 3. Plex integration

All calls send the standard Plex identity headers:
- `X-Plex-Product` (the app name)
- `X-Plex-Version`
- `X-Plex-Client-Identifier` (a random UUID generated once per install)
- `X-Plex-Platform=Android`
- `X-Plex-Device`/`X-Plex-Device-Name`
- `Accept: application/json`

### 3.1 Sign-in (PIN flow, the app never sees your password)
1. `POST https://plex.tv/api/v2/pins?strong=true` returns `{id, code}`.
2. The app opens your browser (an external browser intent, so your saved Plex login is used there and never in the app) at
   `https://app.plex.tv/auth#?clientID=<uuid>&code=<code>&context[device][product]=<AppName>`.
   You sign in and approve the app **in your browser**.
3. The app polls `GET https://plex.tv/api/v2/pins/<id>` every 2 s, for up to ~5 minutes, until `authToken` appears.
4. The token is stored in app-private storage, encrypted with an Android Keystore AES key. It is never logged and never shown on screen.
5. "Sign out" deletes the token. You can also revoke the device from Plex's "Authorized Devices" page.

Fallback if the browser handoff is awkward: show the 4-character code and tell you to go to **plex.tv/link** on any device. The app still only polls the PIN.

### 3.2 Finding servers and the music library
1. `GET https://clients.plex.tv/api/v2/resources?includeHttps=1&includeRelay=1` lists your devices. Keep the ones that `provides` include `server`. Each has an `accessToken` and a list of `connections`, which can be `local`, remote or `relay`, mostly as `https://*.plex.direct:32400` URIs.
2. **Pick a connection by racing them:**
   - Probe each connection's `/identity` in parallel with a short timeout, preferring local, then remote, then relay. The first to answer wins.
   - The winner is cached per network (Wi-Fi SSID or cellular) and re-raced when the network changes or a request fails.
3. **Optional LAN discovery:** use GDM (UDP broadcast on port 32414) so the app finds a local server even if plex.tv is down. It's a nice-to-have.
4. **Find the library:** `GET /library/sections` and keep sections with `type="artist"`. If there's one music library, it's chosen automatically. If there are several, you pick one in Settings.

### 3.3 Browsing
| Screen | Endpoint |
|---|---|
| Artists | `/library/sections/{id}/all?type=8` |
| Albums | `/library/sections/{id}/all?type=9` |
| Songs | `/library/sections/{id}/all?type=10` (paged with `X-Plex-Container-Start/Size`) |
| Artist → albums, album → tracks | `/library/metadata/{ratingKey}/children` |
| Genres | `/library/sections/{id}/genre` |
| Recently Added | `/library/sections/{id}/recentlyAdded` (or the hubs endpoint) |
| Playlists | `/playlists?playlistType=audio`, `/playlists/{id}/items` |
| Search | `/hubs/search?query=…&sectionId=…` |
| Art | `/photo/:/transcode?width=128&height=128&url=<thumb>` (small images, then dithered to the theme palette) |

- Lists are loaded in pages of 200 and cached in memory, plus a small on-disk JSON cache so the Artists screen opens instantly on the next launch.
- A first-letter index (`/library/sections/{id}/firstCharacter?type=8`) drives the letter jump.

### 3.4 Streaming and transcoding
- **Direct play (default on Wi-Fi):** stream the original file at `{server}{Part.key}`, with the token sent as a header. Android's built-in decoders cover MP3, AAC/M4A, FLAC, Ogg Vorbis, Opus and WAV.
- **Transcode (when needed):**
  - It's used for formats Android can't decode, or for the cellular quality cap (e.g. 128/192/320 kbps).
  - It goes through the universal transcoder, `/music/:/transcode/universal/start.mp3?path=/library/metadata/{key}&protocol=http&musicBitrate=…&directPlay=0&directStream=1…`, which outputs MP3, or AAC if preferred.
  - The app first asks the `/music/:/transcode/universal/decision` endpoint whether the file can be direct played.
- **Quality settings:** "Original" or "320 / 192 / 128 kbps", set separately for Wi-Fi and cellular.

### 3.5 Play queues
- When you play something, the app creates a **server play queue**:
  `POST /playQueues?type=audio&uri=server://{machineId}/com.plexapp.plugins.library/library/metadata/{key}&shuffle=0|1&repeat=0`.
  For "Shuffle Songs" the URI is the whole section.
- The app keeps a local mirror of the queue (items plus `playQueueItemID`).
  - "Play Next" and "Add to Queue" go through `PUT /playQueues/{id}`.
  - Moving items around goes through `.../items/{itemId}/move`.
- This also means other Plex apps can see what's queued, and resume works.

### 3.6 Reporting playback back to Plex
- **Timeline:** `GET /:/timeline?ratingKey=…&key=/library/metadata/…&state=playing|paused|stopped&time=<ms>&duration=<ms>&playQueueItemID=…`.
  It's sent on every state change and every 10 s while playing. Your server dashboard shows "Now Playing on Spinbox".
- **Scrobble:** `GET /:/scrobble?key={ratingKey}&identifier=com.plexapp.plugins.library` is sent once a track passes 90% (or ends). Play counts and "last played" update.
- **Rating:** `PUT /:/rate?key=…&identifier=…&rating=0–10` from the Now Playing Rating mode.
- **Offline:** reports made while offline (cached playback) are queued and sent when the server is reachable again.

---

## 4. Playback features

| Feature | Approach | Notes |
|---|---|---|
| **Background playback** | A `PlaybackService` foreground service (`foregroundServiceType="mediaPlayback"`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`) owns the player, so the UI Activity can die and music keeps going. | Wi-Fi lock and partial wake lock while streaming. |
| **Lock screen + notification controls** | Framework `android.media.session.MediaSession` with metadata (title, artist, album, art bitmap, duration) and `PlaybackState` (position, actions), plus a `Notification.MediaStyle` notification with prev/play-pause/next and a seek bar. | Samsung's lock screen and quick panel media card are driven from the session automatically. It needs the `POST_NOTIFICATIONS` runtime permission on Android 13+. |
| **Bluetooth / headset buttons** | `MediaSession.Callback` handles play, pause, next, previous and seek. Single, double and triple press on wired headsets come in as media button events. | It works with car Bluetooth and Galaxy Buds. |
| **Audio focus + "becoming noisy"** | Request `AUDIOFOCUS_GAIN`. Duck for notifications, pause on calls. Pause on `ACTION_AUDIO_BECOMING_NOISY` (headphones unplugged or BT disconnected). | |
| **Gapless** | **Best-effort in v1:** two framework `MediaPlayer`s, preparing the next track early and chaining with `setNextMediaPlayer()`. This removes most gaps on FLAC/MP3 direct play. | Truly sample-exact gapless (encoder delay/padding trimming for MP3/AAC) needs a custom `MediaCodec` + `AudioTrack` pipeline or Media3/ExoPlayer. See §5.2; it's flagged as an upgrade path. |
| **Offline cache (optional, M6)** | "Download" on an album or playlist saves the original (or transcoded) file to app-specific storage (`getExternalFilesDir`) with an index file. LRU auto-cache of recently played tracks with a size cap (e.g. 2/5/10 GB). The player prefers the local file if present. | A "Downloads" menu and an "Offline only" toggle. No storage permission is needed. |
| **Resume** | Save the queue ID, track and position on pause or exit, and restore on next launch. | |
| **Sleep timer** | Optional, from Settings or a long-press. | |

---

## 4b. Games (original, played while music keeps going)

A **Games** entry in the Main Menu holds four small original games. Every one uses the wheel as its controller and draws with the same pixel renderer and current theme palette.

**Shared rules:**
- **Music keeps playing.** The `PlaybackService` keeps running, and the lock-screen, notification and Bluetooth controls all still work.
- **Wheel buttons inside a game:**
  - **Menu** pauses the game and opens a small overlay: Resume, Quit, Now Playing.
  - **Play/Pause** still controls the music, and **Next/Prev** skip tracks. Each game remaps these only where noted.
- **Now Playing strip:** a one-line pixel ticker at the top of the game screen shows the current song.
- **High scores:** stored locally, top 5 per game, with 3-letter initials entered with the wheel.
- **Sound effects:** synthesized blips mixed quietly over the music, with a "Game sounds" toggle in Settings.
- **Haptics:** every bounce, hit or drop uses the same tick/click haptics as the menus.

**Not included:** the commercial iPod games from the "preservation project" repo. They're copyrighted, DRM-locked `.ipg` files that only run on real iPods, and no clones or lookalikes of those titles either.

### Ring Breaker
- **Play:** a circular arena with pixel bricks in rings near the center. Your paddle is an arc on the outer edge, and spinning the wheel slides it around the circle. The ball bounces off the paddle and breaks bricks. Miss it and the ball leaves the arena.
- **Controls:** wheel moves the paddle (1 tick = a few degrees, with fast-spin acceleration). Select launches the ball.
- **Progress:** 3 lives. Each cleared level adds a ring and speeds the ball up. Some bricks drop power-ups: a wider paddle, multi-ball, or a slow ball.

### Name That Track
- **Play:** uses your own Plex music. It plays a random 5–10 second clip (from somewhere in the middle of a random song in your library), then shows 4 titles. Spin to highlight one and press Select to answer.
- **Scoring:** points for speed; 10 rounds per game.
- **Modes:** whole library, one artist, one playlist, or "Decades" (by album year).
- **Music handling:** a quiz needs its own audio, so it **pauses your music** when it starts and offers to **resume it** when you quit. This is the one game that does. Clips stream through the same playback path (a direct-play or transcode URL with a start offset) but aren't reported to Plex as plays or scrobbles. Wrong-answer choices come from the same library section, and they prefer songs from the same genre so the quiz isn't too easy.
- **Offline:** if offline mode (M6) exists, it can quiz from downloaded songs only.

### Orbit Defense
- **Play:** your turret sits at the center of the screen. Pixel invaders drift in from the edges in waves. Spin the wheel to rotate the turret, and press Select to fire. Hold Select for a charged shot.
- **Progress:** waves get faster and add enemy types: splitters, shielded ones, and fast zig-zaggers. A boss comes every 5 waves.
- **Optional music tie-in:** it can use the current song's tempo (BPM) to pace enemy waves. That depends on Plex having analyzed your tracks (Plex's "sonic analysis" provides BPM on some servers). If BPM is missing it simply uses a fixed pace.

### Stack Drop
- **Play:** a block swings back and forth at the top of the screen. Spin the wheel to move it left or right, and press Select to drop it onto the tower. Any part that overhangs the block below gets sliced off, so the tower narrows if you're sloppy.
- **Scoring:** perfect alignments score a bonus and grow the block back a little. Game over when a block misses entirely.
- **Note:** it's original and simple, deliberately not a falling-blocks or line-clear puzzle game.

### Code layout addition
`src/com/spinbox/player/games/`:
- `GameHost`: game loop at 60 fps, pause overlay, Now Playing ticker, high scores
- `RingBreaker`, `NameThatTrack`, `OrbitDefense`, `StackDrop`
- `GameSfx`: synthesized blips via `AudioTrack`, mixed with the music

---

## 5. Tech approach

### 5.1 Stack (fits your setup)
- **Java (source 1.8) + the plain Android framework**, built with **aapt2 → javac → d8 → apksigner** using a new `clickwheel\tools\build_app.ps1` cloned from `pressure\tools\build_game.ps1`. No Gradle, Android Studio, Kotlin or AndroidX.
- **The UI is a single custom `View`** (`WheelDeviceView`) drawing everything with `Canvas` onto a low-res bitmap scaled up nearest-neighbor. I'm choosing native over the WebView + JS bridge used in Pressure because wheel tracking and haptics need low latency: a touch → angle → tick → `Vibrator` call with no JS hop. The menu screens are small "pages" drawn by the same renderer.
- **Networking:** `HttpURLConnection` + `org.json` (both built in) on a small thread pool.
- **Player:** framework `MediaPlayer` ×2 (for gapless chaining) inside the service, with framework `MediaSession` and `Notification.MediaStyle`. No libraries are needed.
- **Package:** e.g. `com.spinbox.player`. minSdk 26 (the tablet's Android 11 and the S25's Android 15/16 are both well above it), targetSdk 34. It's signed with your existing keystore scheme via `signing.local.ps1` (not in git).
- **Install:** wireless ADB, same as Pressure: the phone at 192.168.1.61 (port found via `adb mdns services`) and the tablet at 192.168.1.237. The script takes `-Device ip:port,...`.
- **Assets:**
  - Bitmap font, glyphs and theme textures are generated by a PowerShell script (like `make_game_icon.ps1`).
  - The click sound is synthesized to a tiny WAV.
  - A launcher icon in your chunky pixel style.
- **Desktop preview (optional):** a `tools\preview_wheel.html` that runs the wheel math and LCD renderer in a browser. It's fast for tuning the tick feel and themes before installing.

### 5.2 Considered and set aside (for now)
- **Media3/ExoPlayer:** better gapless and format handling, but it ships as several AARs plus dependencies. That's possible to vendor by hand (extract `classes.jar`, link the AAR resources with aapt2), but it's fiddly without Gradle. **Upgrade path** if the framework gapless isn't good enough.
- **WebView UI:** you know the pattern, but it adds latency on the wheel. Not worth it here.
- **Plex's newer JWT device auth:** Plex has been moving toward key-based (JWT) device tokens. The classic PIN flow above is still the documented approach for third-party apps. The auth code will be isolated in one class so it can be swapped if Plex changes it.

### 5.3 Code layout (planned)
```
clickwheel/
  AndroidManifest.xml
  PLAN.md  README.md  CHANGELOG.md
  res/ (icon, strings, xml/network-security not needed: plex.direct is HTTPS)
  assets/ (font sheet, theme textures, click.wav)
  src/com/spinbox/player/
    ui/      MainActivity, WheelDeviceView, WheelInput, Haptics, Renderer, PixelFont, Themes,
             screens/ (MenuScreen, ListScreen, NowPlayingScreen, SearchScreen, SettingsScreen, SignInScreen)
    plex/    PlexAuth (PIN), PlexAccount (resources), ConnectionPicker, PlexApi (browse/search),
             PlayQueueApi, TimelineReporter, TokenStore (Keystore)
    play/    PlaybackService, GaplessPlayer, MediaSessionHelper, NotificationHelper, AudioFocusHelper
    cache/   DownloadManager-lite, TrackCache (LRU), MetadataCache
  tools/ build_app.ps1, make_assets.ps1, preview_wheel.html
```

---

## 6. Estimated scope and milestones

Roughly **6–8k lines of Java** plus asset scripts. Each milestone ends with an APK you can install and try.

| # | Milestone | What you can do at the end |
|---|---|---|
| **M0** | Skeleton + build script + **wheel prototype** with fake data | Spin through a fake artist list with haptic ticks, press buttons, switch the Brick theme. Tune the feel. |
| **M1** | **Plex sign-in + server/library discovery** | Approve the app in your browser, see your server and music library picked automatically. |
| **M2** | **Browsing** | Artists/Albums/Songs/Playlists/Genres/Recently Added/Search from your real library, with letter-jump and art. |
| **M3** | **Playback service** | Play albums or playlists in the background with notification, lock-screen and Bluetooth controls, audio focus and unplug-pause. |
| **M4** | **Now Playing + play queues + reporting** | Volume/scrub/rating modes, Up Next, Shuffle Songs, plays showing in your Plex dashboard, scrobbles, resume. |
| **M5** | **Polish** | Gapless chaining, quality settings (Wi-Fi/cellular), remaining themes, tablet landscape, icon, sleep timer. |
| **M6** | *(optional)* **Offline cache** | Download albums/playlists, auto-cache, Downloads menu, offline-only mode. |
| **M7** | *(optional)* **Shield TV mode** | D-pad driven wheel on the TV. |
| **M8** | **Games** (about 1.5–2.5k more lines) | Games menu with Ring Breaker, Name That Track, Orbit Defense and Stack Drop, high scores, music playing alongside. Can be split into M8a (GameHost + Ring Breaker + Stack Drop) and M8b (Name That Track + Orbit Defense), since the second pair needs M2–M4 done first. |

**Build order (decided 2026-11-18):** M0 → **M8a** (Ring Breaker + Stack Drop, moved up because they only need the wheel) → M1 → M2 → M3 → M4 → M5 → M8b → M6/M7.
**Status (2026-11-19):**
- **M0 + M8a** run on the S25 Ultra.
- **M1 is done (v0.2.0).**
  - PIN sign-in works through the browser. If the browser is already signed in to Plex, it approves on its own.
  - The token is stored in the Android Keystore.
  - The server is found from plex.tv's server list and the fastest working connection is picked: Protoman X2 over the local network.
  - The Music library is picked automatically, preferring one named "Music".
  - Settings → Plex lets you change the server or library, re-test the connection, or sign out.
- **M2 is done (v0.3.0).** You browse your real Music library. The fake library has been removed.
  - Artists, Albums and Songs load in pages of 200 as you scroll, and the big letter comes from Plex's first-letter index.
  - Also working: Playlists, Genres, Recently Added, an artist's albums and All Songs, and album tracks.
  - Wheel search shows artists, albums and songs.
  - Shuffle Songs plays 250 random tracks.
  - Now Playing shows the real cover, dithered into the LCD shades.
  - Blank titles show as "(UNTITLED)".
  - If the server becomes unreachable, the app finds a new connection once and retries.
  - Playback is still silent: a clock stands in for the player until M3.
  - Playing from the full Songs list queues the loaded songs that follow, until server play queues arrive in M4.
  - Opening Albums or Songs the first time can take around 8 s on a big library.
- **M3 is done (v0.4.0).** Real audio.
  - The original files stream over HTTPS, with the token sent in a header.
  - The next track is loaded ahead and chained for gapless playback.
  - If a file can't be decoded, Plex converts it to MP3 (320 kbps) as a fallback.
  - A foreground media notification keeps playback going in the background.
  - The lock screen, quick panel and Bluetooth/headset buttons work through the system media controls.
  - It pauses for calls and other apps, lowers its volume for notifications, and pauses when headphones are unplugged.
  - The Volume wheel mode controls the phone's music volume.
  - **Added on request:** Now Playing shows the real cover in full color at full screen resolution. Settings → Album Art switches back to the LCD dither.
- **M4 is done (v0.5.0).**
  - **Reports to Plex:** what's playing goes to Plex on every change and every 10 s while playing. Plex accepts it (About shows "Plex reports: OK").
  - **Play counts:** a song counts as played at 90% or when it finishes.
  - **Ratings:** star ratings are sent to Plex once the wheel stops, and the existing Plex rating shows as stars.
  - **Server play queues:** Shuffle Songs shuffles the whole library, and the Songs list plays the whole library A–Z from the chosen song. Both load 100 more songs when you're 5 from the end.
  - **Albums, playlists and artists:** these still play from a queue on the phone.
  - **Resume:** the queue, track and position are saved. After the app is closed, it comes back paused in the same place.
- **Not checked yet:** I haven't looked at the Plex dashboard or at play counts in Plex itself.
- **M5 is done (v0.6.0).**
  - **Streaming quality:** Wi-Fi Quality and Cell Quality can each be Original, 320K, 192K or 128K MP3. Defaults are Wi-Fi Original and Cell 192K.
    - The MP3 stream carries the Plex identity and token in its URL, because Android's player drops headers on the transcoder's redirect, which caused 403 errors.
    - If the first stream choice fails, the other one is tried.
  - **Sleep timer:** Off, 15, 30, 45 or 60 minutes, or end of song. Now Playing shows "ZZ 14M".
  - **New themes:** Weather 95 (brushed steel body, blue gradient screen, amber text) and Candy Shell in Grape and Lime (translucent plastic over a circuit board, black and white screen).
  - **Faster lists:** Artists, Albums and Songs load their first page and letter index at the same time, and remember them for 10 minutes, so reopening takes under a second.
  - **Tablet layout:** the landscape layout (screen left, wheel right) is built in but **untested**, because no tablet was connected.
- **M8b is done (v0.7.0).** All four games are in.
  - **Name That Track:**
    - Modes: whole library, a decade (60s–20s), or any of your playlists. One-artist mode isn't built.
    - Ten rounds; faster answers score more.
    - Clips play on their own player and aren't reported to Plex.
    - Your music pauses while you play and resumes when you leave the game.
  - **Orbit Defense:**
    - Spin to aim (the turret follows your finger) and Select fires. Hold Select for a big piercing shot with a 3 s recharge.
    - Waves add splitters, shielded and zig-zag invaders, and a boss arrives every fifth wave.
    - The BPM-paced waves idea isn't built; the pace is fixed.
  - **Fixed:** the font had `<` and `>` swapped, which also affected Search and the Shuffle/Repeat modes.
- **Non-Latin titles (v0.7.1):** Japanese, Chinese, Greek, Cyrillic and similar names are drawn in the phone's font at full screen resolution, instead of showing "?".
- **M6 is done (v0.8.0): offline.**
  - **Downloading:** hold Select on an album, playlist or song and choose Download. The original files are saved in the app's private storage; tested with an 11-track FLAC album, 351 MB.
  - **Playback:** a downloaded song plays from the phone, and Now Playing shows LOCAL.
  - **Downloads menu** (Main Menu): Songs, Albums, Auto-Cached, Shuffle Downloads, queue status, storage used, and Delete All.
  - **Settings:**
    - **Offline Only** plays only downloaded songs, and Shuffle Songs shuffles the downloads.
    - **Auto-Cache** (Off / 2 / 5 / 10 GB) keeps songs you've played past halfway, dropping the oldest once it goes over the size.
    - **Download on Cell** is off by default, so downloads wait for Wi-Fi.
  - **Plays made offline:** play counts that can't reach Plex are saved and sent with the next report that gets through.
  - **Not tested yet:** Offline Only, Auto-Cache, and sending saved play counts.
- **Fixes from your notes (v0.8.1):**
  - **Songs skipping at the same spot or "couldn't play":** Android's built-in streaming broke on the remote connection. Its range requests got the whole file back, so it stopped at the same byte every time.
    - Spinbox now streams through its own download (StreamSource). It reconnects and resumes, handles servers that ignore resume requests, and fetches far-ahead parts directly.
    - The connection is re-checked when the app reopens, so it switches back to the local route at home.
    - Tested: a ♥ Tracks song played past 0:45, and the first Akuma song past 54 s to 1:10, with no errors.
  - **New settings:** Shuffle (On/Off) and Repeat (Off/All/One).
  - **Stay Awake:** Off / Wireless / Charging / Always. The default is Always, which keeps the screen on while Spinbox is open; on a charger Spinbox also shows over the lock screen.
  - **About:** now says "Made by Brandon".
  - **Not changed:** Name That Track clips still use Android's built-in streaming.
- **Still open:**
  - (Done) **Tablet (Galaxy Tab A, SM-T510) works (v0.8.2):** landscape layout with a wider screen panel; sign-in, browsing and playback all tested.
  - **M7 (optional):** Shield TV mode.

M0–M4 is the core app. M0 is deliberately first so you can judge the wheel feel before any Plex work.

---

## 7. Open questions for you

1. **Name:** keep "Spinbox", or something else? (It must not use any Apple name.)
2. **Default theme:** Brick, Neon Arcade, Weather Channel 95 or Candy Shell? Any of them can be dropped.
3. **Shield:** include M7 TV mode, or skip it entirely?
4. **Offline cache (M6):** want it? If yes, what size cap?
5. **Your music files:** mostly FLAC, MP3, ALAC/M4A? (ALAC is the one most likely to need transcoding.) Rough library size? (It affects paging and caching.)
6. **Remote access:** is your server set up for remote access, and do you have Plex Pass? Plex's 2025 remote-streaming changes may affect playback away from home on some accounts. I'll verify this against your account during M1, but it's useful to know up front.
7. **Long-press Play/Pause:** stop and clear the queue, or a sleep timer?
8. **Rating mode:** want star ratings on Now Playing, or keep it simpler?
9. ~~**Games timing**~~ Answered: Ring Breaker and Stack Drop are built right after M0 (M8a).
10. **GitHub:** create a private repo (`Akuma888/clickwheel`) when we start, or keep it in this local repo like the others?
