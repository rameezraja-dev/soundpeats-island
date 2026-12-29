<h1 align="center">Soundpeats Island</h1>

<p align="center">
  Control your SOUNDPEATS Air5 earbuds from an island around the MacBook notch
  or your Android phone's camera.
</p>

| App | Folder | Needs |
|---|---|---|
| Soundpeats Mac | [`mac/`](mac/README.md) | macOS 13 or later |
| Soundpeats Island for Android | [`android/`](android/README.md) | Android 14 or later |

Both show the battery of each bud and the case, and control noise cancellation
and its five levels, game mode, touch lock and dual connection. They have only
been tested with the SOUNDPEATS Air5.

## Mac

<p align="center">
  <img src="mac/docs/media/island-morph.gif" width="720" alt="The island opening from the MacBook notch into the battery view, then the full controls">
</p>

## Android

<p align="center">
  <img src="android/docs/media/island-app.gif" width="600" alt="The island opening from the phone's camera into the battery view and the controls, then the app's Enable island switch turning it off and on">
</p>

The images use sample battery levels. The Android one is an animation drawn from
the app's own sizes and colours, not a screen recording.

## Code

The two apps share no code, but the Android app follows the Mac app's Air5
protocol, and its tests use the same captured replies. If you change the protocol
in one, check the other.

## Thanks

Thank you to [Yash Raut](https://yashraut.me), the original author. The Mac app is
adapted from Yash's open-source app,
[Nothing X for Mac and Windows](https://github.com/yashraut362/nothing-x-mac).

Thank you also to [Naren A](https://github.com/ntbnaren7), who designed the notch
island in [a redesign of that app](https://github.com/ntbnaren7/nothing-x-mac).
The Android island follows the same design.

Protocol references: [OpenPeats](https://github.com/Wasabules/OpenPeats),
[peats](https://github.com/hamidriaz1998/peats) and
[budsctl](https://github.com/hammad-iftikhar/budsctl).

## License

[MIT](LICENSE)

Unofficial, and not affiliated with or endorsed by SOUNDPEATS. "SOUNDPEATS" is
their trademark.
