# Web benchmark: Codename One JavaScript target vs React, Angular, Blazor WebAssembly

Same app as `../desktop-bench` (same `records.json`): a 1,000-row scrollable list loaded from a
bundled JSON file, a name filter, a detail form. Each app is that framework's idiomatic production
build (React 19 + Vite 6 `vite build`; Angular 20 `ng build` with signals; Blazor WebAssembly on
.NET 9 `dotnet publish -c Release`, no AOT; Codename One `ByteCodeTranslator javascript` + esbuild
minify, the same steps as `scripts/build-javascript-port-hellocodenameone.sh`). `run.sh` rebuilds
and reruns everything; `runs.jsonl` is every raw run.

Method: @ROUNDS@ rounds, apps interleaved, a fresh headless Chrome profile and a fresh server per run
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

@TABLE@

Ratios, Codename One divided by each other framework (above 1 means Codename One is larger or slower):

@RATIO@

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

