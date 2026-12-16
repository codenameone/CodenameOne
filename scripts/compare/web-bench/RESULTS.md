# Web benchmark: Codename One JavaScript target vs React, Angular, Blazor WebAssembly

Same app as `../desktop-bench` (same `records.json`): a 1,000-row scrollable list loaded from a
bundled JSON file, a name filter, a detail form. Each app is that framework's idiomatic production
build (React 19 + Vite 6 `vite build`; Angular 20 `ng build` with signals; Blazor WebAssembly on
.NET 9 `dotnet publish -c Release`, no AOT; Codename One `ByteCodeTranslator javascript` + esbuild
minify, the same steps as `scripts/build-javascript-port-hellocodenameone.sh`). `run.sh` rebuilds
and reruns everything; `runs.jsonl` is every raw run.

Method: 5 rounds, apps interleaved, a fresh headless Chrome profile and a fresh server per run
(cache disabled). One local static server (`server.mjs`) serves every app: brotli (q5) or gzip (q6)
on the fly, **or the build tool's own precompressed `.br`/`.gz` when it emits one** (Blazor does), so each
tool gets its default compression. Cells are median (min-max).

- **Bytes and requests** are counted by the server (response body as sent, headers excluded,
  favicon excluded). Gzip is forced with `Accept-Encoding: gzip`; brotli is Chrome's default.
- **FCP** is Chrome's `first-contentful-paint`. **TTI** is "list rendered": the 1,000 rows are in
  the DOM (React, Angular, Blazor), or for Codename One, which draws to a canvas, the first painted
  frame of the form (`Form.paint`, stamped with `System.currentTimeMillis` in the worker).
  Responsiveness is then exercised by the filter run below.
- **Throttled** = DevTools "Slow 4G" (1.6 Mbit/s down, 750 kbit/s up, 150 ms RTT) plus
  `Emulation.setCPUThrottlingRate(4)` on the page and, where Chrome accepts it, the Codename One worker.
- **Heap** = `Runtime.getHeapUsage` after a forced GC, summed over the page and its workers
  (Codename One's VM and app live in a worker). Wasm linear memory (Blazor's .NET heap) is not in
  the JS heap, so Blazor's figure understates its memory.
- **Filter latency**: 50 filter operations (the desktop-bench query list), each from the input to
  the next painted frame. DOM apps: `input` event to the frame after update. Codename One: the
  port only commits a field's text when its edit session completes, so each operation clicks the
  field, selects, inserts the text and presses Enter; the clock starts when the text reaches the
  `TextField` and stops at the next `List.paint`. That excludes keystroke delivery to the worker,
  so it favors Codename One slightly versus the DOM numbers.

## Results

| Metric | Codename One (JS target) | React 19 (Vite) | Angular 20 | Blazor WASM (.NET 9) |
|---|---|---|---|---|
| Transferred KB gzip | 1221 (1221-1221) | 79 (79-79) | 80 (80-80) | 1870 (1870-1870) |
| Transferred KB brotli | 1212 (1212-1212) | 72 (72-72) | 74 (74-74) | 1535 (1535-1535) |
| Requests | 13 (13-13) | 4 (4-4) | 5 (5-5) | 43 (43-43) |
| FCP ms (unthrottled) | 28 (24-44) | 40 (36-40) | 32 (32-56) | 32 (24-48) |
| TTI ms (unthrottled) | 347 (332-350) | 28 (27-29) | 34 (33-52) | 287 (285-315) |
| FCP ms (Slow 4G, 4x CPU) | 444 (428-448) | 676 (672-680) | 696 (676-700) | 352 (344-368) |
| TTI ms (Slow 4G, 4x CPU) | 7653 (7630-7717) | 938 (934-942) | 932 (910-934) | 9782 (9749-9791) |
| JS heap MB after load | 22.9 (22.9-22.9) | 1.9 (1.9-1.9) | 3.4 (3.4-3.4) | 3.3 (3.3-3.3) |
| JS heap MB after 50 filters | 34.2 (34.2-34.2) | 2.2 (2.2-2.2) | 3.2 (3.2-3.2) | 3.5 (3.5-3.5) |
| Filter p50 ms | 17.1 (16.9-17.3) | 11.0 (10.3-13.1) | 11.0 (9.3-12.0) | 11.3 (11.0-11.9) |
| Filter p99 ms | 26.6 (26.2-27.3) | 15.2 (14.9-15.9) | 18.0 (15.6-19.3) | 20.1 (19.4-20.9) |

Ratios, Codename One divided by each other framework (above 1 means Codename One is larger or slower):

| Metric (CN1 / other, medians) | React 19 (Vite) | Angular 20 | Blazor WASM (.NET 9) |
|---|---|---|---|
| Transferred KB gzip | 15.43x | 15.34x | 0.65x |
| Transferred KB brotli | 16.90x | 16.47x | 0.79x |
| Requests | 3.25x | 2.60x | 0.30x |
| FCP ms (unthrottled) | 0.70x | 0.88x | 0.88x |
| TTI ms (unthrottled) | 12.61x | 10.32x | 1.21x |
| FCP ms (Slow 4G, 4x CPU) | 0.66x | 0.64x | 1.26x |
| TTI ms (Slow 4G, 4x CPU) | 8.16x | 8.21x | 0.78x |
| JS heap MB after load | 12.05x | 6.69x | 7.02x |
| JS heap MB after 50 filters | 15.23x | 10.76x | 9.68x |
| Filter p50 ms | 1.55x | 1.55x | 1.51x |
| Filter p99 ms | 1.75x | 1.48x | 1.32x |

## Reading it

- **Codename One loses on bytes and startup to React and Angular**, by about 17x in transfer
  (1.24 MB brotli against 73-75 KB, of which about 20 KB is the shared `records.json`) and by
  an order of magnitude to interactive on Slow 4G with 4x CPU (about 7.7 s against about 0.9 s). It
  ships a VM, a rendering engine and a theme, not an app-sized bundle. It also holds 20-35 MB of JS heap
  against 2-3 MB, and its filter p50/p99 is above the DOM apps' because every frame is painted
  into a canvas by the port instead of the browser patching a few nodes.
- **Against Blazor WebAssembly it is competitive.** Blazor downloads the .NET runtime and BCL
  (43 requests, 1.57 MB brotli): Codename One is smaller (about 0.8x brotli, 0.65x gzip), starts at
  about the same unthrottled TTI, and is faster to interactive on Slow 4G (about 0.8x). Blazor's heap figure is
  JS-only; its wasm memory is not counted.
- **FCP is not comparable across these apps.** Codename One's and Blazor's first contentful paint is a
  loading placeholder in `index.html`, long before the app is usable; the TTI rows are the meaningful ones.
- **What the size buys**: the same Java source also builds the iOS, Android and desktop apps; the
  1.2 MB is the translated VM and framework (it does not grow much with app size), while React and Angular
  bundles grow with the app and are web-only. This benchmark's app is deliberately small, which
  is the worst case for a fixed-size runtime.

## What could not be measured, and caveats

- **Kotlin/Wasm Compose is not included.** It needs a Gradle Kotlin Multiplatform build with
  several hundred MB of toolchain downloads; skipped for time. The runner is easy to extend (`bench.mjs` takes any `name=dist-dir`).
- Codename One was built from this checkout with its in-tree translator and port sources and the
  minify step of the hello-world script; the identifier mangling step is opt-in there and is off.
  Only files the app requests count, so unrequested files in the bundle (e.g. other themes) cost nothing.
- Codename One's input path is not identical to the others (see Filter latency above), and its
  TTI is the first painted frame, not a DOM probe.
- One machine, one Chrome version, a local server (loopback, so only the emulated network applies); CPU
  throttling may not reach the Codename One worker in every Chrome version, which would favor Codename One
  in the throttled column. Server-side byte counts exclude HTTP headers (about 0.3 KB a request).

