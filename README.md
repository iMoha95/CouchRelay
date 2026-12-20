# CouchRelay 4×

[**الشرح بالعربي**](docs/AR.md) · [Download v0.2.0](https://github.com/iMoha95/CouchRelay/releases/tag/v0.2.0) · [How it works & build instructions](docs/DEVELOPMENT.md)

A small Android TV app for people whose large files play smoothly on a computer but keep buffering on the TV. CouchRelay asks for up to **four parts of the same file at once** and feeds them to the player in order. After setup, the PC can be off.

> **Experimental release.** Four connections do not guarantee four times the speed. This can help when a single download is slow. It cannot fix an unsupported codec, a failing source or a TV that stops background apps. No media, accounts, subscriptions or preset sources are included.

## Before you start

- Android TV or Google TV with Android 8+ and a compatible Stremio client such as Origin.
- A working AIOStreams add-on configured with your own TorBox access. Check that the original source works first. Use media you are authorized to play.
- Sign in to the same Stremio account on the devices you use for setup. Never paste a Stremio password or a TorBox API key into CouchRelay.

## Quick start

**Already linked on this TV?** Update the APK in place and open it. If it says **Linked**, go straight to step 4.

1. **Install on TV.** Enter **1171402** in Downloader or [download the APK](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-0.2.0.apk) and open CouchRelay.
2. **Add CouchRelay to Stremio once per account.** Skip this if **CouchRelay 4x** is already under *Installed*. Otherwise open Stremio Desktop, run the [Windows setup](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-Setup-Windows-x64.exe) or [Mac/Linux setup](docs/SETUP.md), press Enter and confirm **Install** in Stremio. Keep the match code handy.
3. **Link the TV.** Choose **Find add-on**. Open a movie or episode in Stremio on that TV and wait for the sources. Go back to CouchRelay from Home. Compare the eight characters with the setup window or another linked TV. Only if they match, press **Code matches**. Paste your AIOStreams add-on link in **A** and press **Verify & save**. Leave **B** blank unless you have a second source.
4. **Play.** Reopen the title and select **4× A** or **4× B**. If the old list was cached, try another title first. You can close setup and turn off your computer.

**Where is my AIOStreams link?** Stremio → Add-ons → Installed → AIOStreams → Share add-on → Copy. Use a trusted TV keyboard or phone remote that supports pasting. Treat this link like a password. Do not post it in issues, chats or screenshots.

**After restarting the TV**, open CouchRelay once before opening your player. The app does not change startup or power settings.

### If you get stuck

| What you see | What to do |
|---|---|
| Stremio did not open on the computer | While setup is open, copy its full local URL into **Add add-on** on that same computer. |
| No match code | Check the account, reopen the player and try a different IMDb movie within five minutes. [Manual setup](docs/SETUP.md#manual-setup) works without discovery. |
| Code differs | Cancel. Compare with the add-on installed in your account. Do not replace a working add-on. |
| No 4× results | Verify A first, try a new title and check that the TV still shows **Linked**. Only eligible TorBox links appear. |
| Playback stops | Reopen CouchRelay and reselect the source. Check your TV's per-app background settings. The original AIOStreams result is still available. |

[Setup and removal](docs/SETUP.md) · [The experiments and design decisions](docs/DEVELOPMENT.md) · [Privacy and security](SECURITY.md) · [Contributing](CONTRIBUTING.md)

Independent project. Not affiliated with Stremio, Origin, AIOStreams or TorBox.

[MIT License](LICENSE) · Copyright © 2026 iMoha95
