<img src="docs/images/banner.jpg" alt="Sillon: your music, the radio, and the songs you hear around you">

# Sillon

A dark, quiet music player for Android. It plays the files on your phone, NTS and other radio, and the songs your Pixel recognises around you. *Sillon* is French for the groove of a record.

Built with Kotlin and Jetpack Compose. No account, no ads, no tracking.

<p>
  <img src="docs/images/player.webp" width="24%" alt="The player: round artwork in a disc, with the progress around its rim">
  <img src="docs/images/albums.webp" width="24%" alt="Albums as a grid of covers">
  <img src="docs/images/radio.webp" width="24%" alt="Radio: NTS 1 and 2 live, NTS mixtapes and stations around the world">
  <img src="docs/images/widget.webp" width="24%" alt="The home screen widget with the song that is playing">
</p>

<sub>The songs and covers in these screenshots are made up. The radio shows are real.</sub>

## What it does

- **One player for everything.** Drag along the rim of the disc to move through a song, swipe the artwork for the next one, and drag the queue into the order you want. The background takes its colour from the cover.
- **Long things behave.** From 20 minutes on, next and previous become +30 s and −10 s, and it remembers where you stopped.
- **Your library, editable.** Change titles, artists, covers and track order, move songs between albums like folders, and delete files. Edits are written into the files, so other apps see them too.
- **Tidy up.** It suggests a clean name, the album and its cover, and you accept or skip. NTS shows get an album per show, the host as the artist and the date as the title. If you want something else, write it in your own words: the phone's own AI model (Gemini Nano, where there is one) reads your rule once, shows what it understood, and nothing leaves the phone for it.
- **Whole albums.** Paste or share an album link from Amazon Music, Spotify, Apple Music or YouTube Music, and Sillon finds the album on YouTube Music, to play or download with its cover. Only the album's name is read from the link.
- **Discover.** What you played last, the show on NTS 1, NTS's picks, what is trending on YouTube Music, and songs that go with the ones you play and like. It needs no account: YouTube Music is only asked what goes with a few songs. The box at the top searches your library, the NTS archive and YouTube at once.
- **One thing leads to another.** Hold a song in an NTS tracklist to go to its artist: popular songs, albums, similar artists, and the NTS episodes that played them, which start right at that song. Under an album you see the songs you don't have yet, and under a show its other episodes. Discover has a row of NTS shows that play your artists.
- **Radio.** NTS 1 and 2 with the show that is on, the NTS mixtapes, FIP, KEXP, dublab, Radio Paradise, BBC and any address you add.
- **NTS episodes.** Browse, search, stream or keep them on your phone, with their tracklists. Sign in to NTS and your saved episodes stay the same here and there. What you like also shows up in your library and in a Liked playlist that fills itself. Pull down to sync right away.
- **Songs you hear.** Choose a screenshot of your Pixel's Now Playing favourites, or share it to Sillon, and the songs are added, ready to play. The picture is read on the phone and needs no permission.
- **One place for sound.** This phone, Bluetooth or a cast speaker, from the same button.
- **A widget and a media notification** with the same controls.

## Install

There is no ready-made download. Build it and install the APK on a phone with Android 13 or later:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

Without a `keystore.properties` the APK is signed with your debug key, so keep building on the same computer or updates won't install over it.

## Limits

- Version 0.5, made for my own Pixel 10 Pro. 64-bit ARM phones only.
- Casting and Bluetooth switching haven't been tried on real speakers yet.
- Now Playing has no way in for other apps, so its favourites come from screenshots. You can also share one song at a time from it.
- NTS has no public way in either. You sign in on its own page, and Sillon then opens episode pages out of sight and presses their save button. It never sees your password.
- NTS, SoundCloud and YouTube have no official way in for an app like this, so a change on their side can break streaming until the app is updated.
- An album link only works if YouTube Music has the album too.
- It can save audio from YouTube, which the Play Store doesn't allow, so it won't be there. Only save what you have the right to keep.

## Tests

`./gradlew testDebugUnitTest` runs the offline tests, and `./gradlew connectedDebugAndroidTest` the ones that need a phone or emulator. Add `-Plive` to also check that NTS, SoundCloud and YouTube still answer the way the app expects. Run that first when streaming breaks: the usual fix is a newer NewPipeExtractor in `gradle/libs.versions.toml`.

## Where things are

| Folder | What |
| --- | --- |
| `data/` | The database: tracks, albums, playlists, stations |
| `library/` | Scanning files, editing tags, covers, downloads, reading Now Playing screenshots, Tidy up, the NTS naming rule, your own rules, finding what goes with your music |
| `net/` | NTS, YouTube and SoundCloud addresses, stations, albums and covers from YouTube Music, album links |
| `playback/` | The media service, the queue, casting and outputs |
| `ui/` | Screens |
| `widget/` | Home screen widget |

- A track is one row whether it is a file, online, or both. `localUri` means it is on the phone.
- Edits go to the database and into the file's own tags. Deleting uses Android's 30-day trash.
- The 20-minute limit is `LONG_MS`.

## Licence

[GPL-3.0](LICENSE), because it includes [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor). Sillon is not connected to NTS, YouTube, SoundCloud or any of the stations.
