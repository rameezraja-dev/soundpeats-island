# Soundpeats Island for Android

Battery and controls for the SOUNDPEATS Air5, in an island around the phone's
camera and in the app itself.

<p align="center">
  <img src="docs/media/island-app.gif" width="600" alt="The island opening from the phone's camera into the battery view and the controls, then the app's Enable island switch turning it off and on">
</p>

An animation drawn from the app's own sizes and colours, with sample battery
levels.

- **Closed:** the earbuds icon and the battery of the lower bud.
- **One tap:** each bud and the case. **A second tap:** noise cancellation and its
  levels, game mode, touch lock and dual connection.
- **Lock screen:** works without unlocking. It closes after 10 seconds untouched.
- **Enable island:** a switch in the app. With it off, the app still controls the
  earbuds and lets go of them when closed.

## Install

You need Android 14 or later on the phone. On the computer: a JDK, Android's
build-tools 36.0.0 and platform 36, and `kotlinc`. The one inside Android Studio
is found automatically.

```bash
cd android
./build.sh    # runs the tests, then builds build/soundpeats-island.apk
adb install -r build/soundpeats-island.apk
```

The build signs with your Android debug key, so an update must be built on the
same computer.

Open the app, allow Bluetooth, then turn on **Enable island** and allow it in
Accessibility.

Good to know:

- The island is an accessibility service only because that is the one kind of
  window Android draws above the status bar and sends taps to. It gets no events
  and can't read the screen. The app has no internet permission.
- Only one app can control the earbuds at a time, so close other earbud apps.
- The app never connects the earbuds itself. It picks them up once they're
  connected to the phone.
- Vivo phones may close the app in the background. Allow Autostart and high
  background power use for it.
- After a restart, unlock the phone once before the island can appear.

## Code

| File | What it does |
|---|---|
| `Protocol.kt`, `Earbuds.kt`, `Setting.kt` | The Air5 protocol and state, free of Android code so `test/` can run it |
| `EarbudLink.kt`, `Buds.kt` | The Bluetooth connection, shared by the app and the island |
| `IslandService.kt`, `IslandView.kt` | The island's window, and its drawing and touch |
| `MainActivity.kt`, `SwitchRow.kt`, `RingView.kt` | The app's screen |
