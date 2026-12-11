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

## Find the ones that still pin

One case still holds a host: waiting, sleeping or taking a lock while you hold a different monitor, typically inside a `synchronized` block, and native calls that block. The JVM has the same rule. So we gave you the same tool the JVM does:

```bash
CN1_TRACE_PINNED=1 ./myapp
```

That prints the Java stack, once per call site, wherever a virtual thread is about to block its host instead of parking. It's the counterpart of the JVM's `-Djdk.tracePinnedThreads`. Move the blocking call out of the `synchronized` section and the line goes away.

And when a server misbehaves in production, you want a thread dump:

```bash
CN1_THREAD_DUMP=1 ./myapp &
kill -QUIT $!
```

Every thread's Java stack, platform and virtual, running or parked, goes to standard error, as `jstack` would show you on a JVM. Native binaries finally get the debugging tool every Java developer reaches for first.

## The rest of the round

The same work closed a long list of gaps:

- **A host loop that could stop silently.** A rare race at startup could end a host's event loop, and the server stopped answering without a word. Fixed.
- **Executors that wait forever.** A task dropped at shutdown before it started now gets told through `Tasks.Abandonable`, so code that counts tasks in and out doesn't hang on exit.
- **`WebClient` concurrency caps**, so one handler fanning out a hundred calls can't starve the rest of the server.
- **Session, WebAuthn and OAuth2 fixes**, PKCS#12 key stores, and stricter `wait` argument checks.
- **Deep recursion.** Each virtual thread gets 64 KB of native stack, plenty for handlers. A recursive parser can ask for more with `@VirtualThreadStack` on any class in the backend module.

Every one of these is the kind of bug you'd only meet in production, at 2 AM, under load. We met them, so you don't have to.

## Try it

The [cross compiling section](/developer-guide/#backend-cross-compile) of the developer guide has the setup, and [Backend Operations](/developer-guide/#backend-operations) covers virtual threads and the two diagnostic switches. Generate a backend project from the [Initializr](https://start.codenameone.com/), build it for `musl-arm64`, and put it on the cheapest ARM server you can find.

That wraps up this week. Next Friday: a new set of features, and more help getting your app in front of the people who'll use it.
