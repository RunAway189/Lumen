# Changelog

## 1.0.0 (first public release, unreleased)

The first release of Lumen for the AYN Odin 3 and Odin 3 Portal.

- Selene's Spotlight and Collection home views, with a live crossfade between them (Select).
- One library for Android, GameNative, DroidDeck, Moonlight and emulator games: L1 / R1 switch sources (each with its
  app's own logo), L2 / R2 filter.
- Automatic artwork, game details, screenshots and trailers from Steam, IGDB (through Playnite's service), RAWG and SteamGridDB, with no key needed.
- Double-Home pause and resume, a loading cover over launches, and clear messages when a game can't start.
- Spotlight cards: Captures, Activity, Surprise me, News and Store. Y on a card moves it along the row (A drops it,
  B puts it back), and the order stays.
- A profile menu under the signed-in profile's avatar in the top bar (Up from the row): Switch profile, Edit profile and
  Achievements (Steam, by QR sign-in, and RetroAchievements for ROMs).
- Your own collections, and four ways to sort Collection.
- The Steam QR sign-in now renews itself through Steam's browser sign-in, so achievements and owned games stay up to
  date with a private Steam profile too. One QR sign-in lasts about six months: two weeks before it runs out, Lumen says
  by when to sign in again, and the Steam account row offers it.
- Your own Steam Web API key (Settings > Games, under the Steam account) is the fallback for a public profile when Steam
  won't renew the sign-in. The achievements screens say when your Steam game details are private.
- PC streaming (Settings > Game sources): Lumen finds your Sunshine or Apollo PC, imports its games and keeps them in
  sync, launches them in Moonlight straight into the game, shows "PC offline" when the PC is off, and can add the Steam
  games you've played to the PC. The host's certificate is pinned on first login.
- Pick the emulator for each system or game, and import favourites and hidden games from ES-DE.
- Kids' profiles with chosen games, a daily play-time limit and a parent's PIN.
- Hold Home in a game for the quick panel: play time today (and a kids' profile's time left), Screenshot (saved to
  Captures), volume, brightness, auto-brightness, Do Not Disturb, Wi-Fi and Bluetooth status, the notification shade,
  PULSE, and Close game in any system language.
- Profiles, themes, wallpapers, Selene's sounds and music, a 24-hour clock, and a passthrough-charging battery indicator.
- Touch support on every screen, text size and high contrast.
- Report a problem (Settings > Advanced > Help) copies the details a bug report needs, with nothing personal in it.
- In-app update check against this repository's releases.
- Light on the device: memory stays flat while browsing, one trailer player is reused for every game, trailers play at
  720p, and video, image caches and timers are released while a game is in front.
- Layouts checked at 720p, 4:3, 16:10 and 20:9 and with Android's font size at 130 %.
- Lumen's data stays out of cloud backup, and problem reports leave out keys, network names and folder paths.
