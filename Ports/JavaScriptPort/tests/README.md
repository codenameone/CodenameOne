These fixtures define the smoke-test host contract for the in-repo ParparVM JavaScript port work.

They are not built through TeaVM. They are compiled and translated by the local ParparVM JavaScript backend in `vm/ByteCodeTranslator`, and exercised by integration tests in `vm/tests`.

`JavaScriptSelectionApp` exercises browser startup with the initial default font,
editable/readonly selection, Unicode rendering, and application-owned interactions
(issues #5943, #5944 and #5946). With Java 8 and Playwright installed:

```sh
bash scripts/build-javascript-selection-fixture.sh /tmp/cn1-selection
node scripts/test-javascript-text-interactions.mjs
node scripts/test-javascript-field-editing.mjs /tmp/cn1-selection/output/dist/JavaScriptSelectionApp-js
node scripts/test-javascript-editor-hint.mjs /tmp/cn1-selection/output/dist/JavaScriptSelectionApp-js /tmp/cn1-hints
```

CI runs these. The field editing script covers selecting text with the mouse and by touch,
in Chromium and Firefox; `CN1_JS_BROWSERS=chromium` runs one of them.

`scripts/test-javascript-text-selection.mjs` is older, and is not run. It expects labels and
read-only text to be under the browser's control before anybody presses them; they are only
once a drag begins on them. Its cases for fields that can be typed in describe what still holds.

The translated compact-string regression is
`JavascriptRuntimeSemanticsTest#preservesCompactLatin1AndWideStrings` in `vm/tests`.

`JavaScriptCryptoBatchApp` runs `CryptoBatch` verifies and hashes through the
asynchronous forms, which reach WebGPU, and holds every answer to the portable
Java engine. It prints one `CN1-CRYPTO` line per kernel with both rates.
`scripts/crypto-gpu/js-batch-check.sh` translates it and runs it in headless
Chromium; the kernels alone are checked against the C build by
`scripts/crypto-gpu/webgpu-check.mjs`.
