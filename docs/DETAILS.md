# TiVì Launcher in detail

Everything the launcher does, how to build it, and what it sends where. The [README](../README.md) (in Italian) is the short
version. Based on [Luma TV](https://github.com/0xProbabillity/luma-tv) by [@0xProbabillity](https://x.com/0xProbabillity) (MIT).

## What it does

TiVì Launcher works on its own: it needs no smart home, account or other app. Everything below except the scene block
works on any Android TV.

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
- **One look with TiVì.** The same seven colour themes, top bar and focus as the TiVì app (Settings → Appearance), and
  the same Settings page: categories on the left, their rows on the right. The default
  wallpaper, *TiVì*, is the theme's own background.
- **Works with the TiVì app.** With TiVì on the same TV, the theme is one for both, Home can show your favourite
  channels with what is on now (it needs TiVì's next beta, newer than 0.8b3; OK goes straight to the channel), and the launcher's settings follow you to the other
  TVs at home through the network share already set up in TiVì. The share's address and password stay in TiVì.
- **Screensaver.** After a few minutes on Home: the time, the weather and the latest films and series from TiVì, or the
  launcher's own photographs. Chosen as the TV's screensaver, it shows in every app. Where the TV's settings don't
  offer it: `adb shell settings put secure screensaver_components com.iptvapp.launcher/dev.luma.tv.SaverDream`.
- **Light by day, dark at night.** The *Rose Gold* wallpaper is pale rose silk from sunrise to sunset and
  plum silk lit like a sunset after dark (*Silver* does the same in silver and graphite), and the whole interface
  turns light or dark with it. Sunrise and sunset are worked out
  for your TV's time zone, with no location permission and no network.
- **Living wallpapers.** Nine more, from rose and silver silk and a Norwegian fjord at dusk to the Milky Way. On the
  fjord, clouds drift and the water moves very slowly, with real depth: the sky and the mountains travel at
  different speeds as you move. Everything pauses while an app is open.
- **Christmas mode.** One switch in Settings dresses Home for the holidays: a holiday wallpaper, soft snow
  falling behind the interface (on indoor pictures, only outside the window), a dusting of snow on your app cards
  and scene buttons, and a line under the greeting that follows the season. Ten holiday pictures, from an alpine
  chalet and the Northern Lights to Paris and New York in the snow; *Automatic* picks one whose subject your Home
  layout leaves in view, a new one each day. The snow and fireworks are drawn into the wallpaper's own surface,
  so the interface does not redraw while they move.
  - From November 15: a countdown to Christmas, then *Christmas Eve* and *Merry Christmas*.
  - After Christmas: a countdown to the New Year, and Automatic turns from trees and markets to winter scenes.
  - New Year's Eve from 6 pm and New Year's Day: quiet fireworks in the sky (busiest at midnight, when the line
    turns to *Happy New Year* by itself).
  - Where Christmas is on January 7 (Russia, Serbia, Georgia and others, by time zone), Home counts down to the
    New Year and wishes a merry Christmas on the 7th.
  - Settings → *Celebrate* chooses what Home waits for: *Christmas on December 25*, *Christmas on January 7*, or
    just the *New Year*, with no Christmas greetings. *Automatic* follows the time zone. The countdown changes at
    once; the pictures stay the same.
  - After January 7 the mode rests and your own wallpaper returns ("See you next winter"); it comes back by
    itself on November 15. Settings → *Ends* → *When I turn it off* keeps it all year.
  - `adb shell am start -n com.iptvapp.launcher/dev.luma.tv.MainActivity --es luma.date 2026-12-31T23:59` previews any day (`now`
    ends it).
- **Your phone is the remote.** Settings → *Phone remote* shows a small code on Home; scan it with any phone and
  the remote opens in its browser, with no app to install and no account. A *Touchpad* moves a pointer in any app
  (tap to click, two fingers to scroll; the pad shows both fingers), a *D-pad* moves the focus with OK in the
  middle, and *Air Mouse* moves the pointer as you point the phone at the TV (*Center* brings it back). Type on the
  phone and the text appears in the TV's text field; volume, playback, power and your favourite apps are one tap
  away.
  - The pointer and typing need *TiVì Launcher Phone Remote* turned on once in the TV's Accessibility settings; volume,
    playback, power and apps work without it.
  - Before Android 13, apps can't press arrow keys in other apps. On those TVs *Arrows and OK* uses the TV's own
    USB debugging (the TV asks once whether to allow TiVì Launcher) so the D-pad and scrolling work everywhere, YouTube
    included.
  - Air Mouse needs the phone's motion sensors, which browsers show only to secure pages: the TV makes its own
    certificate, and the phone asks once whether to trust it.
- **Home layouts.** Settings → *Home layout*: everything, six or three favourites (with the scene buttons, if you
  have House Control TV), or just your apps over the wallpaper.
- **Feels like a TV, not a phone.** Springy focus, cards that tilt toward the direction you move, a pill that
  slides along the tab bar, and soft, quiet navigation sounds. *Fluid motion* and *Navigation sounds* turn off
  in Settings, and Android's own animation settings are respected.
- **Your smart home, if you have one.** The scene block appears only when
  [House Control TV](https://github.com/0xProbabillity/house-control-tv) is installed: Home then also shows five
  round scene buttons and a live 3D model of your home floating on the wallpaper, and a scene can open an app as
  the lights go down (*Movie* starts Netflix). Without it, Home is just your greeting and favourites over the wallpaper, and TiVì Launcher picks House
  Control up as soon as you install it.
- **Updates itself.** TiVì Launcher checks this repository's Releases every few hours (one small request, and none at all
  when *Automatic updates* is off). A new version downloads in the background, is checked against the checksum
  GitHub publishes and must carry the same signature as the TiVì Launcher on your TV. Then, in Settings → *Updates*:
  - *Automatic* installs it while the TV sleeps or an app is open, and Home shows *What's new* afterwards.
  - *Notify only* puts a small *Update available* button in Home's corner; one press shows what's new and installs.
  - *Off* never looks by itself; *Check for updates* still works.
  - *Install without asking* uses the TV's USB debugging (the TV asks once) so updates install with no prompt in a
    few seconds, and Android keeps the previous version: *Earlier versions* goes back to it, with your settings as
    they were, and TiVì Launcher won't install the version you left by itself again. Without it, Android TV 12 and newer
    update TiVì Launcher silently too; older TVs show their own *Install* dialog, after you allow TiVì Launcher once in *Unknown
    sources*.
  - Updates come only from Releases signed with the project's key: a TiVì Launcher you built yourself says so and keeps
    running as it is.
- **Report a problem.** TiVì Launcher keeps a short journal of what it did and what went wrong, and a note of every crash.
  Settings → *Report a problem* shows a code: scan it, say what happened, then download or copy the report, or open
  an issue here with it attached. The report leaves out your name, places, keys, home-network addresses and anything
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

Download `tivi-launcher.apk` from [Releases](../../../releases) and install it (from 2.8 on, TiVì Launcher then keeps itself up to
date), or build and install it yourself:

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

- **Greeting.** Home says "Hello". Settings → *Your name* makes it "Hello, Alex"; the name stays on the TV. To
  build a different default greeting: `LUMA_GREETING="Hi there" ./luma.sh install`, or put the line in
  `.local/greeting.txt` (ignored by git).
- **Favourites.** Hold OK on an app → *Show on Home*, *Move left* / *right*, *Move to first position* or *Hide from Home*. The first-run order is in `FIRST` in
  `MainActivity.java`.
- **App shelf.** Settings → *App size* fits 6 (Large), 8 (Medium) or 10 (Small) apps in a row on Home, *App rows* →
  *All apps* adds as many rows as it takes, and *App order* → *Most used* puts the apps used most in the last four
  weeks first. Most used needs usage access (`./luma.sh widgets` allows it); without it Home keeps your order.
- **Home widgets.** Settings → *Home widgets*: OK turns a widget on or off, hold OK to move it. Small pages next
  to the list show how Home will look. Settings → *Temperature* picks Celsius or Fahrenheit (automatic: by time
  zone). Up Next and Now Playing ask for access the first time; `./luma.sh widgets` allows both, and usage access
  for recent apps, from the computer in one go.
- **Device recognition.** [`Devices.java`](../src/dev/luma/tv/Devices.java) maps the name and vendor a device announces
  over HDMI-CEC to a friendly name, glyph and colour; [`tools/DevicesTest.java`](../tools/DevicesTest.java) checks it
  without a TV. `adb shell am start -n com.iptvapp.launcher/dev.luma.tv.MainActivity --es luma.inputs demo` shows made-up consoles on
  a TV's ports to preview the look (`off` ends it).
- **Scene apps.** With House Control TV installed, Settings → *Scene apps* chooses the app each scene opens, or
  none.
- **Forks.** The author and links shown in Settings → *About* are in [`res/raw/about.txt`](../res/raw/about.txt).

## Privacy

TiVì Launcher has no analytics, advertising ID or account. The list of apps, your favourites,
your name and settings stay on the TV.

Phone remote is off until you turn it on. Then TiVì Launcher runs a small web server on the TV (port 8642) for phones on
your Wi-Fi; it answers only a phone that scanned the code, whose secret is in the link, and *New code* disconnects
every phone. Nothing goes through the internet. Its accessibility service, *TiVì Launcher Phone Remote*, is off until you
allow it: it moves the pointer, taps where you tap, types into the text field you select and presses Back and
Home, and it reads only the text field in focus, only while a phone is connected. *Arrows and OK* (before
Android 13) connects to the TV's own debugging port on `127.0.0.1` with a key kept in TiVì Launcher's private storage, only
while a phone is connected and for a minute after. Turning off USB debugging or Phone remote ends all of it.

Updates: every six hours TiVì Launcher asks GitHub's API for this repository's list of releases (a conditional request that
sends nothing about you or the TV beyond what any web request does), and downloads the APK of a newer release from
GitHub. *Automatic updates → Off* stops these requests. *Install without asking* uses the same local debugging
connection as *Arrows and OK*, only to copy the checked APK to the TV's shell folder and install it.

Voice uses the microphone only while TiVì Launcher is listening, after you press the remote's mic button or choose *Try voice*.
Your words are recognized by the TV's own speech service (Google's, on Android TV) or by your phone, and TiVì Launcher keeps
nothing. While *Mic button* is set to TiVì Launcher, the accessibility service closes Google Assistant's voice window as the
mic button opens it, and TiVì Launcher listens instead. *Mic button → Google Assistant* gives the button back. A YouTube command
sends only the channel's name or the words to look for to YouTube's search, and reads that channel's public list of
uploads. Then the YouTube app opens the video.
*Claude* (off until you add a key) sends words TiVì Launcher's own phrases don't cover to Anthropic's API, with your own API key,
together with the names of the apps on the TV, and gets back one of the same commands. Keys are added in Settings or on
the phone remote's Claude page; they stay in TiVì Launcher's storage on the TV, and phones only ever see their last four
characters. TiVì Launcher counts what each key spends from the token counts in Anthropic's replies; your Anthropic console has
the exact bill. Day and night come from the TV's clock and time zone, not its location. It goes online for these things only: House Control TV on the TV itself (`127.0.0.1`), for the
3D preview, and only when House Control is installed (that web view refuses every other address); the weather,
from [Open-Meteo](https://open-meteo.com) (no account or key; the request carries only the rounded coordinates of
the city); the city itself, which TiVì Launcher asks [GeoJS](https://www.geojs.io) (or [ipwho.is](https://ipwho.is) if it
does not answer) for at most twice a day, like any weather website, from the TV's internet address and with no
location permission. A guess whose time zone does not keep the TV's time, as behind a VPN, is ignored for your
time zone's main city. Settings → *Weather location* pins a city instead, and then no lookup is made; its search
sends what you type to Open-Meteo. And the poster pictures that your apps link in their Continue
watching list. Up Next reads that list on the TV. Now Playing needs notification access only because Android hands
media controls to notification listeners; TiVì Launcher reads no notifications. The scene
buttons talk to House Control over Android's Binder, and House Control only answers a TiVì Launcher signed with the key it
trusts. TiVì Launcher never sees a password or token.

*Report a problem* sends nothing by itself. While its code is on screen, and for a quarter of an hour at most, the
TV serves the report to the phone that scanned it (a one-time key in the code, on its own port, 8660); closing the
screen stops it. The report holds the TV model, Android and TiVì Launcher versions, TiVì Launcher's switches (never text you typed),
its journal and recent crashes, with names, addresses and keys removed. `adb shell dumpsys activity
com.iptvapp.launcher/dev.luma.tv.MainActivity report` prints the same report on a computer.

## How it is built

Plain Java and Android views, no third-party libraries, compiled by `build.sh` with `aapt2`, `javac` and `d8`.
The sounds are synthesised by [`tools/generate_sounds.py`](../tools/generate_sounds.py). Motion is native property
animation tuned for small TV chips: on a 2 GB TV stick, moving around Home keeps a steady frame rate.

### Wallpapers

- **Fjord**: an original image made with an AI image generator for this project, split into a sky and a terrain
  layer for the depth effect. **Dusk** is the same view in a darker evening grade.
- **Milky Way**, **Calm Sea** and **Dawn**: views of the CC0 panoramas
  [Rogland Clear Night](https://polyhaven.com/a/rogland_clear_night),
  [Kloppenheim 06 (Pure Sky)](https://polyhaven.com/a/kloppenheim_06_puresky) and
  [Kiara 1 Dawn](https://polyhaven.com/a/kiara_1_dawn) from [Poly Haven](https://polyhaven.com), reprojected by
  [`artwork/reproject.py`](../artwork/reproject.py).
- **Silver**: the same drape rendered twice in Blender, pale and graphite, by
  [`artwork/silver_silk.py`](../artwork/silver_silk.py); [`artwork/silver_assets.py`](../artwork/silver_assets.py) makes
  the wallpapers and the day/night thumbnail. [`tools/zones.py`](../tools/zones.py) writes the time-zone table used
  for sunrise and sunset (from the public-domain `zone.tab`).
- **Silk**: rendered in Blender by [`artwork/silk.py`](../artwork/silk.py).
- **Graphite**: plain dark, for when you want nothing at all.
- **Holiday pictures** (Christmas mode): original images made with an AI image generator for this project, each
  composed around Home's layout (a quiet upper left for the greeting, a calm band under the apps). The prompts
  are in [`artwork/holiday-prompts.txt`](../artwork/holiday-prompts.txt); the window areas where snow may fall are
  in `HOLIDAYS` in `MainActivity.java`.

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
