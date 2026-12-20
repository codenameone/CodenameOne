---
title: "How Codename One Wins, and What It Costs"
url: /how-we-win/
description: "The design choices behind the numbers on our comparison pages: a closed world, a garbage collector and lightweight widgets. What each one gains, what it gives up, measured against Rust, Flutter, SwiftUI, Electron, Qt and others."
keywords: ["Codename One performance", "closed world optimization", "garbage collector vs Rust", "lightweight widgets", "cross-platform tradeoffs"]
---

Our [comparison pages](/vs/) put Codename One beside 116 frameworks. On most of the measured ones it comes out smaller, starts faster and holds less memory, and on some it loses. Neither result is luck. Each follows from three choices we made years ago and kept making: we compile a closed world, we manage memory with a garbage collector, and we draw our own widgets.

Every choice has a price. This page names the choices, shows the measurements where they pay off and the ones where they cost us, and links to the harnesses so you can run them yourself.

## A closed world

When Codename One builds your application, it sees all of it: your code, the framework and every library you added, as bytecode. Nothing is loaded later. There's no class loader, no reflection that can reach a class by a name computed at run time, and no plugin that arrives after the build. The translator turns the whole program into C, and the C compiler and linker optimize it as one unit.

Knowing the whole program lets the build remove what nothing calls. A method no path reaches is gone, and so is a class no code names. Your application ships the part of the framework it uses, not the framework.

{{< vs-chart id="hello-world-native" vs="graalvm-native-image" >}}

The same rule makes the apps small. A Codename One list app is a 2.0 MB APK on Android, against 15.7 MB for Flutter and 18.7 MB for React Native, because neither of those can tell which part of its engine an app will touch, so both ship all of it. On the desktop the same app is 7.9 MB unpacked, against 276.5 MB for Electron.

{{< vs-chart id="desktop-footprint" vs="electron" >}}

A closed world also means one party answers for the whole stack. The VM, the garbage collector, the widgets, the HTTP server and the ORM are all ours, in one repository, built and tested together. A bug at the boundary between two of them is our bug, and we fix it in one place. The same holds for security: a Codename One server pulls in no third-party runtime package at all, where a hello-world Actix server resolves 138 of them, each with its own maintainers and its own release history.

{{< vs-chart id="supply-chain" vs="actix-web" >}}

**What it costs: third parties.** A library that loads classes by name, spins bytecode at run time or depends on the JVM's internals doesn't run here, and we don't try to make it. Fewer third-party libraries work out of the box than on the JVM, Node.js or Python, and the ones that do work are the ones that stay inside the subset the translator can see. We cover more ourselves instead: the framework ships its own networking, storage, JSON, ORM, crypto, charts, maps and media. When something is missing, the answer is usually to add it to the framework, not to pull it in.

## A garbage collector

Codename One manages memory with a concurrent garbage collector. Allocating an object is cheap, and freeing it happens later, on the collector's own thread, many objects at a time. A language that frees each object as it goes, like Rust, pays for every allocation and every release at the moment it happens.

When a program allocates a lot, that difference decides the result. We ran the same workloads in idiomatic safe Rust and in Java on Codename One, with identical checksums. Creating short-lived objects took Codename One a sixth of Rust's time, and building strings less than half. Deep recursion went the other way: Rust took two thirds of our time, because its call frames are cheaper than ours.

{{< vs-chart id="rust-allocation" vs="rust" >}}

The same effect shows up in a server. In a JSON service under full load, Codename One served 379,900 requests a second against 290,200 for Rust's axum, at a lower p99 latency.

{{< vs-chart id="embedded-json-peak" vs="axum" >}}

**What it costs: memory, and some CPU.** A collector frees memory later, so a program holds more of it at any moment. Over the whole workload run, Codename One peaked at 298 MB of resident memory against Rust's 55 MB, more than five times as much, while finishing sooner and spending less CPU time.

{{< vs-chart id="rust-cost" vs="rust" >}}

A collector also works on its own thread, so wall time and total CPU time are different budgets. In the JSON service at rest, Codename One held 9.2 MB against axum's 1.6 MB. Beside Actix in the orders benchmark, at the same steady 200 requests a second, Codename One used 2.7% of a core against Actix's 1.5%. The collector buys faster allocation and better latency, and pays in memory and in background CPU time.

{{< vs-chart id="embedded-json-footprint" vs="axum" >}}

Against runtimes that carry a full virtual machine, the trade comes out the other way: Codename One's collector is small and its heap starts small, so it holds far less than the JVM, Node.js or Python. The memory cost is real against Rust, C++ and Qt, which free memory as they go. Qt idles at 27.3 MB on the desktop against our 40.4 MB, and the whole gap is our object heap and thread stacks.

## Lightweight widgets

Codename One draws its own widgets. A button is not a `UIButton` on iOS and an Android `Button` on Android. It's a component our framework lays out and paints, with a native theme that makes it look and behave like the platform's own: iOS 27 on iOS, Material on Android, each desktop's conventions on the desktop.

Drawing our own widgets is what makes one codebase behave the same everywhere. A layout that works on Android works on iOS, the web, the desktop and the watch, pixel for pixel, because the same code draws it. You get one API for the whole UI, and it's better than the lowest common denominator of five native toolkits: every component works on every platform, and you can subclass and repaint any of them. Our screenshot tests compare the same screens on every target for exactly that reason.

It's also part of why the apps start fast and stay small. There's no bridge to a native view tree to cross, and no second UI runtime to ship.

{{< vs-chart id="ios-runtime" vs="swiftui" >}}

**What it costs: the last native pixel.** A widget we draw matches the platform's look closely, not exactly, and when Apple or Google changes a control, our theme follows in a later release rather than on the day the OS ships. SwiftUI uses the system's own controls, so it gets every new behavior for free and its binary is tiny, because the framework lives in iOS. On iPhone it held 54 MB after the filter test against our 82 MB. Where a screen needs the real platform control, a map, a web view, a video player or a system picker, Codename One embeds the native component as a peer, so you can still have one.

## Choosing with the tradeoffs in view

These choices favor applications and services that you build and own end to end, that need to run on many platforms, start quickly and stay small, and that care about one behavior everywhere more than about each platform's newest control on day one. They work against a project that depends on a large set of third-party libraries written for the JVM's dynamic features, a service where every megabyte of memory costs more than CPU time and latency, or an app that must be pixel-identical to one platform's system controls.

Every number on this page comes from a harness in our repository, and every comparison page lists the cases we lose. Start with the [comparison index](/vs/) or the pages for [Rust](/vs/codename-one-vs-rust/), [Flutter](/vs/codename-one-vs-flutter/), [SwiftUI](/vs/codename-one-vs-swiftui/) and [Electron](/vs/codename-one-vs-electron/).
