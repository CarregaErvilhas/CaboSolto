# Cabo Solto for Android

A silent alert when an EV charging location ahead of you needs a photo or an answer, a round trip past several of them, and a way to send photos and answers to [olh'o'posto](https://olhaoposto.ocarroeletrico.com/).

**State:** prototype. Installed from an APK, not from the Play Store.

## Layout

| Path | What |
| --- | --- |
| `core/` | Plain Kotlin, no Android. `Missions.kt` reads olh'o'posto's list of missions, as `readMissions()` in `../volta.js` does, and changes nothing in it; `AlertEngine.kt` decides when to alert; `simulatedDrive()` makes a test trip; `BaseMap.kt` (roads and towns) and `Streets.kt` (streets, from a PMTiles file) are what the maps are drawn on; `Volta.kt` is the trip, as `../volta.js` plans, opens and shares it, and `Start.kt` reads where it starts, as the site's form does; `Answering.kt` is the limits of an answer and what the server says to it; `Sending.kt` (what each photo needs, the place it goes to, what the server answers), `PhotoFile.kt` (position and date, and a file with nothing else in it), `Mosaic.kt`, `Faces.kt` and `Plates.kt` are olh'o'posto's upload page in Kotlin |
| `app/` | The app: `TripService` (location while trip mode is on), `Alerts` (notifications), `Feed` (the public list), `Store` (what is kept on the phone), `MainActivity` (the screen), `RadarCard` (the map), `VoltaActivity`, `VoltaMap` and `Planner` (the trip: its screen, its map, and everything it remembers), `AnswerActivity` and `Answerer` (answering a question), `Page` (what the screens over the first one share), `Here` (the position while the map is on screen), `StreetMap` (downloads and keeps the streets), `Updates` (finds and installs new versions), `SendActivity` and `ZoneEditor` (the screen that sends photos), `Sender` (the photos and everything done to them), `PhotoFiles` (opens, blurs and encodes them), `FaceFinder` and `PlateFinder` (suggest the faces and the number plates), `Account` (signing in), `Api` (olh'o'posto) |

## Decisions

- **For alerts, the maps and the trip, the position never leaves the phone.** The public list, and the map's main roads and towns, are downloaded whole, and the matching happens on the phone.
- **The app has no rules about places.** Which ones exist, their names and texts come from the list. The app only leaves out what the person turned off (photos, questions, unconfirmed places).
- **The streets are asked for by area, never by position.** Up to a radius of 2 km the map draws them from the group's own copy of OpenStreetMap (`maptiles.ocarroeletrico.com`), too big to download whole. The app asks for blocks about 15 km wide, so our server learns the area, and near the edge of a block it asks for the next one too. The app says so before it asks for the location, and "Show streets" turns it off.
- **The trip is the site's.** The same places, time and limits give the same stops, and a link from one opens in the other: both are tested on `../test/fixtures/trips.json`. The switches of "What interests me" are for alerts, and don't change the trip.
- **The start of a trip is only in memory.** It is not kept, nor in the link, nor in what Android saves of the screen: when Android closes the app, the trip comes back without it, as on the site after a reload. Only the maps app the person opens gets it. A town or an address goes straight to OpenStreetMap's Nominatim, when the button is pressed and at most once a second; coordinates and Google Maps links are read on the phone.
- **The trip's streets come in the blocks of the rectangle around its stops and start, and no others.** On a diagonal trip, one of them may have no stop. Which ones, and whether any, depends only on those blocks: never on how wide the trip is, nor on the margin drawn around it. With more than four, the map has the country's main roads only, which come whole.
- **A trip's link opens the app from Android 15 on.** The trip is after the `#`, which older versions don't look at: there the app would take the site's home page too, so the link opens the site. Sharing the link with the app, or pasting it where the start goes, works everywhere. `../site/.well-known/assetlinks.json` says the release is ours; `prototipo` has another key, so turn its link on by hand, in Android's settings for the app, under "Open by default".
- **Answering is commenting on the station,** as on olh'o'posto's own page, with its rules. The answer goes to the question's station, never to the location it is in.
- **Only sending photos and answers needs an account.** The person signs in with OpenStreetMap in the phone's browser, and the app gets a token that can only do that (`src/appauth.ts` in olh'o'posto). Up to 0.7.0 it was only for photos: whoever signed in then is asked again when they go to answer, and not before. The old token stays until there is a new one. The app then asks olh'o'posto to revoke it; if that fails, it is still on the person's account page, where they can. It is kept encrypted with a key of the phone's Keystore. Signing out deletes it from the phone and asks olh'o'posto to revoke it. Without a connection it can't, and the app says so: the person revokes "Cabo Solto (Android)" on their account page.
- **No access to the gallery.** Android's picker hands over only the photos chosen. The app asks it for where they were taken (`EXTRA_REQUEST_LOCATION_METADATA_ACCESS`), and Android asks the person. Without that question, whether the position comes depends on the picker and on the app the photo is from: most leave it out, and the person finds the place nearby or by name. When it does come, it is used, and sent to the moderators, like any other.
- **Nothing in a photo but the picture.** What is sent is drawn on a new bitmap, never the decoder's: that one brings the brightness map of an Ultra HDR photo, which shows what was blurred. Every file is checked before it leaves.
- **Faces and number plates are only suggested.** The models are the ones olh'o'posto's page uses, on LiteRT alone: MediaPipe's own library brings Google's `datatransport`. They sometimes take a hand for a face or a sign for a plate, and miss some: the person decides. A search that fails leaves the other one, and marking by hand, as they are. They come inside the app, which works without a connection, and are only read when a photo is opened. LiteRT and both add about 6 MB to the download.
- **The number plate model is under GPL-3.0, and is the only thing here that is.** `app/src/main/assets/license_plates_yolov9t_640.tflite` is a file of its own that the app's code, under MIT, only reads. `app/src/main/res/raw/gpl_plates.txt`, which the app shows, has its author, where it comes from, what was changed and the licence. It is made by [`plate-model.sh`](https://github.com/CarregaErvilhas/OlhaOPosto/blob/main/worker/scripts/plate-model.sh) in olh'o'posto's repository, and is the same file as there: change both together. The app's libraries are under Apache-2.0 and its font under OFL 1.1.
- **No Google Play Services.** Android's own `LocationManager` works on every phone.
- **Trip mode is a foreground service** started from the open app. It needs location only "while using the app", and stops by itself after 45 minutes in the same place.
- **"Always" is optional and off by default.** It needs the background location permission, and comes back after a restart. After 5 minutes in the same place it checks the position every 30 seconds instead of every 2, until the phone moves again.
- **Silent by default.** The alert channel has no sound or vibration. Android lets only the person change that afterwards, so the app opens Android's own settings.
- **Language: Android's setting and the app's are one.** From Android 13 the app's own choice writes the per-app language of the system, so both always agree; before that the app keeps it. English is the fallback for phones in any other language.
- **Theme: the phone's, light or dark.** `Look` tells Android 12 and later, as Google advises, and applies the choice itself before that. The colours are Material 3's roles in the tones it asks for, not the wallpaper's: on the map each colour means something.
- **The map is drawn off the main thread, into an image.** A city has thousands of streets: drawing them in the way of taps froze the app.
- **The app offers its own updates.** There is no store to do it. About once a day it asks GitHub for the address of the latest release, and says so when that is newer. It only downloads after a yes, straight into Android's installer, which asks again and refuses a file signed with another key. With "always" on, one silent notification per version tells who never opens the app. Only the `release` build does this: over `prototipo` it would install a second app.
- **Texts are written in each language, not translated.** Words the system also uses follow Android's own British English and European Portuguese ("Allow all the time", "Permitir sempre"), from the `strings.xml` files of AOSP.
- **Android Auto shows the alert as a message.** Outside the Play Store, Android Auto accepts message notifications (with "unknown sources" on in its developer options) but no apps built with the Android for Cars App Library. Messages must offer a reply and "mark as read": both just mean "seen".

## Build and test

Run from this folder.

JDK 17 or newer and the Android SDK (platform 37.2).

```sh
./gradlew :app:assemblePrototipo   # the APK to install
./gradlew :core:test :app:lint
```

`prototipo` is for trying changes. It installs next to the real app, and it is signed with the debug key of the machine that builds it: an APK from another machine doesn't install over it, so uninstall first. To try sending photos without touching the real site, run olh'o'posto's Worker on this computer. It is in another repository: clone [OlhaOPosto](https://github.com/CarregaErvilhas/OlhaOPosto) and, in its `worker/` folder, run `npm ci`, `npm run db:local`, `npm run import:local` and `npx wrangler dev --local-upstream localhost:8787 --upstream-protocol http`. Then, back here, `adb reverse tcp:8787 tcp:8787` and build with `-Psite=http://localhost:8787`. Without those two flags the Worker takes itself for the real site. Every pull request that touches the app keeps one, `cabosolto-prototipo`, in the artifacts of the **Android** workflow.

## Release

Change `appVersion` in `app/build.gradle.kts` (`X.Y.Z`, with Y and Z up to 99), by PR. The merge publishes it: there is no tag to push. If it fails, fix the cause and run the **Android release** workflow again, on `main`.

`android-release.yml` builds and signs that commit, tags it `android-vX.Y.Z` and publishes it. The latest one is always at <https://download.ocarroeletrico.com/cabosolto.apk>, which the site and the app's updates use. It is a redirect rule in Cloudflare, to <https://github.com/CarregaErvilhas/CaboSolto/releases/latest/download/cabosolto.apk>. GitHub needs the newest app release to be its "latest": `android-latest.yml` keeps an engine release from taking "latest". To check where an APK came from: `gh attestation verify cabosolto.apk -R CarregaErvilhas/CaboSolto`.

## The signing key

Phones only accept an update signed with the same key as the app they have. Lose the key and everyone has to uninstall and start again; leak it and somebody else can sign an "update".

- `scripts/new-key.sh` makes it, once, on the maintainer's computer. It never goes through the repository.
- GitHub keeps a copy in the `android-release` environment, which only `main` can use. Only the job that signs reads it, and no Gradle or library code runs in that job. GitHub never gives a secret back: this copy is not a backup.
- The backup is the maintainer's: `cabosolto.p12`, `password.txt` and `certificate-sha256.txt`, in a password manager and in one other place.
- The release fails if the APK is not signed with the key whose fingerprint is in `ANDROID_CERT_SHA256`.
