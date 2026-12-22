# Web benchmark

Two different questions, kept apart because the tools answer different ones:

1. **Web pages and apps**: Codename One HTML views + htmx vs React vs Angular.
2. **One codebase on the web as well as phones and desktop**: the Codename One JavaScript port vs
   Blazor WebAssembly (Kotlin/Wasm Compose is not included, see the end).

The React-and-Angular numbers against the JavaScript port are kept as an appendix, labelled as a
different-tool comparison.

All arms are the same app as `../desktop-bench` (same `records.json`): a 1,000-row scrollable list, a
name filter, a detail view. Each is that framework's idiomatic production build (React 19 + Vite 6
`vite build`; Angular 20 `ng build` with signals; Blazor WebAssembly on .NET 9 `dotnet publish -c Release`,
no AOT; Codename One JavaScript port = `ByteCodeTranslator javascript` + esbuild minify, the steps of
`scripts/build-javascript-port-hellocodenameone.sh`; the HTML-views arm is below). `run.sh` rebuilds and
reruns everything; `runs.jsonl` is every raw run.

## Method (all arms)

5 rounds, apps interleaved, a fresh headless Chrome profile per run, cache disabled. Static arms are
served by one local server (`server.mjs`) with brotli (q5) or gzip (q6) on the fly, or the build tool's own
precompressed `.br`/`.gz` when it emits one (Blazor does). Cells are median (min-max).

- **Bytes and requests** are counted by the server (response body as sent, headers excluded, favicon
  excluded) up to the point the page is settled; the 50 filter operations are not in them. Gzip is forced with
  `Accept-Encoding: gzip`; brotli is Chrome's default.
- **FCP** is Chrome's `first-contentful-paint`. **TTI** is "list rendered": the 1,000 rows are in the DOM
  (React, Angular, Blazor, HTML views), or for the Codename One JavaScript port, which draws to a canvas, the
  first painted frame of the form.
- **Throttled** = DevTools "Slow 4G" (1.6 Mbit/s down, 750 kbit/s up, 150 ms RTT) plus
  `Emulation.setCPUThrottlingRate(4)`.
- **Heap** = `Runtime.getHeapUsage` after a forced GC, summed over the page and its workers. Wasm linear
  memory is not in it.
- **Filter latency**: 50 filter operations (the desktop-bench query list). Client-side apps: `input` event to the next
  painted frame. HTML views: `input` event to the frame after htmx has swapped in the list the server
  returned, so it is a full round trip (browser, proxy, container, server, back) and includes the server's time.

# 1. Web pages and apps: Codename One HTML views + htmx vs React vs Angular

The HTML-views arm (`htmx/`) is the Codename One backend's compiled HTML views, as in
`docs/developer-guide/Backend-Views.asciidoc`: a `@Controller` with three routes, Thymeleaf-style templates
compiled to Java at build time, and the pinned htmx script. `GET /` returns the page with all 1,000 rows,
the filter is `hx-get="/list"` (`hx-trigger="input"`, `hx-sync="this:replace"`) returning the list fragment,
clicking a row is `hx-get="/detail/{id}"` returning the detail fragment. The server is built natively
(ParparVM backend, `-Dcn1.backend.target=musl-arm64`, `backend-package`) and runs in a Linux container with
`--cpus 2 --memory 128m` (`htmx-server.sh`); Chrome talks to it through a small Node reverse proxy
(`proxy()` in `server.mjs`) that does what nginx or a CDN would: brotli/gzip of dynamic responses, byte counting.
React and Angular are SPAs reading the static `records.json`. In production they also need an API server
for that data, which is not in their numbers; the HTML-views arm includes its server, so the comparison is
generous to React and Angular on server cost and fair on everything the browser does.

| Metric | CN1 HTML views + htmx | React 19 (Vite) | Angular 20 |
|---|---|---|---|
| Transferred KB gzip | 23 (23-23) | 79 (79-79) | 80 (80-80) |
| Transferred KB brotli | 22 (22-22) | 72 (72-72) | 74 (74-74) |
| Requests | 3 (3-3) | 4 (4-4) | 5 (5-5) |
| FCP ms (unthrottled) | 32 (28-48) | 40 (32-40) | 40 (32-48) |
| TTI ms (unthrottled) | 9 (8-9) | 28 (27-30) | 33 (33-34) |
| FCP ms (Slow 4G, 4x CPU) | 372 (364-380) | 664 (664-672) | 684 (672-688) |
| TTI ms (Slow 4G, 4x CPU) | 192 (186-194) | 926 (919-936) | 916 (900-917) |
| JS heap MB after load | 1.4 (1.4-1.4) | 1.9 (1.9-1.9) | 3.4 (3.4-3.4) |
| JS heap MB after 50 filters | 1.5 (1.5-1.5) | 2.2 (2.2-2.2) | 3.2 (3.2-3.2) |
| Filter p50 ms | 12.0 (11.3-12.1) | 11.8 (11.5-12.3) | 11.3 (10.8-11.7) |
| Filter p99 ms | 31.0 (29.7-31.6) | 15.0 (14.4-16.3) | 18.0 (16.1-18.3) |
| Filter KB on the wire per operation | 2.3 (2.3-2.3) | 0.0 (0.0-0.0) | 0.0 (0.0-0.0) |

Ratios, HTML views divided by each other framework (below 1 means HTML views is smaller or faster):

| Metric (CN1 HTML views + htmx / other, medians) | React 19 (Vite) | Angular 20 |
|---|---|---|
| Transferred KB gzip | 0.29x | 0.29x |
| Transferred KB brotli | 0.31x | 0.30x |
| Requests | 0.75x | 0.60x |
| FCP ms (unthrottled) | 0.80x | 0.80x |
| TTI ms (unthrottled) | 0.31x | 0.26x |
| FCP ms (Slow 4G, 4x CPU) | 0.56x | 0.54x |
| TTI ms (Slow 4G, 4x CPU) | 0.21x | 0.21x |
| JS heap MB after load | 0.72x | 0.40x |
| JS heap MB after 50 filters | 0.66x | 0.46x |
| Filter p50 ms | 1.02x | 1.06x |
| Filter p99 ms | 2.07x | 1.72x |
| Filter KB on the wire per operation | - | - |

Server side of the HTML-views arm, read from the container (`htmx-server-stats.py`; per-request time is
measured with `oha` at concurrency 1 from a second container on the server's own loopback, 4,000 requests each,
so it excludes the VM port-forward, the proxy and the compression):

| Server (native ParparVM backend, 2 CPUs, 128 MB) | Value |
|---|---|
| Executable size on disk | 13.9 MB |
| RSS idle (after one page load) / after the whole benchmark / peak | 8.6 / 27.4 / 30.0 MB |
| Server time per request, GET / (full page, 1000 rows), p50 / p99 | 0.73 / 2.54 ms |
| Server time per request, GET /list?q=an (filter fragment), p50 / p99 | 0.34 / 0.67 ms |
| Server time per request, GET /list (all 1000 rows), p50 / p99 | 0.74 / 1.31 ms |
| Server time per request, GET /detail/5 (detail fragment), p50 / p99 | 0.04 / 0.09 ms |

## Reading it

- **Page weight and startup favor server-rendered HTML views.** The page, the stylesheet and a 16 KB
  htmx script are 3 requests and about 22 KB brotli, against about 72-74 KB for React and Angular, and the
  list is in the first response, so there is no second round trip for data. Under Slow 4G with 4x CPU
  that is a TTI of about 0.2 s against about 0.9 s. The client has nothing to hydrate: JS heap is 1.4-1.5 MB.
- **Filtering is a wash at the median and worse at the tail.** A filter is a server round trip, and it still lands at
  about the same p50 as the client-side apps because the server spends well under a millisecond per fragment
  (0.34 ms for `q=an`); a good part of that p50 is the browser, the proxy's brotli of about 2 KB, and the
  loopback hops. p99 is about 2x React's and 1.7x Angular's. Each filter moves about 2.3 KB; React and
  Angular move nothing, because they already hold all records. On a real network a filter would add the
  network round trip (150 ms on Slow 4G), which this loopback run does not show; the client-side apps filter
  offline.
- **The server costs 14 MB on disk and about 9 MB RSS idle, 27-30 MB after the whole benchmark** (about 16,000
  requests with the `oha` runs), well inside 128 MB with no OOM events. A React deployment needs a comparable server
  for its API in addition to static hosting; that is not measured here.
- **What the comparison does not capture**: the app is read-only (a list and a detail view). htmx page
  state, optimistic UI, offline use and rich client interaction are what React and Angular exist for, and
  the HTML-views arm has none of it. Detail clicks (`GET /detail/{id}`) are not part of the 50 timed operations.

# 2. One codebase on the web as well as phones and desktop: Codename One JavaScript port vs Blazor WebAssembly

**Why the JavaScript port is a different tool.** It does not build a web page. It runs the whole Java
application, including the Codename One UI toolkit and its renderer, inside the browser: the app's bytecode is
translated to JavaScript with a VM and the framework, and it draws to a canvas. The runtime cost is therefore
fixed (the VM and framework are about 1.2 MB regardless of app size) rather than growing with the app like a
React bundle, and the same Java source also ships to iOS, Android and desktop. The right comparison is with
other "one codebase, web included" stacks such as Blazor WebAssembly (and Kotlin/Wasm Compose), not with
a tool whose whole job is web pages. This app is deliberately small, which is the worst case for a fixed-size runtime.

| Metric | Codename One (JS target) | Blazor WASM (.NET 9) |
|---|---|---|
| Transferred KB gzip | 1221 (1221-1221) | 1870 (1870-1870) |
| Transferred KB brotli | 1212 (1212-1212) | 1535 (1535-1535) |
| Requests | 13 (13-13) | 43 (43-43) |
| FCP ms (unthrottled) | 32 (28-32) | 32 (24-36) |
| TTI ms (unthrottled) | 339 (325-348) | 289 (282-297) |
| FCP ms (Slow 4G, 4x CPU) | 436 (436-444) | 348 (344-364) |
| TTI ms (Slow 4G, 4x CPU) | 7633 (7607-7639) | 9771 (9750-9816) |
| JS heap MB after load | 22.9 (22.9-22.9) | 3.3 (3.3-3.3) |
| JS heap MB after 50 filters | 34.2 (34.2-34.3) | 3.5 (3.5-3.5) |
| Filter p50 ms | 16.4 (16.3-16.5) | 12.0 (11.1-12.1) |
| Filter p99 ms | 26.6 (25.9-29.7) | 19.9 (19.8-22.7) |
| Filter KB on the wire per operation | 0.0 (0.0-0.0) | 0.0 (0.0-0.0) |

Ratios, Codename One JavaScript port divided by Blazor (above 1 means Codename One is larger or slower):

| Metric (Codename One (JS target) / other, medians) | Blazor WASM (.NET 9) |
|---|---|
| Transferred KB gzip | 0.65x |
| Transferred KB brotli | 0.79x |
| Requests | 0.30x |
| FCP ms (unthrottled) | 1.00x |
| TTI ms (unthrottled) | 1.17x |
| FCP ms (Slow 4G, 4x CPU) | 1.25x |
| TTI ms (Slow 4G, 4x CPU) | 0.78x |
| JS heap MB after load | 7.02x |
| JS heap MB after 50 filters | 9.69x |
| Filter p50 ms | 1.37x |
| Filter p99 ms | 1.34x |
| Filter KB on the wire per operation | - |

## Reading it

- **Against Blazor WebAssembly it is competitive.** Blazor downloads the .NET runtime and BCL (43 requests,
  about 1.5 MB brotli): the JavaScript port is smaller (about 0.8x brotli, 0.65x gzip), has a similar unthrottled TTI
  (about 1.2x), and reaches interactive sooner on Slow 4G with 4x CPU (about 0.8x). Its JS heap is
  larger (about 23-34 MB against 3 MB), but Blazor's figure is JS-only; its wasm memory is not counted.
- **FCP is not comparable across these apps.** Codename One's and Blazor's first contentful paint is a loading placeholder in
  `index.html`, long before the app is usable; the TTI rows are the meaningful ones.
- **Filter latency** for Codename One is measured differently: the port commits a field's text when its edit session
  completes, so each operation clicks the field, selects, inserts the text and presses Enter; the clock starts
  when the text reaches the `TextField` and stops at the next `List.paint`. That excludes keystroke delivery to
  the worker and favors Codename One slightly.

# Appendix: Codename One JavaScript port vs React and Angular (a different-tool comparison)

React and Angular are web-only frameworks; the JavaScript port is one target of a cross-platform toolkit. This
table is here for scale, not as a like-for-like ranking. Section 1 is the comparison for web pages.

| Metric | Codename One (JS target) | React 19 (Vite) | Angular 20 |
|---|---|---|---|
| Transferred KB gzip | 1221 (1221-1221) | 79 (79-79) | 80 (80-80) |
| Transferred KB brotli | 1212 (1212-1212) | 72 (72-72) | 74 (74-74) |
| Requests | 13 (13-13) | 4 (4-4) | 5 (5-5) |
| FCP ms (unthrottled) | 32 (28-32) | 40 (32-40) | 40 (32-48) |
| TTI ms (unthrottled) | 339 (325-348) | 28 (27-30) | 33 (33-34) |
| FCP ms (Slow 4G, 4x CPU) | 436 (436-444) | 664 (664-672) | 684 (672-688) |
| TTI ms (Slow 4G, 4x CPU) | 7633 (7607-7639) | 926 (919-936) | 916 (900-917) |
| JS heap MB after load | 22.9 (22.9-22.9) | 1.9 (1.9-1.9) | 3.4 (3.4-3.4) |
| JS heap MB after 50 filters | 34.2 (34.2-34.3) | 2.2 (2.2-2.2) | 3.2 (3.2-3.2) |
| Filter p50 ms | 16.4 (16.3-16.5) | 11.8 (11.5-12.3) | 11.3 (10.8-11.7) |
| Filter p99 ms | 26.6 (25.9-29.7) | 15.0 (14.4-16.3) | 18.0 (16.1-18.3) |
| Filter KB on the wire per operation | 0.0 (0.0-0.0) | 0.0 (0.0-0.0) | 0.0 (0.0-0.0) |

| Metric (Codename One (JS target) / other, medians) | React 19 (Vite) | Angular 20 |
|---|---|---|
| Transferred KB gzip | 15.43x | 15.34x |
| Transferred KB brotli | 16.90x | 16.47x |
| Requests | 3.25x | 2.60x |
| FCP ms (unthrottled) | 0.80x | 0.80x |
| TTI ms (unthrottled) | 12.34x | 10.22x |
| FCP ms (Slow 4G, 4x CPU) | 0.66x | 0.64x |
| TTI ms (Slow 4G, 4x CPU) | 8.24x | 8.33x |
| JS heap MB after load | 12.05x | 6.69x |
| JS heap MB after 50 filters | 15.24x | 10.77x |
| Filter p50 ms | 1.39x | 1.45x |
| Filter p99 ms | 1.77x | 1.48x |
| Filter KB on the wire per operation | - | - |

The port loses on bytes and startup to React and Angular, by about 17x in transfer and an order of magnitude to
interactive on Slow 4G with 4x CPU, holds 20-35 MB of JS heap against 2-3 MB, and its filter p50/p99 is above
the DOM apps' because every frame is painted into a canvas instead of the browser patching a few nodes.

# What could not be measured, and caveats

- **Kotlin/Wasm Compose is not included.** It needs a Gradle Kotlin Multiplatform build with several hundred
  MB of toolchain downloads; skipped. The runner is easy to extend (`bench.mjs` takes any `name=dist-dir`, or
  `name=http://host:port` for a running server).
- **HTML-views arm**: the server runs in a podman VM on macOS (arm64 Linux, musl static binary), reached
  through a port forward and the Node proxy, so the latency includes both; the proxy compresses each dynamic response
  (brotli q5) where a production server might cache or use a cheaper level. The server container is started once
  for all runs rather than per run. Throttling shapes the browser-to-proxy link only; the proxy-to-server hop is
  unthrottled loopback. The app has no CSRF or sessions because it has no unsafe request; a form with a POST would
  add the hidden token. Server time per request is a loopback microbenchmark at concurrency 1, not a load test.
- Codename One JavaScript port built from this checkout with its in-tree translator and port sources and the
  minify step of the hello-world script; the identifier mangling step is opt-in there and is off.
- One machine, one Chrome version, loopback (only the emulated network applies); CPU throttling may not reach the
  Codename One worker in every Chrome version, which would favor Codename One in the throttled column. Byte counts
  exclude HTTP headers (about 0.3 KB a request); for the HTML-views arm that matters slightly more, since a
  filter fragment is only about 2 KB.
