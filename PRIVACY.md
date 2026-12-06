# Privacy

Lumen has no account of its own, no analytics, no ads and no telemetry. Nothing about you or your device is sent to
Lumen's author. Your library, play history, profiles, captures and settings stay on your Odin.

Lumen goes online only to fetch things for the screens you open. Each request goes straight from your Odin to the
service named below, which sees your IP address as with any website.

Game art and trailers download by default, so your library has its art from the start. Turn either off, or stop
downloads altogether, in Settings > Games > Downloads.

## What goes online, and why

| What | Sent to | What they receive |
|---|---|---|
| Game artwork, details, screenshots and trailers | Steam's public store pages and CDN (`store.steampowered.com`, `api.steamcmd.net`), SteamGridDB | A game's name or Steam app ID |
| Details, backgrounds and screenshots for games that aren't on Steam | Lumen's game-info relay (a Cloudflare Worker, `lumen-game-info.mattxslv.workers.dev`), which asks Playnite's IGDB service (`api2.playnite.link`) and, if needed, [RAWG](https://rawg.io); pictures from IGDB (`images.igdb.com`) or RAWG's CDN (`media.rawg.io`) | Lumen's relay receives a game's name, or the IGDB / RAWG id it gave for it, and passes only that on (never your IP address or anything about you). The relay stores nothing about you; it only caches the answers |
| More artwork for games Steam doesn't cover | Lumen's artwork server (a Cloudflare Worker that forwards to SteamGridDB, `lumen-art.mattxslv.workers.dev`), or SteamGridDB directly with your own key | A game's name or SteamGridDB / Steam ID. The server stores nothing about you; it only caches SteamGridDB's answers |
| Trailers | Steam's CDN, YouTube (`youtube-nocookie.com`) | The video being played |
| Store (free games, sales, top sellers) | Steam, Epic Games, GOG, Microsoft Store, CheapShark | Nothing about you; the lists are the same for everyone (plus your chosen currency's country) |
| News | PC Gamer, Rock Paper Shotgun, PCGamesN and any feed you add | Nothing about you |
| Achievements (only if you sign in) | Steam (`api.steampowered.com`, `steamcommunity.com`) | Your Steam sign-in, to read your achievements |
| ROM achievements (only if you sign in) | RetroAchievements (`retroachievements.org`, badges from `media.retroachievements.org`) | Your RetroAchievements username and Web API key, and the RetroAchievements ids of the games you open. Your ROM files never leave the device: Lumen hashes them on the Odin |
| Update check (can be turned off in Settings > Notifications) | GitHub (`api.github.com`) | Nothing about you |

## On your device only

- **Steam sign-in:** optional, by QR code. The sign-in is stored encrypted with a key held by Android's Keystore.
- **Your SteamGridDB key**, if you add one: stored encrypted the same way.
- **Your PC's web-page login** (PC streaming), if you set it up: stored encrypted the same way, sent only to that PC on
  your network, and left out of backups and problem reports.
- **Your RetroAchievements username and Web API key**, if you sign in: stored encrypted the same way. Backups hold
  the username, never the key.
- **Usage access** (play time and recently played): read on the device, never uploaded.
- **Captures** (your screenshots and clips): read from your photos and videos when you allow it, never uploaded.
  A screenshot you take from the in-game quick panel is saved as a picture in Pictures/Screenshots/Lumen on the
  device, named after the game and the time, and nowhere else.
- **Backups** you make in Settings > Advanced are files you choose where to save. Lumen is left out of Android's
  cloud backup; a device-to-device transfer can copy its data, but never your keys or sign-ins.
- **Report a problem** (Settings > Advanced) builds a short text report only when you choose it and puts it on the
  clipboard; nothing is sent. It holds Lumen's version, the device model, Android version and screen, the theme and
  changed settings, how many games each source has, which sign-ins and permissions are on (yes/no), and Lumen's recent
  warnings and last crash. No names, accounts, keys, IDs, addresses, file paths or game titles.

## Permissions

Lumen asks only for what a feature needs, when you first use it: Usage access (play time), photos and videos
(Captures), notifications (download and update notices), and optionally Shizuku (to pause games completely). The
accessibility service (the "loading screen" in setup) watches which window is in front and what a launching game's
app shows, so the cover lifts when the game is ready or a dialog needs you; it handles the Home button in games; and it
takes the picture of your game that Lumen fades from when you pause, and the screenshot you ask for from the quick panel.
Nothing else it sees is stored, and nothing leaves the device. For the quick panel, Lumen can also change the screen
brightness and Do Not Disturb once you allow each in Android's settings, and reads whether Wi-Fi and Bluetooth are on
(never the network's name or your location).

## Questions

Open an issue on this repository.
