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

@ROUNDS@ rounds, apps interleaved, a fresh headless Chrome profile per run, cache disabled. Static arms are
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

@TABLE1@

Ratios, HTML views divided by each other framework (below 1 means HTML views is smaller or faster):

@RATIO1@

Server side of the HTML-views arm, read from the container (`htmx-server-stats.py`; per-request time is
measured with `oha` at concurrency 1 from a second container on the server's own loopback, 4,000 requests each,
so it excludes the VM port-forward, the proxy and the compression):

@SERVER@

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

@TABLE2@

Ratios, Codename One JavaScript port divided by Blazor (above 1 means Codename One is larger or slower):

@RATIO2@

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

@TABLE3@

@RATIO3@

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
