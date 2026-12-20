# How the relay evolved

[English setup](../README.md) · [الشرح بالعربي](AR.md)

## From a buffering report to a local relay

1. A TV buffered on several high-bitrate files. The same file worked on a phone and on a PC using the TV as an HDMI display. Changing Wi-Fi bands did not settle the issue. That pointed us at the TV's playback path. It did not isolate a single cause.
2. One TV throughput experiment measured about **31 Mbps with one connection and 161 Mbps with four**. Different windows, caches, CDN conditions and hardware can change that result. It motivated a range-request prototype. It is not a benchmark of this release on every TV.
3. The first implementation fetched consecutive ranges in parallel. It needed strict handling of 206, Content-Range, short reads and 416. Early end-to-end checks included a 192 MiB transfer. Successful transfer alone does not prove continuous decoding.
4. The player also issued many short reads. A rolling memory window now recognizes adjacent requests. A test replays a pattern of 147 short reads, then seeks backwards and to the end. Sparse metadata reads avoid starting a full window.
5. A TV's background manager stopped the process during one test. The app runs a visible foreground service while active. It does not edit system settings or guarantee survival after a reboot or memory pressure.
6. Early pairing used an authorized development bridge. Version 0.1.10 supported manual setup on an additional TV. Version 0.2.0 removes the development bridge and the old pairing endpoints. The desktop helper serves just the install manifest. The TV can identify its route during a short user-initiated discovery window. Manual setup remains available.

## Request path

```text
One time   Desktop setup → local manifest → Stremio account add-on list
On TV      Stremio → 127.0.0.1:17641 → configured AIOStreams A and optional B
Playback   Player → temporary local URL → validated TorBox ranges → ordered bytes
```

The same loopback address resolves to the device making the request. Stremio syncs the installed add-on address. The desktop process does not forward requests from the TV. See the [Stremio add-on test guide](https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/testing.md).

- **setup/main.go** generates a random 128-bit route and serves a single manifest for up to 15 minutes. No login or direct modification of Stremio's account data. The user chooses Install in Stremio.
- **src/Main.java** handles remote focus, Arabic and English prompts, route comparison, source entry and service controls.
- **src/RelayService.java** starts the foreground service and stores source URLs with Android Keystore and AES-GCM. The route is separate from the encrypted source list.
- **src/Server.java** binds only to IPv4 loopback. During discovery, the first eligible GET for a manifest or IMDb stream pins a candidate for up to five minutes. A stream probe returns an empty list. The app waits for user confirmation and source validation before persisting a route. A client may cache the empty list, so reopen the title or try a new one. The local status endpoint exposes counters, no source URLs.
- **src/Transfer.java** probes the file, follows restricted HTTPS redirects and requires byte-range responses from compatible TorBox hosts. It verifies range boundaries, size and ETag when available. A four-permit limit covers media fetches. Lookup calls are separate. Workers fill 64 KiB pages in 8 MiB blocks. A moving window can retain up to six blocks plus in-flight requests and runtime overhead. Failed reads can retry from the next undelivered page. The player receives ordered data. No persistent movie cache or transcoding.

## Compatibility

The public build supports one or two AIOStreams manifests, IMDb movie and series IDs and eligible direct HTTPS media. Private-network providers, custom request headers, adaptive playlists, arbitrary redirect services and non-TorBox downloads are outside its scope. Stremio clients must be able to call a loopback add-on. A source that relies on a provider-specific proxy may be absent or fail. Use the original player source in that case.

## Build

Install PowerShell 7.3+, JDK 17 on PATH, Go 1.22+ and the Android SDK. Set ANDROID_HOME to your SDK directory. Install Android platform 35 and build tools 35.0.0. From the repository root run:

```sh
pwsh -NoProfile -File ./check.ps1
pwsh -NoProfile -File ./build.ps1
pwsh -NoProfile -File ./package.ps1
```

The first command verifies a pinned org.json test JAR from Maven Central and runs Java and Go tests. The Android app uses the system JSON API. The second produces a debug APK with a local debug key. The third cross-compiles the helper for Windows x64, Mac Intel, Mac Apple silicon and Linux x64. Outputs live in the ignored out directory. To run only the desktop helper from source, install Go and run `cd setup` then `go run .`. Running the helper prompts you before opening Stremio.

For custom release builds, pass an external single-key keystore via `-Keystore` and provide its password through the CR_PASS environment variable using a private secret store. Never commit keys, credentials or setup URLs. The public workflow only signs debug builds. A debug build cannot update a release installation.

## Verification checklist

- Run check.ps1. It uses generated bytes, loopback HTTP requests and mock manifests. No TorBox credentials are needed.
- On a test TV, check both a new account and an account with an existing add-on. Verify that cancel, a wrong candidate and a failed B do not persist settings. Confirm that the code matches before proceeding.
- Reopen a title and select 4× A. Seek, pause, resume, try B and stop. Compare to the **same** original source under similar conditions. Check whether the service is still running after several minutes.
- Shut down the PC and repeat. After a TV reboot launch CouchRelay once. Test Forget on the test TV only.
- Report the version, TV model, client, connection counts and where playback stopped. Redact identifiers, links and credentials. A green automation run does not certify physical TV compatibility.

The desktop helper includes the Go runtime and standard library. [Go license](GO-LICENSE.txt).
