<h1 align="center">Soundpeats Mac, in the notch</h1>

<p align="center">
  Control your SOUNDPEATS Air5 earbuds from the MacBook notch.
</p>

<p align="center">
  <img src="docs/media/island-morph.gif" width="720" alt="The island opening from the notch into the battery view, then the full controls">
</p>

## What it does

- **Notch island:** closed, it shows battery and noise mode. One click shows each
  bud and the case, a second opens every control.
- **Island or menu bar:** asked on first launch, changeable in Quick Settings.
  On a Mac without a notch, it opens from the menu bar.
- **Battery:** each bud and the case, checked every 15 seconds.
- **Noise cancellation:** on or off, with five levels.
- **Quick Settings:** game mode, touch lock, dual connection and the firmware
  version.

| Island | Menu bar |
|---|---|
| ![Full island](docs/media/full.png) | ![Menu bar panel](docs/media/menubar.png) |

| Closed | One click |
|---|---|
| ![Closed island](docs/media/compact.png) | ![Battery for each bud and the case](docs/media/glance.png) |

| First launch | Quick Settings |
|---|---|
| ![Choosing the island or the menu bar](docs/media/welcome.png) | ![Quick Settings](docs/media/settings.png) |

The images show the app's real interface with sample battery levels.

## Install

You need macOS 13 or later, [Rust](https://rustup.rs), Node.js and Xcode's
command line tools. In Terminal:

```bash
git clone https://github.com/rameezraja-dev/soundpeats-island.git
cd soundpeats-island/mac
npm install
npm run install-app   # builds and copies it to /Applications
```

Connect the earbuds in Bluetooth settings, open the app, and allow Bluetooth
access when macOS asks. To update, quit the app, then run `git pull` and
`npm run install-app`.

Good to know:

- The app doesn't connect the earbuds itself, so it never takes them from your
  phone. It picks them up once they're connected to the Mac.
- Turning dual connection off can disconnect the earbuds from the Mac. Reconnect
  them in Bluetooth settings.
- macOS may ask for Bluetooth access again after an update.
- Right-click the menu bar icon to open the app at login.

It has only been tested with the SOUNDPEATS Air5.

## Develop

```bash
npm start             # run in development
npm test              # run the tests
npm run build:icon    # redraw the icons from src-tauri/icons/logo.svg
```

| Path | What it does |
|---|---|
| `web/core/` | The Air5 protocol and device state |
| `web/ui/` | The panel and the notch island |
| `src-tauri/` | The app shell: windows, menu bar icon, login item |
| `native/mac/Bridge.swift` | The Bluetooth helper |

Set `SOUNDPEATS_DEBUG=1` to log Bluetooth details.

## Credits

- Protocol references: [OpenPeats](https://github.com/Wasabules/OpenPeats),
  [peats](https://github.com/hamidriaz1998/peats) and
  [budsctl](https://github.com/hammad-iftikhar/budsctl).

## License

[MIT](../LICENSE)

Unofficial, and not affiliated with or endorsed by SOUNDPEATS. "SOUNDPEATS" is
their trademark.
