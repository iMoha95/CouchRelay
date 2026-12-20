# Setup details

[Quick start](../README.md) · [العربية](AR.md)

## First account

Check **Stremio → Add-ons → Installed** first. If CouchRelay 4x is there, do not run setup again. Each run creates a new address and installing it can affect other TVs on the account.

The helper serves only an add-on description on this computer for up to 15 minutes. It never needs the TV IP, ADB, a provider link or your credentials. Use Stremio **Desktop** on the same computer. Press Enter once to start and confirm Install in Stremio. If the automatic prompt fails, copy the printed address into the desktop add-on URL box. Keep the window open until installation completes.

- **Windows x64** — open [CouchRelay Setup](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-Setup-Windows-x64.exe).
- **Mac** — download [Apple silicon](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-Setup-Mac-AppleSilicon) or [Intel](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-Setup-Mac-Intel).
- **Linux** — download [x64](https://github.com/iMoha95/CouchRelay/releases/download/v0.2.0/CouchRelay-Setup-Linux-x64).

The desktop builds are unsigned and the Mac builds aren't notarized. Check SHA256SUMS in the release. If your system blocks a binary, use the [source build](DEVELOPMENT.md#build) on a trusted computer. Do not turn off OS protection. On Mac or Linux, open a terminal in the download folder and run the following, replacing the name with your downloaded file.

```sh
chmod +x CouchRelay-Setup-Mac-AppleSilicon
./CouchRelay-Setup-Mac-AppleSilicon
```

## Another TV on the same account

Use **Find add-on** and open a fresh IMDb title in the TV player. Wait for the sources, then reopen CouchRelay within five minutes. Compare the eight characters with the linked TV or the first eight hex characters of the long ID immediately after the port in the installed CouchRelay link. The code is a visual check. It cannot log in or transfer your providers.

CouchRelay cannot import other apps' private data. The link for AIOStreams must be supplied once per TV. Only use your own trusted provider links and a trusted keyboard. If your remote cannot paste into protected fields, use a physical keyboard or another trusted input method.

## Manual setup

If discovery times out, choose **Paste links manually**. In Stremio's installed add-ons, use **Share add-on → Copy** for each entry.

1. CouchRelay 4x goes in the first field. Its shape is `http://127.0.0.1:17641/<32 lowercase hex characters>/manifest.json`.
2. AIOStreams goes in A. Use the full HTTPS manifest link ending in `/manifest.json`.
3. B is optional. If you have two different AIOStreams configurations, keep their order consistent across TVs.

Select **Verify & save**. A failed check saves neither source. After success, re-enter the title and pick a **4×** result. Try a different title if the player cached the earlier empty response.

## Routine use and removal

- Update the APK in place. A build signed with a different key cannot update the installed release.
- After a reboot, open CouchRelay, then your player. If the OS stops it, reopen it. No persistent system exception is installed.
- **Stop** stops the service. **Forget** clears the saved configuration on this TV and stops it. To change sources, forget and link again. Uninstalling the APK does not remove the account entry.
- Remove the Stremio add-on only if you want it removed for the whole account. Other devices may list it without a running local server. They can still use their original source.
- **Speed test** transfers about 80 MiB from a public test file. The test can fail if the sample host is unavailable. Avoid running it during playback.
