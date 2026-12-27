# Install TiVì Launcher

How to put TiVì Launcher on an Android TV or Google TV and make it the home screen. Written so that a person can follow it
step by step, and so that an AI agent with a terminal (Claude Code, Codex and the like) can do it for them.

**For agents:** run every command from the computer, not on the TV. Use the TV address the person gave you
(`192.168.1.50:5555` below is an example). Stop and ask the person when a step says so. Never switch off a package
that is not in the table in step 5.

## What you need

- A TV or box with Android TV or Google TV, Android 8.0 or newer. Fire TV, Samsung (Tizen), LG (webOS) and Roku are
  not Android TV: TiVì Launcher does not run there.
- A computer (macOS, Windows or Linux) on the same network as the TV.
- ADB, from Google's platform tools (step 2).

## 1. Turn on debugging on the TV (the person does this, with the remote)

1. Settings → Device Preferences → About (Google TV: Settings → System → About).
2. Press OK on *Android TV OS build* seven times, until the TV says you are a developer.
3. Back one level → *Developer options* → turn on *USB debugging*. It also allows connections over Wi-Fi.
   Some newer Google TV models have *Wireless debugging* instead: see the note in step 3.
4. Find the TV's IP address: Settings → Network & Internet → the Wi-Fi network.

## 2. Install ADB on the computer

```bash
brew install --cask android-platform-tools   # macOS (Homebrew)
winget install Google.PlatformTools          # Windows
sudo apt install adb                         # Debian, Ubuntu
```

Check: `adb version` prints a version.

## 3. Connect to the TV

```bash
adb connect 192.168.1.50:5555
adb devices
```

The first time, the TV asks *Allow USB debugging?*. **Agents: stop here and ask the person to tick
*Always allow from this computer* and choose *Allow*.** Then run `adb devices` again.

Check: the TV's address is listed with the state `device`. `unauthorized` means the prompt is still waiting on the
TV. `offline` or `failed to connect`: check the address, that both are on the same network, and that USB debugging is
on, then `adb disconnect` and connect again.

*Wireless debugging* (newer Google TV): on the TV choose *Pair device with pairing code*, run
`adb pair <address:port> <code>` with what it shows, then `adb connect` with the address on the main
*Wireless debugging* screen.

With more than one device connected, add `-s 192.168.1.50:5555` after `adb` in every command below.

## 4. Install TiVì Launcher

```bash
curl -L -o tivi-launcher.apk https://github.com/mantovanellimatteo/tivi-launcher/releases/latest/download/tivi-launcher.apk
adb install -r tivi-launcher.apk
```

Check: the install prints `Success`, and `adb shell pm list packages com.iptvapp.launcher` prints `package:com.iptvapp.launcher`.

- `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: a TiVì Launcher signed with another key is installed (one built from source). **Agents:
  ask before you run** `adb uninstall com.iptvapp.launcher` (its settings are lost), then install again.
- The install stalls or drops on weak Wi-Fi: `adb push tivi-launcher.apk /data/local/tmp/tivi-launcher.apk`, then
  `adb shell pm install -r /data/local/tmp/tivi-launcher.apk`.

## 5. Make TiVì Launcher the home screen

```bash
adb shell cmd package set-home-activity --user 0 com.iptvapp.launcher/dev.luma.tv.MainActivity
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Check: the last line of the second command is `com.iptvapp.launcher/dev.luma.tv.MainActivity`. Then the person presses Home on the
remote and sees TiVì Launcher. Done.

If the last line names another app, the TV puts its own launcher first. Look up that app's package (the part before
`/`) in this table, switch it off, run the two commands above again, and repeat (at most four times):

| Package | What it is |
| --- | --- |
| `com.google.android.apps.tv.launcherx` | Google TV's home screen |
| `com.google.android.tvlauncher` | The Android TV home screen (most sticks and boxes) |
| `com.google.android.leanbacklauncher` | The older Android TV home screen |
| `com.google.android.tungsten.setupwraith` | Google TV's setup screen, which takes Home over once the launcher is off |

```bash
adb shell pm disable-user --user 0 <package>
```

`disable-user` keeps the app installed with all its data; step 8 switches it back on. **Agents: tell the person which
package you switched off. If the last line names an app that is not in the table, stop and ask; do not switch it off.**

Same thing in one command, from a clone of this repo (macOS, Linux, or WSL / Git Bash on Windows), which also
remembers what it switched off: `./luma.sh home`.

## 6. Allow the Home widgets (optional)

Up Next (what you were watching) and Now Playing (music on the TV) ask for access the first time; this allows them
from the computer:

```bash
adb shell pm grant com.iptvapp.launcher android.permission.READ_TV_LISTINGS
adb shell cmd notification allow_listener com.iptvapp.launcher/dev.luma.tv.MediaListener
adb shell appops set com.iptvapp.launcher GET_USAGE_STATS allow
```

## 7. Updates

Nothing to do. TiVì Launcher 2.8 and newer checks this repository's Releases every few hours, checks each download against
GitHub's checksum and the project's signature, and installs it (Settings → *Updates*). Leaving USB debugging on lets
*Install without asking* update in seconds and keep the previous version to go back to.

## 8. Undo

Switch the TV's launcher back on **before** removing TiVì Launcher, or the TV is left without a home screen:

```bash
adb shell pm enable <package you switched off in step 5>
adb uninstall com.iptvapp.launcher
```

`./luma.sh restore` does the first line for you if you used the script. If no launcher was switched off, TiVì Launcher's own
Settings → *Home screen* → *Return to the TV's home screen* gives Home back and keeps TiVì Launcher installed.

## Report for the person (agents)

When done, tell the person: the TV model and Android version (`adb shell getprop ro.product.model`,
`adb shell getprop ro.build.version.release`), the TiVì Launcher version installed
(`adb shell dumpsys package com.iptvapp.launcher | grep versionName`), what Home opens now, and which packages you switched
off with the exact command that switches them back on.
