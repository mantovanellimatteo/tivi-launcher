# TiVì Launcher in detail

Everything the launcher does, how to build it, and what it sends where. The [README](../README.md) (in Italian) is the short
version. Based on [Luma TV](https://github.com/0xProbabillity/luma-tv) by [@0xProbabillity](https://x.com/0xProbabillity) (MIT).

## What it does

TiVì Launcher works on its own: it needs no smart home, account or other app. Everything below works on any
Android TV.

- **A quiet Home.** A greeting with today's date, your favourite apps as large cards, and nothing you did not put
  there. Moving to an app shows its name and a line about it; hold OK on any app to show it on Home, move it or
  hide it.
- **Home widgets, page by page.** Above your apps, Home can show *Up Next* (the shows and videos you were
  watching, from the Continue watching list that YouTube, Netflix and other apps share with Android TV: OK
  resumes where you stopped), *Weather* (now, the next hours or the coming days, for the city your TV is in or any city you pick), *Now Playing* (music playing on
  the TV, with play, pause and skip), *Inputs* (on a TV: its HDMI ports and live TV; a PlayStation, Xbox, Nintendo
  Switch, Apple TV, Chromecast, Fire TV, soundbar and more are recognised over HDMI-CEC and shown under their own
  name and colour; OK switches to it and Home comes back) and *Control* (Wi-Fi, picture and sound,
  accessories, settings). Left and Right turn the pages; your apps stay underneath.
- **Every app, one tab away.** *Apps* lists everything installed on the TV, hidden apps included.
- **One look with TiVì.** The same five themes (three of them light, dark or by the sun), top bar and focus as the TiVì app (Settings → Appearance), and
  the same Settings page: categories on the left, their rows on the right. The
  background is the theme's own.
- **Works with the TiVì app.** With TiVì on the same TV, the theme is one for both, Home can show your favourite
  channels with what is on now (it needs TiVì's beta 0.8b4 or newer; OK goes straight to the channel), and the launcher's settings follow you to the other
  TVs at home through the sharing already set up in TiVì: a network share or, from beta 0.8b5, Google Drive.
  Addresses, passwords and accounts stay in TiVì.
- **Your house, with Home Assistant.** Settings → Home → *Home Assistant* finds it on your network and shows a code: scan
  it with a phone, sign in there, and choose what the *House* widget shows. Lights, switches and fans toggle, blinds open,
  close and stop, scenes, scripts and buttons run; sensors, contacts, climate, locks and the alarm are only shown. 4, 6 or 8
  tiles fit on a page, and a camera takes two: a new picture every 10 seconds, about one a second in full screen (pictures,
  not video). *Cinema scene* in the same menu puts a round button beside Settings on Home, which starts the scene or
  script this TV keeps for films.
- **Screensaver.** After a few minutes on Home: the time, the weather and the latest films and series from TiVì, or,
  without TiVì, over the theme's background. Chosen as the TV's screensaver, it shows in every app. Where the TV's settings don't
  offer it: `adb shell settings put secure screensaver_components com.iptvapp.launcher/dev.luma.tv.SaverDream`.
- **Two Home layouts.** Settings → Home → *Home layout*: *Full Home*, with the widgets above your apps, or *Apps only*.
- **Feels like a TV, not a phone.** Springy focus, cards that tilt toward the direction you move, a pill that
  slides along the tab bar, and soft, quiet navigation sounds. *Fluid motion* (Appearance) and *Navigation sounds*
  (System) turn off in Settings, and Android's own animation settings are respected.
- **Updates itself.** TiVì Launcher checks this repository's Releases every few hours (one small request, and none at all
  when *Automatic updates* is off). A new version downloads in the background, is checked against the checksum
  GitHub publishes and must carry the same signature as the TiVì Launcher on your TV. Then, in Settings → *Updates*:
  - *Automatic* installs it while the TV sleeps or an app is open, and Home shows *What's new* afterwards.
  - *Notify only* puts a round button with an arrow beside Settings on Home; one press shows what's new and installs.
  - *Off* never looks by itself; *Check for updates* still works.
  - Android TV 12 and newer install the update silently; older TVs show their own *Install* dialog, after you allow
    TiVì Launcher once in *Unknown sources*.
  - Updates come only from Releases signed with the project's key: a TiVì Launcher you built yourself says so and keeps
    running as it is.
- **Report a problem.** TiVì Launcher keeps a short journal of what it did and what went wrong, and a note of every crash.
  Settings → *Report a problem* shows a code: scan it, say what happened, then download or copy the report, or open
  an issue here with it attached. The report leaves out places, home-network addresses and anything
  else you typed into TiVì Launcher.
- **Easy to leave.** Settings → *Home screen* hands Home back to your TV's own launcher, and
  `./luma.sh restore` undoes everything the installer changed.

## Requirements

| | You need |
| --- | --- |
| TV | Android TV or Google TV, Android 8.0 or newer, with **USB / network debugging** turned on (Settings → Device Preferences → About: press *Build* 7 times, then Developer options) |
| Computer | macOS or Linux with [ADB](https://developer.android.com/tools/releases/platform-tools) (`brew install --cask android-platform-tools`) |
| To build it | JDK 17, Android SDK build-tools 36.0.0 and platform `android-34`, Python 3. No Gradle |

## Install

New to ADB, or want an AI agent to do it? [INSTALL.md](../INSTALL.md) walks through every step, from turning on
debugging on the TV to undoing it all.

Put the computer and the TV on the same network, then connect once (the TV asks you to allow it):

```bash
adb connect 192.168.1.50:5555   # your TV's address: Settings → Network
```

Download `tivi-launcher.apk` from [Releases](../../../releases) and install it (TiVì Launcher then keeps itself up to date), or build and install it yourself:

```bash
git clone https://github.com/mantovanellimatteo/tivi-launcher.git && cd tivi-launcher
./luma.sh install
```

`./luma.sh build` only builds (`dist/tivi-launcher.apk`). With several devices connected, choose one:
`./luma.sh -s 192.168.1.50:5555 install`, or set `LUMA_DEVICE`. `./luma.sh status` shows the TV, the installed
version and which app opens at Home.

The build looks for the Android SDK in `$ANDROID_SDK_ROOT` (default: Homebrew's `android-commandlinetools`) and
for JDK 17 in `$LUMA_JDK`. It creates a signing key in `.signing/` the first time; keep it, or Android will refuse
to update TiVì Launcher with a build signed by another key (`LUMA_KEYSTORE` chooses a different one). The APK in Releases is
signed with the project's release key, so switching between it and your own build means uninstalling first.

## Make TiVì Launcher your home screen

The first time it opens, TiVì Launcher asks to be the home app (Android 10 or newer; before that it opens the TV's list
of home apps). It asks once: later, Settings → Home → *Home screen* does the same. Where the TV doesn't offer it, use the
computer:

```bash
./luma.sh home
```

Android lets the user choose a home app, but many TVs (Google TV, and the Android TV firmware
of many manufacturers) always put their own launcher first. `luma.sh home` makes TiVì Launcher the default; when the TV still
prefers its launcher, it switches that launcher off (with `pm disable-user`, which keeps it installed with all
its data). It only ever touches the stock launchers it knows: Google TV's, the Android TV launcher, the
Leanback launcher, and Google TV's setup "recovery" screen, which would otherwise take Home over. It never
wakes a TV that is asleep.

To go back to your TV's own home screen:

```bash
./luma.sh restore
```

It switches back on exactly what `home` switched off (it remembers per TV, in `.local/`) and makes the original
launcher the default again. TiVì Launcher stays installed; `adb uninstall com.iptvapp.launcher` removes it. On a TV where the
launcher was never switched off, Settings → *Home screen* → *Return to the TV's home screen* does the same from
the couch.

## Make it yours

- **Greeting.** Home says "Hello". To build a different one: `LUMA_GREETING="Hi there" ./luma.sh install`, or put the line
  in `.local/greeting.txt` (ignored by git).
- **Favourites.** Hold OK on an app → *Show on Home*, *Move* (the arrows carry it, OK drops it) or
  *Hide from Home*. Settings → Home → *Rearrange apps* opens them all. The first-run order is in `FIRST` in
  `MainActivity.java`.
- **App shelf.** Settings → *App size* fits 6 (Large), 8 (Medium) or 10 (Small) apps in a row on Home, *App rows* →
  *All apps* adds as many rows as it takes, and *App order* → *Most used* puts the apps used most in the last four
  weeks first. Most used needs usage access (`./luma.sh widgets` allows it); without it Home keeps your order.
- **Home widgets.** Settings → *Home widgets*: OK turns a widget on or off, hold OK to move it. Small pages next
  to the list show how Home will look. Up Next and Now Playing ask for access the first time; `./luma.sh widgets` allows both, and usage access
  for recent apps, from the computer in one go.
- **Device recognition.** [`Devices.java`](../src/dev/luma/tv/Devices.java) maps the name and vendor a device announces
  over HDMI-CEC to a friendly name, glyph and colour; [`tools/DevicesTest.java`](../tools/DevicesTest.java) checks it
  without a TV. `adb shell am start -n com.iptvapp.launcher/dev.luma.tv.MainActivity --es luma.inputs demo` shows made-up consoles on
  a TV's ports to preview the look (`off` ends it).
- **Forks.** The author and links shown in Settings → *About* are in [`res/raw/about.txt`](../res/raw/about.txt).

## Privacy

TiVì Launcher has no analytics, advertising ID or account. The list of apps, your favourites
and settings stay on the TV; with sharing set up in TiVì, TiVì also keeps the settings on
your network share or in your Google Drive, encrypted.

With Home Assistant linked, the TV talks straight to it. You sign in on Home Assistant's own page on your phone, so the TV
never sees the password; it keeps a permission of its own, which *Unlink this TV* or your Home Assistant profile takes back.
What to show follows you to the other TVs through TiVì's sharing; the permission, the address and the cinema scene don't.
The connection is open only while the House widget is in use.

Updates: every six hours TiVì Launcher asks GitHub's API for this repository's list of releases (a conditional request that
sends nothing about you or the TV beyond what any web request does), and downloads the APK of a newer release from
GitHub. *Automatic updates → Off* stops these requests.

It goes online for these things only, besides updates: the weather,
from [Open-Meteo](https://open-meteo.com) (no account or key; the request carries only the rounded coordinates of
the city); the city itself, which TiVì Launcher asks [GeoJS](https://www.geojs.io) (or [ipwho.is](https://ipwho.is) if it
does not answer) for at most twice a day, like any weather website, from the TV's internet address and with no
location permission. A guess whose time zone does not keep the TV's time, as behind a VPN, is ignored for your
time zone's main city. Settings → *Weather location* pins a city instead, and then no lookup is made; its search
sends what you type to Open-Meteo. And the poster pictures that your apps link in their Continue
watching list. Up Next reads that list on the TV. Now Playing needs notification access only because Android hands
media controls to notification listeners; TiVì Launcher reads no notifications. TiVì Launcher never
sees a password.

*Report a problem* sends nothing by itself. While its code is on screen, and for a quarter of an hour at most, the
TV serves the report to the phone that scanned it (a one-time key in the code, on its own port, 8660); closing the
screen stops it. The report holds the TV model, Android and TiVì Launcher versions, TiVì Launcher's switches,
its journal and recent crashes, with addresses removed. `adb shell dumpsys activity
com.iptvapp.launcher/dev.luma.tv.MainActivity report` prints the same report on a computer.

## How it is built

Plain Java and Android views, no third-party libraries, compiled by `build.sh` with `aapt2`, `javac` and `d8`.
The sounds are synthesised by [`tools/generate_sounds.py`](../tools/generate_sounds.py). Motion is native property
animation tuned for small TV chips: on a 2 GB TV stick, moving around Home keeps a steady frame rate.

### Demo pictures

The three stills in the made-up *Up Next* of the demo (`--es luma.demo promo`) are views of the CC0 panoramas
[Rogland Clear Night](https://polyhaven.com/a/rogland_clear_night),
[Kloppenheim 06 (Pure Sky)](https://polyhaven.com/a/kloppenheim_06_puresky) and
[Kiara 1 Dawn](https://polyhaven.com/a/kiara_1_dawn) from [Poly Haven](https://polyhaven.com), reprojected by
[`artwork/reproject.py`](../artwork/reproject.py). [`tools/zones.py`](../tools/zones.py) writes the time-zone table behind
the weather's fallback city (from the public-domain `zone.tab`).

### Releases and updates

TiVì Launcher updates from this repository's Releases, so a release is what reaches every TV: tag it `vX.Y` (or `vX.Y.Z`),
attach the APK as `tivi-launcher.apk`, signed with the release key, and bump `versionCode` in the manifest. Drafts and
pre-releases are ignored, so a pre-release can be tried on your own TV first (`adb install -r`). The release
notes are what the TV shows under *What's new*: Markdown is flattened, and a line starting with `Install:` is left
out. For testing the updater, `LUMA_VERSION=2.9:36 bash build.sh` builds another version, and
`adb shell setprop log.tag.luma.updates http://<computer>:8000` makes the TV read `releases.json` (the GitHub API's
format) and the APKs from that address instead; only the TV's shell can set it.

## Acknowledgements and disclaimer

Inspired by the focus and spacing of Apple's tvOS. App names and icons belong to their owners; TiVì Launcher shows the
icons and banners each installed app provides.
TiVì Launcher is not affiliated with Google, Apple or any TV maker.

## License

[MIT](../LICENSE)
