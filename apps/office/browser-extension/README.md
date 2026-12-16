# Quantum Office browser extension

Lets Quantum Office reach Google Drive with the Google account the person is already
signed in to in Safari or Firefox. One codebase (WebExtension, Manifest V3):

- `src/background.js` -- the background script. It loads `google-drive-ops.js` (from
  `common/src/main/resources`, copied in at packaging, never duplicated in the tree) and
  relays the app's `{id, op, args}` messages to it over `ws://127.0.0.1:47812`. It opens no
  window and has host permissions for `drive.google.com` and `clients6.google.com` only.
- `firefox/manifest.json`, `safari/manifest.json` -- the two manifests; they differ only in
  the background key and Firefox's add-on id.

## Pairing

The app (`ExtensionTransport`) listens on 127.0.0.1 only and refuses any handshake whose
`Origin` is not `moz-extension://` or `safari-web-extension://`, which a web page cannot
claim. The extension greets with `{type: "hello", token, browser}`:

- with the token it was given before, it is let in;
- with none (or a wrong one), while the connect step is on screen (the pairing window), it
  is sent `{type: "confirm", code}`: six digits, which the extension shows on its toolbar
  button's popup (with a `?` badge) and, in Firefox, as a notification. The app shows the
  same code and asks the person whether their browser shows it. Only when they confirm is
  that connection answered `{type: "paired", token}` with a new random token, which the
  extension keeps in `storage.local` and the app in its preferences; the window closes. A
  refused or mismatched code is answered `{type: "rejected"}` and nothing is stored. The
  `Origin` header is the browser's word and any local program can send one, so the code,
  not the origin, is what pairs;
- otherwise it is answered `{type: "rejected"}` and closed. An unpaired extension retries
  every few seconds so the connect step notices it at once.

Settings, Accounts, Google Drive lists the paired browser with a button that unpairs it.

The token cannot ship in the package: the `.xpi` and the appex are signed. Signing out in
the app unpairs (`{type: "unpaired"}`); the browser's own Google session is left alone.

Google checks a request's `Origin` against `X-Origin`. A background's requests carry the
extension's origin, so the script adds a `declarativeNetRequest` session rule that sets
`Origin` to Drive's for requests to the API host from no tab (`tabIds: [-1]`), which only
the extension's own requests match.

## Packaging

- **Firefox**: the common module's build zips the `.xpi` into the app's resources
  (`common/pom.xml`, execution `firefox-extension`), unsigned. Release Firefox installs only
  signed add-ons; until it is signed the connect step guides through `about:debugging`'s
  Load Temporary Add-on, which lasts until Firefox quits. `scripts/sign-firefox-extension.sh`
  signs it for unlisted distribution with `web-ext sign` and AMO credentials from the
  environment. Nothing runs it automatically, and nothing is submitted anywhere by the build.
- **Safari**: `safari/build-appex.sh <App.app> <identity>` builds
  `Contents/PlugIns/QuantumOfficeSafari.appex` (a minimal `NSExtensionRequestHandling`
  principal class; the extension talks to the app over the WebSocket, not native messaging)
  and signs it with its own sandbox entitlements. Sign the app again afterwards **without**
  `--deep`, or the appex is re-signed with the app's entitlements.
- **Chrome and Edge**: not built yet. The same `src/background.js` runs there as an MV3
  service worker with `importScripts('google-drive-ops.js', 'background.js')` as its
  entry, `chrome-extension://` added to the accepted origins, and distribution through the
  Chrome Web Store or an enterprise policy (Chrome does not install a self-hosted `.crx`).

## Not verified

The relay is tested against a local fake of Google (`GoogleDriveJourneyTest`, which runs
the real background script in a page; `ExtensionTransportTest`, a raw WebSocket client).
Real Safari and Firefox against real Google are not exercised by any test: `browser.cookies`,
the `declarativeNetRequest` rule and `ws://` to 127.0.0.1 from the background are what a
first run in each browser has to confirm.
