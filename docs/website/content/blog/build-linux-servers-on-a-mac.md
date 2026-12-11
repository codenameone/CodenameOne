---
title: "Build a Static Linux Server Binary on Your Mac"
slug: build-linux-servers-on-a-mac
url: /blog/build-linux-servers-on-a-mac/
date: '2026-12-17'
author: Shai Almog
description: "cn1:backend-package now cross compiles a Codename One backend into one static Linux binary on a Mac, for x86 or ARM, with nothing emulated. Virtual threads that sleep, wait on a monitor or block on java.util.concurrent no longer hold an OS thread, and two new switches show you where a thread still pins and dump every thread's stack."
feed_html: "<img src=\"https://www.codenameone.com/blog/build-linux-servers-on-a-mac.jpg\" alt=\"Build your Linux server on a Mac\" /> One static Linux binary built on your Mac with no emulation, virtual threads that release their host on wait and sleep, and a pinned thread tracer."
series: ["release-2026-12-11"]
---

![Build your Linux server on a Mac](/blog/build-linux-servers-on-a-mac.jpg)

Last week I showed [five Java backends on one $5 server](/blog/server-for-1-dollar-per-month/). The one annoying step in that story was the build. A Codename One backend compiles to a native executable for the machine it runs on, so a Mac produced a Mac binary, and getting a Linux one meant a Linux container, a Linux CI runner, or a slow emulated build when your Mac is ARM and your server is x86.

That step is gone. And while we were in there, we fixed the thing that makes a busy server hang at the worst possible moment.

## One command, one static binary

```bash
vm/backend/tools/musl-sysroot.sh arm64 ~/.codenameone/sysroot/musl-arm64
mvn cn1:backend-package -Dcn1.backend.target=musl-arm64
```

The first line runs once per target. It builds a sysroot in a container of your machine's own architecture, so nothing is emulated, and it takes about two minutes. The second line is your build from now on: the host's clang cross compiles your translated backend and links it statically against musl. Use `musl-x86_64` for Intel and AMD servers.

The result is a single file with no dependencies. It runs on any Linux distribution, glibc-based ones included, and we've run it on Rocky 9, Debian 12 and Alpine 3.20. Copy it to the server and start it. There's no JVM to install and no shared library to match.

{{< mermaid >}}
flowchart LR
    J[Your Java backend] --> T[Translated to C]
    T --> C[Host clang<br/>--target linux-musl]
    S[(One-time sysroot<br/>musl, libcurl with HTTP/2)] --> C
    C --> B[One static binary]
    B --> X[x86 server]
    B --> A[ARM server]
{{< /mermaid >}}

The sysroot carries a static libcurl with HTTP/2, because Firebase Cloud Messaging and Apple's push service both refuse HTTP/1.1, and the script fails if HTTP/2 is missing rather than handing you a server that can't send push. When the binary lands on a distribution that keeps its CA certificates somewhere unusual, it finds the host's bundle on its own, so HTTPS verification just works.

Why musl and not glibc? A static glibc binary loses its name service switch, `iconv` and `dlopen`, and a dynamic one is tied to the server's exact glibc version. Static musl is what makes "copy one file and run it" true. For agents this matters as much as for you: an agent can now build the server binary on whatever machine the agent runs on, then `scp` it over.

You need clang and the LLVM linker. Apple's clang doesn't ship `lld`, so the build uses Homebrew's LLVM when it's installed, and `CC` overrides either.

## From your Mac to a running server

Here's the whole trip, end to end. The translation half is the same pipeline every backend build runs. Your annotations become plain generated code before ParparVM sees a single class, so nothing is decided at run time:

![What the build does with a backend module: annotations resolved at build time, then ParparVM and clang](/blog/media-1211/backend-build-pipeline.png)

The cross compile only changes the last box. Instead of the host's own clang building for the host, it builds for `linux-musl` against the sysroot. The goal looks for that sysroot in `~/.codenameone/sysroot/<target>`, so if you keep it elsewhere pass `-Dcn1.backend.sysroot=/path/to/it`. Any target name other than `musl-x86_64` and `musl-arm64` is refused with a message, so a typo never hands you a binary for the wrong machine.

Then ship it. This is the deployment script from the guide's deployment chapter, unchanged. The only difference is that it now runs on your Mac right after the package step:

```bash
#!/bin/sh
# deploy.sh -- run from the project root after packaging
set -eu
HOST=deploy@app.example.com
RELEASE=/opt/myapp/releases/$(date +%Y%m%d%H%M%S)
ssh "$HOST" "mkdir -p $RELEASE"
scp backend/target/myapp-backend "$HOST:$RELEASE/myapp"
scp backend/application.properties "$HOST:$RELEASE/"
ssh "$HOST" "ln -sfn $RELEASE /opt/myapp/current &&
             sudo systemctl restart myapp &&
             for i in \$(seq 60); do
               curl -fsS https://app.example.com/manage/health/readiness && exit 0
               sleep 2
             done; exit 1"
```

Every release goes into its own directory and `current` is a symlink, so rolling back is pointing the link at the previous release and restarting. On the server, systemd keeps the binary running:

```ini
# /etc/systemd/system/myapp.service
[Unit]
Description=myapp backend
After=network-online.target
Wants=network-online.target

[Service]
User=myapp
Group=myapp
WorkingDirectory=/opt/myapp/current
EnvironmentFile=/etc/myapp/env
ExecStart=/opt/myapp/current/myapp
Restart=on-failure
RestartSec=2
TimeoutStopSec=20
LimitNOFILE=65536
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

Run `systemctl daemon-reload && systemctl enable myapp` once. A stop sends SIGTERM, the server fails its readiness probe, stops taking new connections and drains the requests in flight, and `TimeoutStopSec` is set a little longer than the drain so systemd doesn't cut it short. Secrets live in `/etc/myapp/env`, readable by root only.

Prefer containers? The static binary needs nothing underneath it, so the image is empty:

```dockerfile
FROM scratch
COPY bench-linux-musl-arm64 /server
ENTRYPOINT ["/server"]
```

There's no base image to patch, because there's no base image.

{{< mermaid >}}
flowchart LR
    M[Mac: mvn cn1:backend-package<br/>-Dcn1.backend.target=musl-arm64] --> B[myapp-backend<br/>one static file]
    B -->|scp| R["/opt/myapp/releases/…"]
    R -->|ln -sfn| C["/opt/myapp/current"]
    C --> D[systemd restarts it]
    D --> H{readiness probe}
    H -->|ok| L[Live]
    H -->|fails| RB[Point current back<br/>and restart]
    B -->|FROM scratch| K[Container image]
{{< /mermaid >}}

## Why musl wins on the tail

I picked musl for portability, and the benchmarks gave me a bonus. Same handler, two pinned cores, 64 connections, medians of three interleaved runs:

| Runtime | Requests/sec | p50 | p99 | Cold start |
|---|---|---|---|---|
| Codename One native, musl | 595,610 | 0.090 ms | 0.249 ms | 0.77 ms |
| Codename One native, glibc | 547,761 | 0.065 ms | 4.06 ms | 2.88 ms |
| Go, fasthttp | 496,293 | 0.104 ms | 2.63 ms | 2.39 ms |
| The same handler on the JVM | 187,745 | 0.260 ms | 1.60 ms | 82.5 ms |

![Latency at the median and the 99th percentile: the musl build's tail stays close to its median while the others fan out](/blog/media-1211/backend-latency-slope.svg)

The glibc build has the better median, because its allocator handles contention better. The musl build has a 99th percentile under a quarter of a millisecond and reaches its first accepted connection in under a millisecond. That cold start number is the whole serverless argument. The static binary is about 8 MB.

The musl library has trade-offs of its own, and you should know them before production. Its resolver ignores `nsswitch.conf` and treats `search` and `ndots` in `resolv.conf` differently from glibc. Soak test the binary on the distribution it will run on. There are no macOS or Windows cross targets: the Apple SDK can't be redistributed and a Mac binary needs signing, so a Mac server is still built on a Mac.

## Virtual threads that let go

The backend serves each request on a virtual thread, and a handful of OS threads, one per core, carry all of them. A virtual thread that waits for the database, an HTTP call or a TLS handshake parks, and its host goes off to serve other connections. That's how a tiny server handles thousands of connections.

There was a gap. `Thread.sleep`, `Object.wait()`, and the waits in `java.util.concurrent` blocked the host itself. One request sleeping in a retry loop held a whole OS thread. On a two core server, two of them at once and every other connection waited.

You'd see it at the worst time. A burst of push notifications goes out, each send waits on a latch for its reply, and the server stops answering until they finish. Busy servers hang under exactly the load you most want them to handle.

Now all of these release the host:

```java {class="cn1-no-try"}
Thread.sleep(250);              // naps until the deadline
latch.await();                  // CountDownLatch, Semaphore, Future.get,
lock.lock();                    // blocking queues, ReentrantLock
synchronized (state) {
    state.wait();               // Object.wait on the only monitor held
}
```

Yes, it polls. A waiting virtual thread naps and checks again every 1 to 20 milliseconds, so it resumes at most 20 milliseconds after the `notify` or count-down that released it, while its host serves everyone else. The wait semantics you rely on stay intact: full timeouts on a monotonic clock, interrupts, and the monitor taken back before `wait` returns.

{{< mermaid >}}
flowchart TB
    V[Virtual thread calls<br/>sleep, await, wait or lock] --> Q{Holding another monitor,<br/>or in a blocking native call?}
    Q -->|no| P[Parks: naps 1 to 20 ms<br/>and checks again]
    P --> F[Host serves other connections]
    Q -->|yes| B[Blocks the host]
    B --> T["CN1_TRACE_PINNED=1 prints the stack"]
{{< /mermaid >}}

Here's what that means for a real handler. A push sender that retries with backoff used to hold a whole core for almost eight seconds. Now it costs nothing while it waits:

```java {class="cn1-no-try"}
@RestController
public class PushController {
    private final Semaphore inFlight = new Semaphore(20);

    @PostMapping("/push")
    public String push(@RequestBody String token) throws InterruptedException {
        inFlight.acquire();                 // parks when 20 sends are already out
        try {
            for (int attempt = 0; attempt < 5; attempt++) {
                if (sendOnce(token)) {
                    return "sent";
                }
                Thread.sleep(250L << attempt);  // parks until the deadline
            }
            return "gave up";
        } finally {
            inFlight.release();
        }
    }
}
```

A hundred of these in flight on a two core server, and the server still answers every other request.

## Find the ones that still pin

One case still holds a host: waiting, sleeping or taking a lock while you hold a different monitor, typically inside a `synchronized` block, and native calls that block. The JVM has the same rule. So we gave you the same tool the JVM does:

```bash
CN1_TRACE_PINNED=1 ./myapp
```

That prints the Java stack, once per call site, wherever a virtual thread is about to block its host instead of parking. It's the counterpart of the JVM's `-Djdk.tracePinnedThreads`. Move the blocking call out of the `synchronized` section and the line goes away.

Here's the classic way to earn one. A cache refresh that sleeps while holding the cache's lock:

```java {class="cn1-no-try"}
synchronized (cache) {
    if (cache.isStale()) {
        Thread.sleep(50);         // waits while holding 'cache': pins the host
        cache.reload();
    }
}
```

Run it with the switch and you get one report per call site, innermost frame first:

```text
[PINNED] virtual thread waiting (sleep/monitor) while holding a monitor; its host is blocked:
[PINNED]     at com.example.CacheService.refresh:41
[PINNED]     at com.example.ReportController.daily:18
```

The two other reports read `Object.wait on a virtual thread (blocks its host)` and `blocking I/O while holding a monitor`. The fix is always the same shape: decide under the lock, wait outside it.

```java {class="cn1-no-try"}
boolean stale;
synchronized (cache) {
    stale = cache.isStale();
}
if (stale) {
    Thread.sleep(50);             // parks: no monitor held
    synchronized (cache) {
        cache.reload();
    }
}
```

Because a site prints once, you can leave `CN1_TRACE_PINNED=1` on in staging under real traffic and read the log at the end of the day.

And when a server misbehaves in production, you want a thread dump:

```bash
CN1_THREAD_DUMP=1 ./myapp &
kill -QUIT $!
```

Every thread's Java stack, platform and virtual, running or parked, goes to standard error, as `jstack` would show you on a JVM. Native binaries finally get the debugging tool every Java developer reaches for first.

## Deep recursion and @VirtualThreadStack

Each virtual thread gets 64 KB of C stack. That holds several hundred Java frames, more than a handler needs. A recursive parser or a template nested many levels deep can run out, and an overflow ends the connection's host thread with an empty reply. One annotation on any class in the backend module raises it for the whole server:

```java {class="cn1-no-try"}
@VirtualThreadStack("1MB")
@RestController
public class DeepReports {
    @GetMapping("/reports/depth")
    public String depth() {
        return String.valueOf(nest(200));
    }

    private static int nest(int n) {
        return n == 0 ? 0 : 1 + nest(n - 1);
    }
}
```

The size is read at build time, in bytes or with a `KB` or `MB` suffix, and when several classes ask, the largest wins. To change it without a rebuild, set the environment variable, in bytes, and the larger of the two applies:

```bash
CN1_HTTP_VT_STACK=1048576 ./server
```

Memory backs a page of that stack only once it's touched, so a generous size costs address space and not RAM.

## The rest of the round

The same work closed a long list of gaps:

- **A host loop that could stop silently.** A rare race at startup could end a host's event loop, and the server stopped answering without a word. Fixed.
- **Executors that wait forever.** A task dropped at shutdown before it started now gets told through `Tasks.Abandonable`, so code that counts tasks in and out doesn't hang on exit.
- **`WebClient` concurrency caps**, so one handler fanning out a hundred calls can't starve the rest of the server.
- **Session, WebAuthn and OAuth2 fixes**, PKCS#12 key stores, and stricter `wait` argument checks.
- **Deep recursion.** Each virtual thread gets 64 KB of native stack, plenty for handlers. A recursive parser can ask for more with `@VirtualThreadStack` on any class in the backend module.

Every one of these is the kind of bug you'd only meet in production, at 2 AM, under load. We met them, so you don't have to.

## Try it

The [Backend Operations chapter](/developer-guide/#backend-operations) of the developer guide covers the cross compiling setup, virtual threads, and the two diagnostic switches. Generate a backend project from the [Initializr](https://start.codenameone.com/), build it for `musl-arm64`, and put it on the cheapest ARM server you can find.

That wraps up this week. Next Friday: a new set of features, and more help getting your app in front of the people who'll use it.
