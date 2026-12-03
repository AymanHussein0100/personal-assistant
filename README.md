# Personal Assistant

A small Android app that will grow into a personal assistant: tasks, alarms, opening apps, settings.
Version 0.1 is a start, not the finished thing. The only part that actually works is a test notification,
and it exists so the build-and-install pipeline can be proven end to end.

- Kotlin + Jetpack Compose, Material 3, single activity
- `com.aymanhussein.personalassistant`, minSdk 26, compileSdk/targetSdk 35, JDK 17

## What works right now

The home screen lists the features that are planned (tasks, alarms, opening apps, settings) and marks
them clearly as not built yet. Below that there is one button:

**Send a test notification in 10s**

It asks for notification permission on Android 13+, asks the system for exact-alarm permission where
that is required (Android 12+), and schedules an `AlarmManager` alarm about ten seconds out. A
`BroadcastReceiver` catches the alarm and posts a notification on the `reminders` channel. If a
permission is refused, the app says so and falls back to an inexact alarm instead of crashing.

## Get the APK from GitHub Actions

Every push to `main` (or a manual run) builds a debug APK on GitHub's runners and attaches it to the
run as an artifact called `app-debug`.

From a phone browser:

1. Open https://github.com/AymanHussein0100/personal-assistant/actions and sign in.
2. Tap the newest run with a green check.
3. Scroll to **Artifacts** at the bottom of the run page and tap **app-debug**. It downloads a `.zip`.
4. Open the phone's Files/Downloads app, unzip it (Android's Files app can extract a zip), and tap the
   `app-debug.apk` inside.
5. Android will ask to allow installing from this source. Allow it for the browser or Files app, then
   tap Install.
6. Open **Personal Assistant** from the app drawer and tap the button. Allow notifications when asked.

If Android says the app is from an unknown developer, that is expected for a debug build. Tap
**Settings** in that dialog and turn on "Allow from this source" for the app that opened the APK.

## Run it locally later

You need JDK 17 and the Android SDK (platform 35, build-tools 35.0.0).

```bash
git clone https://github.com/AymanHussein0100/personal-assistant.git
cd personal-assistant
./gradlew assembleDebug          # APK at app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # with a phone plugged in and USB debugging on
```

Android Studio works too: open the folder, let it sync, and press Run.

## Layout

```
app/src/main/java/com/aymanhussein/personalassistant/
  MainActivity.kt        single activity + Compose home screen
  ReminderScheduler.kt   notification channel + alarm scheduling with fallbacks
  ReminderReceiver.kt    broadcast receiver that posts the notification
.github/workflows/android.yml   CI: build the debug APK and upload it
```
