# Spinbox (working name)

An original click wheel music player for Plex, for the phone and tablet. The full plan is in [PLAN.md](PLAN.md).

**Current state: v0.18.0**
- **Offline (M6):** hold Select on an album, playlist or song and choose Download, or use the Downloads menu.
  - **Keep on Phone:** hold Select on a playlist. Its songs are downloaded and follow the playlist as it changes, on Wi-Fi only, up to Downloads > Playlist Space (20 GB to start; 3 GB always stays free).
    - MP3, AAC and Ogg files are copied as they are; FLAC and the rest become 320K MP3.
    - One transfer at a time (the server cuts off a second one), and it steps aside while you stream.
    - A background check runs every 6 hours or so. Kept playlists also show in the car without a connection.
  - Auto-Cache keeps what you play.
  - Offline Only plays just what's on the phone.
- **Games:** Ring Breaker, Stack Drop, Name That Track (clips from your library) and Orbit Defense.
- **Settings:**
  - Streaming quality for Wi-Fi and cellular (Original / 320 / 192 / 128K MP3)
  - Sleep timer
  - Seven themes: Brick, Neon Arcade, Weather 95, Candy Grape, Candy Lime, Refresh and Tape (the last two are ports of Rockbox themes, credited in About)
- **Volume** moves 1% per wheel click, finer than the phone's own 15 steps.
- **Volume Leveling** (on by default): plays songs at about the same loudness, using the Plex server's loudness analysis.
  - Songs played in album order keep the album's own balance. It only turns songs down, never up.
  - Settings shows NO DATA if the server hasn't analyzed the music.
- **Equalizer** (Settings): nine presets plus bass and treble, set separately for the car, headphones and speaker, and switched automatically. Android Auto counts as the car. A Bluetooth device gets a guess from its name, which the last row on the screen changes. Boosts turn the music down slightly first, so loud songs do not distort.
- **Lyrics:** press Select on Now Playing when a song has them. Timed ones follow the song; spin to look around, Select plays from that line.
  - They come from Plex (your own lyric files, then LyricFind when the server can fetch it), else from LRCLIB, a free community site.
  - LRCLIB is sent only the title, artist, album and length. Turn it off with Settings > Online Lyrics.
  - LRCLIB often has several timings of a song; the one that others back up is used, and impossible ones are dropped.
  - Lines early or late? Hold Select on the lyrics and spin to shift them. It is remembered for that song.
  - Lyrics are saved on the phone, so each song is looked up once.
- **Streaming:** the playing song downloads first and the next one after it. If data runs low, playback refills once instead of stuttering.
- **Android Auto:** Home, Playlists, Artists and Albums on the car screen, with covers, Up Next, shuffle and repeat. The phone app doesn't need to be open.
  - Voice: "Play ... on Spinbox" with an artist, song, "song by artist" or playlist. It answers within the Assistant's 10-second limit and copes with misheard names.
  - One-time setup: Android Auto settings, tap Version 10 times, then Developer settings, Unknown sources.
  - Only Android Auto and Google Assistant may browse (the list is in `CarService`); covers go through `ArtProvider`, so the Plex token stays in the app.
- **Search** covers every matching artist, album and song title, best matches first.
- **Plex sees your listening:** what's playing shows in the Plex dashboard, plays are counted, and star ratings sync.
- **Shuffle Songs** covers the whole library. It starts at once from a stock of random songs listed on the phone, topped up in the background, so a busy server or a huge library does not hold it up.
- **Resume:** the queue and position survive closing the app.
- **Plex sign-in** happens in your browser with a PIN: the app never sees your password.
  - Use Main Menu → Sign In to Plex, or Settings → Plex.
  - The token is encrypted with an Android Keystore key.
- Spinbox finds your server (trying local, remote and relay connections and keeping the best) and your Music library.
- **Browse your real library:** Playlists, Artists, Albums, Songs, Genres, Recently Added and Search.
  - Long lists load page by page as you spin.
  - Now Playing shows the album cover, dithered into the LCD shades.
- **Real playback (M3):**
  - Background playback with a media notification, lock-screen and Bluetooth/headset controls.
  - Gapless chaining, audio focus, and pause on unplug.
  - Full-color album art on Now Playing. Settings → Album Art switches to the LCD dither.
- Four wheel games: **Ring Breaker**, **Stack Drop**, **Name That Track** and **Orbit Defense** (Main Menu → Games).

## Build and install
```powershell
powershell -ExecutionPolicy Bypass -File tools\build_app.ps1 -Device 192.168.1.61:PORT,192.168.1.237:PORT
```
- Toolchain: `..\tools-android` and `..\platform-tools` (no Android Studio).
- Signing: `signing.local.ps1` here, else the shared `..\signing.local.ps1`.
- Output: `build\Spinbox.apk`, also copied to Downloads.
- Use `-NoInstall` to just build.
- Find the wireless debugging ports with `adb mdns services`.
- If a device needs pairing again: `tools\pair_phone.ps1` (add `-Tablet` for the tablet).
- The launcher icon comes from `tools\make_icon.ps1`.

## Controls
| Wheel | Action |
|---|---|
| Circular drag | Scroll (clockwise = down). A fast spin in a long A-Z list jumps letter by letter. |
| Center | Select. **Hold** for options: on a song, Play Next/Add to Queue/Go to Album/Artist; on Now Playing, Up Next. |
| Menu (top) | Back. **Hold** to jump to the Main Menu. In a game, pause. |
| Play/Pause (bottom) | Toggle. **Hold** to stop and clear the queue. |
| Next / Prev (right / left) | Skip. **Hold** to scrub. |

- **Now Playing:** Select cycles what the wheel controls: Volume → Scrub → Rating → Shuffle → Repeat.
- **Settings:**
  - Plex
  - Sleep timer
  - Shuffle and repeat
  - Volume leveling
  - Stay awake
  - Offline only, auto-cache, download on cell
  - Wi-Fi and cell quality
  - Theme
  - Album art (color or LCD)
  - Haptics
  - Click sound
  - Ticks per turn
  - Acceleration
  - Game sounds
- **Keyboard/D-pad (for testing):** arrows = wheel, Enter = Select, Space = Play, M = Menu, Back = Menu.

## Layout
- `src/com/spinbox/player/ui`: device view (rendering + wheel input), controller, screens, pixel font, themes, haptics
- `src/com/spinbox/player/games`: GameScreen host + Ring Breaker, Stack Drop, Name That Track, Orbit Defense
- `src/com/spinbox/player/plex`: Plex client (PIN sign-in, servers, connection racing, libraries), Keystore token store, saved state
- `src/com/spinbox/player/model`: Track / Album / Artist
- `src/com/spinbox/player/play`: Player (MediaPlayer + gapless + MediaSession + audio focus) and PlaybackService (foreground media notification)
