# SC Files for Android (native: Kotlin + Jetpack Compose + Media3)

Native Android client for the SC Files catalog. It uses the same backend as the website
(`/api/movies`, `/api/series`, `/api/collections`, `/api/tmdb`) and plays files straight from your
stream bot's `/dl/` links.

| Screen | What it does |
|---|---|
| Home | Continue watching, Movies, Series, Collections (cached, opens instantly) |
| Search / Library | Filters by title slug (same as the site) + collection names |
| Detail | Backdrop, rating/year/runtime/genres, overview, qualities, **cast & crew**, seasons + episodes with stills |
| Collections | Like the website: an "Enter Collection" screen starts the looping theme music (`bg-music`), with a Theme/Pause button |
| Player | Media3 ExoPlayer: landscape immersive, seek/speed, **audio-track switching**, **Info** button (overview + cast & crew of the movie / episode), subtitle menu (CC) with **delay ±0.1/0.5 s** (remembered per title), quality switch that keeps your position, resume, auto-next episode, **Chromecast** |
| Share | Share button on every movie, series, episode and collection |
| Player gestures | Double-tap left/right = ∓10 s, swipe the left half for brightness, the right half for volume, hold anywhere = 2× speed |
| Picture-in-picture | Press Home while a video plays (or tap **PiP**) to keep watching in a small window |
| Continue watching | Hold a title: *Remove from list* / *Mark as watched*. Finished titles get a ✓. Episodes show an **Up next** countdown (cancel or play now) |
| Offline downloads | **Download** on every movie and episode (quality menu, Wi-Fi-only by default, subtitles included). Android shows the progress notification. *Downloads* screen (arrow icon on Home) plays and deletes them |
| Recommendations | **Recommended for you** on Home (from what you watched) and **More like this** on every title: TMDB recommendations, kept to titles in your catalog |
| Slow connection | After repeated buffering the player offers *Switch to 480p?* (Settings can turn it off) |
| Lock screen / Bluetooth | Media notification with play/pause/seek, lock-screen and headset controls; audio keeps playing when the screen turns off (setting) |
| Skip intro / recap / credits | *Skip intro*, *Skip recap* and *Next episode* buttons from `data/skips.json` on your website (format below) |
| Update notification | A background check every ~6 hours (even with the app closed) posts *SC Files x.y.z is available*; tap it to open the update dialog. One notification per version; the notification disappears once you are up to date. Switch in Settings → Notifications |
| Offline mode | No connection: banner on Home, the app opens on **Downloads**, and the catalog refreshes when the connection returns |
| Next episode | A **Next episode** button appears 30 s before the end (tap to jump straight in). The first MBs of the next episode are fetched ahead of time so it starts instantly. If you do nothing, the 5-second *Up next* countdown follows the end |
| Theme | Settings → Appearance: AMOLED black and six accent colours |
| Tablets / landscape | Larger posters and grids, readable column widths, backdrop never taller than the screen allows |
| Settings | Quality on Wi-Fi vs mobile data, subtitle size/default, auto next episode, theme music, Wi-Fi-only downloads, clear cache, update check |
| Report a problem | Settings → Report a problem: your description + app version, phone, network and the recent app log, sent through the share sheet |

Embedded subtitles and audio tracks need **no server work and no custom demuxer**: ExoPlayer reads the
MKV/MP4 tracks itself.

## Build the APK

### A) On GitHub (no Android Studio)
1. Push this folder to a GitHub repo.
2. (Once) create a signing key so updates install over each other:
   `keytool -genkeypair -v -keystore release.jks -alias scfiles -keyalg RSA -keysize 2048 -validity 10000`
   then `base64 -w0 release.jks` and add these repo secrets (Settings → Secrets → Actions):
   `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (= `scfiles`), `KEY_PASSWORD`.
   Keep `release.jks` safe: lose it and users must uninstall to update.
3. Actions → **Build APK** → Run workflow → download the `SCFiles-apk` artifact → `SCFiles.apk`.

### B) Android Studio
Open the folder, let Gradle sync, then Build → Generate Signed App Bundle / APK (or run on a device).
Or in a terminal: `./gradlew assembleRelease` (APK in `app/build/outputs/apk/release/`).

## Share links open the app (App Links)
Share buttons create normal website links, e.g. `https://scfiles.vercel.app/movie/<id>`,
`/series/<id>/season/<s>/episode/<e>`, `/collection/<key>`.
- App installed → Android opens the link in the app.
- Not installed → it simply opens the website.

One-time setup so Android *verifies* the app for your domain:
1. Run the **Build APK** workflow. Open the run → **Summary**: it prints the signing fingerprint.
2. Paste it into `.well-known/assetlinks.json` of **both** `SC-Files-main` and `scfiles-test-main` (placeholders are already there) and deploy both sites.
   Check `https://scfiles.vercel.app/.well-known/assetlinks.json` and `https://scfiles-test.vercel.app/.well-known/assetlinks.json` open in a browser.
3. Reinstall the APK. (Always sign with the same keystore, otherwise the fingerprint changes.)

If a link still opens the browser: Android Settings → Apps → SC Files → *Open by default* → add `scfiles.vercel.app`.
Links from `scfiles-test.vercel.app` open the app too. Share buttons create `scfiles.vercel.app` links; change `HOST` in `data/Links.kt` to share test links instead. Hosts are listed in the manifest `<data android:host>`.

## Chromecast
The Cast button appears in the player when the phone has Google Play services and a Cast device is on the Wi-Fi.
Playback moves to the TV and back with the same position. Limits: Chromecast plays MP4 best; MKV works only on
newer Cast devices (Google TV / Ultra); subtitles are not shown on the TV.

## Updating the app (in-app updates)
Users never reinstall manually after the first install:
1. You change the code and push it to GitHub.
2. Actions → **Build APK** → Run workflow → type the new version (e.g. `1.0.2`) and a short "what's new".
3. The workflow builds the APK, signs it, and publishes a GitHub **Release** with `SCFiles.apk` + `version.json`.
4. Every phone checks `version.json` when the app opens (and via *Version … · Check for updates* at the bottom of Home).
   If it is newer, an **Update available** dialog downloads the APK and opens Android's installer.

Rules that make this work:
- **Always sign with the same keystore** (the four `KEYSTORE_*` secrets). Without them the workflow builds but does **not** publish a release,
  because phones refuse an update signed with a different key.
- The first build that contains the updater must be installed by hand once (uninstall an older, differently-signed copy first).
- Each user must allow "Install unknown apps" for SC Files once; the app opens that screen for them.
- The app downloads from `https://github.com/<owner>/<repo>/releases/latest/download/version.json` (`MANIFEST_URL` in `data/Updater.kt`),
  so that place must be readable **without a login**. The workflow tests this after publishing and fails with a clear message if it is not.
  - Public repo: nothing to do.
  - Private repo: create an empty **public** repo with a README (e.g. `scfiles-releases`), then in the source repo add the variable
    `RELEASES_REPO` = `owner/scfiles-releases` (Settings → Secrets and variables → Actions → Variables) and the secret `RELEASES_TOKEN`
    (a fine-grained personal access token with *Contents: Read and write* on that repo). Finally change `MANIFEST_URL` to that repo.
- The app checks every time it starts (and when you return to it after 30+ minutes). *Check for updates* at the bottom of Home checks now
  and tells you the reason if it fails.
- To force everyone to update, edit `force` / `minVersionCode` in `version.json` on the release.

## Install / distribute
Host `SCFiles.apk` on your site. Users open it and allow "Install unknown apps" for their browser.

## Notes
- Needs JDK 17. minSdk 24 (Android 7+).
- Audio codecs: ExoPlayer plays AAC/AC3/E-AC3 where the phone supports them; DTS usually does not play on phones.
- The backend is on Render's free tier and can take up to ~1 minute to wake: the home screen shows a retry.
- Subtitle delay: subtitle files (.srt/.vtt) can be moved earlier or later; tracks inside the video can only be delayed.
- Constants worth knowing: backend URL in `data/Api.kt`; app id in `app/build.gradle.kts`.


## skips.json (skip intro / recap / credits)
Put it at `data/skips.json` in the website repo (already created with an example). The app downloads it from
`https://scfiles.vercel.app/data/skips.json`, so edit, commit and deploy the site: no app update needed.
Times are in **seconds**. Turn on *Settings → Developer → Show playback time* to read the times off the player.

```json
{
  "series-id": {
    "intro": [30, 95],                 // default for every episode: [start, end]
    "recap": [0, 20],
    "credits": 2540,                   // when the credits start
    "episodes": { "s1e2": { "intro": [12, 80], "credits": 2490 } }   // per-episode overrides
  },
  "movie-id": { "intro": [45, 110], "credits": 6900 }
}
```
(JSON has no comments: remove the `//` notes when you copy this.)
