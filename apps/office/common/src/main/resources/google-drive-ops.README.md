# google-drive-ops.js

Every Google Drive call Quantum Office makes on a signed-in Google web session lives in
`google-drive-ops.js`. It is one plain script (no modules, no imports) that defines
`GoogleDriveOps` on the global object, so the same file runs unchanged in:

- the app's hidden in-app browser (`HiddenBrowserTransport`, the current transport and
  the fallback), which injects it into a Drive page and calls it per request;
- the Quantum Office browser extension's background script (`../../../browser-extension`:
  a Safari web extension in the app bundle, a Firefox `.xpi`), reached from the app over a
  WebSocket on 127.0.0.1 with a pairing token (`ExtensionTransport`). The extension's
  packaging copies this file in; there is no second copy.

## Creating it

```js
var ops = GoogleDriveOps.create({
    api: 'https://clients6.google.com',   // stands for https://www.googleapis.com
    origin: 'https://drive.google.com',   // the origin the session's requests are signed for
    key: 'AIza...',                       // the Drive web client's public key, or null
    cookie: function (name) { ... },      // -> Promise<string|null>: SAPISID, __Secure-3PAPISID
    fetch: function (url, init) { ... }   // the browser's fetch, with the session's cookies
});
ops.handle(message).then(reply => ...);
```

In a page, `cookie` reads `document.cookie`; in an extension, `browser.cookies.get`.
The extension must send its requests with the Drive origin (`X-Origin` is set from
`origin`; the `Origin` header itself is the browser's).

## Message contract

Request: `{id, op, args}`. Reply: `{id, ok: true, result}` or
`{id, ok: false, error: {code, status, message}}`. `id` is echoed so replies can be
matched to requests on a shared channel. Binary content is Base64 in both directions.

| op         | args                                                    | result                          |
|------------|---------------------------------------------------------|---------------------------------|
| `account`  | none                                                    | `{email}`                       |
| `list`     | `{types: [mime], shared, nameFolders}`                  | `{files: [File]}`               |
| `revision` | `{id}`                                                  | `File`                          |
| `export`   | `{id, exportAs: {googleMime: officeMime}}`              | `{data, file: File}`            |
| `update`   | `{id, data, type, name?, expectVersion?}`               | `{id, version}`                 |
| `create`   | `{name, data, type, as?}`                               | `{id, version}`                 |

`File` is `{id, name, mimeType, modifiedTime, version, canEdit, folder}`; `folder` is
"My Drive", a folder's name, or null (asked for with `nameFolders`).

`update` into a Google Doc, Sheet or Slides file sends no `mimeType`, so Drive converts
the upload and the file keeps its id, sharing and history. With `expectVersion` it first
compares the version and fails with `conflict` instead of overwriting. `create` with `as`
set to a Google type converts the upload into a new Google file.

Error codes: `signedOut` (redirect to sign-in, a 401, or no session cookie: show the
sign-in), `conflict`, `http` (`status` is Google's), `network`, `unknownOp`, `failed`.

## Fragility

None of this is a documented Google contract: it is the public Drive v3 paths and JSON on
`clients6.google.com`, signed the way drive.google.com signs its own requests
(`SAPISIDHASH`, `X-Origin`, the page key). Google can change it without notice. The app's
tests run it only against a local fake (`GoogleDriveJourneyTest`).
