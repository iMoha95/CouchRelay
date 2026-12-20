# Privacy and security

The APK and desktop setup have no preloaded accounts, provider configurations or analytics. No developer-controlled relay server is involved in playback.

- Only install releases you trust. Verify the files against the release checksums. The TV APK uses a project signing key. Desktop helpers are not publisher-signed.
- The desktop helper binds only to 127.0.0.1. Stremio may sync the local add-on address to every device on your account. Keep that address private. The helper only serves metadata.
- The TV stores private provider links encrypted with a key in Android Keystore. The local route identifier is stored separately in app preferences. Links can contain account secrets. Use a trusted keyboard, clear clipboard history and avoid sharing screenshots.
- Discovery is opt-in and lasts up to five minutes. The request does not prove which local app sent it. Compare the code with your own setup or existing add-on before accepting. Cancel if in doubt. Local apps can access loopback and anonymous status counters. Treat devices that run untrusted apps as unsafe.
- AIOStreams sees the requests made to it, including title identifiers. TorBox and supported redirect hosts receive normal requests over HTTPS. The optional speed test contacts a public CDN. These services have their own policies. Use only trusted providers. No private network port forwarding is required.
- Forget removes local saved settings. Remove the add-on from Stremio separately if appropriate. If a provider link leaks, rotate the corresponding credentials with the provider.

Never include real URLs, credentials, logs containing tokens, or configuration exports in a public issue. Use a private vulnerability report if available. Otherwise open a short request for a private contact without details.
