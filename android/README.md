# Cabo Solto for Android

A silent alert when an EV charging location ahead of you needs a photo or an answer. Tapping the alert opens [olh'o'posto](https://olhaoposto.ocarroeletrico.com/).

**State:** prototype. Installed from an APK, not from the Play Store.

## Layout

| Path | What |
| --- | --- |
| `core/` | Plain Kotlin, no Android. `Missions.kt` is the same merge as `missions()` in `../volta.js`, which stays the reference; `AlertEngine.kt` decides when to alert; `simulatedDrive()` makes a test trip |
| `app/` | The app: `TripService` (location while trip mode is on), `Alerts` (notifications), `Feed` (the two public files), `Store` (what is kept on the phone), `MainActivity` (the screen) |
| `scripts/parity.mjs` | Writes what `volta.js` makes of the current data, for `ParityTest` |

## Decisions

- **The position never leaves the phone.** The two public files are downloaded whole, and the matching happens on the phone.
- **No Google Play Services.** Android's own `LocationManager` works on every phone.
- **Trip mode is a foreground service** started from the open app. It needs location only "while using the app", and stops by itself after 45 minutes in the same place.
- **"Always" is optional and off by default.** It needs the background location permission, and comes back after a restart. After 5 minutes in the same place it checks the position every 30 seconds instead of every 2, until the phone moves again.
- **Silent by default.** The alert channel has no sound or vibration. Android lets only the person change that afterwards, so the app opens Android's own settings.
- **Language: Android's setting and the app's are one.** From Android 13 the app's own choice writes the per-app language of the system, so both always agree; before that the app keeps it. English is the fallback for phones in any other language.
- **Texts are written in each language, not translated.** Words the system also uses follow Android's own British English and European Portuguese ("Allow all the time", "Permitir sempre"), from the `strings.xml` files of AOSP.
- **Android Auto shows the alert as a message.** Outside the Play Store, Android Auto accepts message notifications (with "unknown sources" on in its developer options) but no apps built with the Android for Cars App Library. Messages must offer a reply and "mark as read": both just mean "seen".

## Build and test

Run from this folder.

JDK 17 or newer and the Android SDK (platform 37.2).

```sh
./gradlew :app:assemblePrototipo   # the APK to install
node scripts/parity.mjs ../volta.js
./gradlew :core:test :app:lint
```

`prototipo` is signed with the debug key of the machine that builds it. An APK from another machine doesn't install over it: uninstall first.
