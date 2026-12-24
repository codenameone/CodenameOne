---
title: "We Looked at 116 Competitors and Here's Why We're Better"
slug: we-looked-at-116-competitors
url: /blog/we-looked-at-116-competitors/
date: '2026-12-25'
author: Shai Almog
description: "We compared Codename One with 116 frameworks, engines and platforms, built the same app or service in 42 of them, and published every number and the code behind it. We lead on more rows than we trail against all 116, and 99 of them don't beat us on a single row. Here's where we win, where we lose, and the part of the job none of them do."
feed_html: "<img src=\"https://www.codenameone.com/blog/we-looked-at-116-competitors.jpg\" alt=\"We looked at 116 competitors\" /> 116 competitors, 1,751 verdicts, 42 of them benchmarked side by side. Where Codename One wins on mobile, desktop, servers and games, where it loses, and the half of the job nobody else does."
series: ["release-2026-12-25"]
---

![We looked at 116 competitors](/blog/we-looked-at-116-competitors.jpg)

A Codename One app on Android is 2.0 MB. The same app in Flutter is 15.7 MB, in React Native 18.7 MB. Our desktop app takes 7.9 MB on disk and Electron's takes 276.5 MB. A small service of ours idles in 6.2 MB of memory and the same one on Spring Boot in 161.7 MB.

Those are four rows out of 1,751. Over the past few weeks we compared Codename One with **116** frameworks, engines, languages and platforms, everything we could think of that you might pick instead of us. We're ahead on 1,063 rows, level on 663 and behind on 25.

**We lead on more rows than we trail against every one of the 116. Against 99 of them, we don't trail on any.**

![Verdicts by group: Codename One ahead, level or behind in each of ten groups of competitors](/blog/media-1225/verdicts-by-group.svg)

And that's only the half of the job the others do too. The second half starts when the code works: finding out who wants the app, getting it seen, getting it into stores, getting paid, and getting users to bring their friends. None of the 116 takes you through it.

## TL;DR

- [**How we tested**](#how-we-tested): the same app or service in 42 of them, on the same machine, with the code public.
- [**Mobile**](#mobile): smaller, faster to start and lighter than Flutter and React Native.
- [**Desktop**](#desktop): 35 times smaller than Electron, and it starts five times faster.
- [**Servers**](#servers): twice the throughput of Micronaut on the same service, in an eighteenth of the memory.
- [**Games**](#games): the fastest median step of four engines in our latest run. No consoles yet.
- [**Web, Python, embedded, native toolchains and low code**](#everything-else-we-measured).
- [**The 25 rows we lose**](#the-25-rows-we-lose), all of them, and who wins each.
- [**What none of the 116 do**](#what-none-of-the-116-do): take an app from an idea to paying users.
- [**All 116, one by one**](#all-116-one-by-one).

## Coming This Week

It's nearly January, and this is the year your app gets some traction. So this week's posts are a plan, one step a day. Each step uses something we just shipped.

- **Saturday**: {{< post-link path="/blog/find-out-who-wants-your-app" text="Find Out Who Wants Your App Before You Build It" >}}. A free launch page where visitors can tap a prototype made from your mockup.
- **Sunday**: {{< post-link path="/blog/why-nobody-installs-your-app" text="Why Nobody Installs Your App, and What to Fix" >}}. Daily search ranks, and one funnel from the store impression to the purchase.
- **Monday**: {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="Be the Only Choice in a Small Store" >}}. One release to dozens of stores, billing included, and invites that multiply each install.
- **Tuesday**: {{< post-link path="/blog/build-a-browser-extension" text="Build a Browser Extension That Runs in Safari Too" >}}. A new platform, and one I never expected us to have.
- **Wednesday**: {{< post-link path="/blog/see-every-screen-your-agent-broke" text="See Every Screen Your Agent Broke" >}}. Your screens before and after a change, with the line of code behind each difference.
- **Thursday**: {{< post-link path="/blog/python-on-your-iphone-kotlin-on-your-server" text="Python on Your iPhone, Kotlin on Your Server" >}}. Codename One Instant runs Python, the backend speaks Kotlin, plus a map for anyone who's new here.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,220px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-1225/launchpad-step3-prototype.png" alt="A launch page with a playable prototype in a phone" loading="lazy" style="width:100%;height:auto" /><figcaption>Saturday: a launch page people can play with.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/aso-funnel-leak.png" alt="The biggest leak card of the store funnel" loading="lazy" style="width:100%;height:auto" /><figcaption>Sunday: where you lose people.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/extension-guide-1.png" alt="A guide from a browser extension pointing at a button on a page" loading="lazy" style="width:100%;height:auto" /><figcaption>Tuesday: your app, on someone else's page.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/ui-diff-screens.png" alt="UI diff showing two versions of a screen" loading="lazy" style="width:100%;height:auto" /><figcaption>Wednesday: every screen, before and after.</figcaption></figure>
</div>
{{< /guide-block >}}

## How we tested

A vendor's comparison page is usually a table with green checks on one side. We wanted one a competitor's own engineers could check.

- **We built the thing.** For 42 of the 116 we wrote the same app or service in both, ran them on the same machine and compared medians, in most cases from interleaved rounds. A list app on Android and iOS, a window with 1,000 records on Linux, an orders service, a 2D simulation.
- **We read the docs for the rest.** Each fact carries its source and the date we read it.
- **Equal is equal.** If both tools do the job, the row is level, even where we like our way better. That's why 663 rows are gray.
- **Compare bars within a chart.** Both sides of a chart always ran under the same conditions, and some of those machines were busy with other work. A quiet machine gives everyone better absolute numbers.
- **The harnesses are public**, in [`scripts/compare`](https://github.com/codenameone/CodenameOne/tree/master/scripts/compare), next to the [data behind each page](https://github.com/codenameone/CodenameOne/tree/master/docs/website/data/compare). If you maintain one of the 116 and we got something wrong, [open an issue](https://github.com/codenameone/CodenameOne/issues). A better number for you is a better benchmark for us.

One reason explains most of the results. We compile the **whole program**, your code and the framework together, to native code, and leave out what nothing calls. There's no engine, browser or virtual machine to ship beside it. (On Android the app runs on the system's own runtime, and in a browser it's JavaScript.) [How Codename One wins, and what it costs](/how-we-win/) covers the design and its price.

## Mobile

![Six mobile measurements of the same list app: size, start, memory and scrolling on Android, size and start on iOS](/blog/media-1225/mobile.svg)

This is the group with the famous names, so here are the details for one app, a list with 1,000 rows, built in each toolkit.

**Flutter.** Our APK is 2.0 MB and Flutter's is 15.7. We start in 296 ms and it starts in 760. Idle, we hold 27.2 MB and it holds 76.6. While scrolling, 9.5% of our frames are slow, against 40.1%. All of that comes from an emulator, with both apps on the same one.

You might say we wrote a bad Flutter app. So we took one Google wrote. We compiled the **Flutter Gallery**, from its own Dart source, with Codename One. It started in 395 ms instead of 1,247, used 46 MB instead of 79, and its code took 4.7 MB instead of 20.6. We came out ahead on all 26 size, start and memory measurements.

**React Native.** It starts about as fast as we do, 310 ms, and scrolls a little better, with 8.0% slow frames. Then it needs 18.7 MB of download, and after you apply 50 filters it holds 136.6 MB against our 35.2.

**Jetpack Compose** is Google's own toolkit for one platform, and the APK is smaller than ours: 1.1 MB. We match or beat it on start, memory, and scrolling. Compose's [default minimum](https://developer.android.com/jetpack/androidx/releases/compose-ui) is Android 6 now, and ours is Android 4.4, so we reach phones it left behind. Our app also runs on an iPhone.

**SwiftUI** is part of iOS, so its app is 0.3 MB to our 12.0. We start faster in the simulator, 732 ms to 902. It can't leave Apple's platforms.

**Kotlin Multiplatform** with Compose: we ran the same Compose source through both in the iOS simulator. A recomposition took 4.58 ms with us and 19.24 with JetBrains' own runtime, and a scroll frame 4.04 ms against 17.03. Written in Java against our own API, the recomposition drops to 1.49.

Then there's what you get before you add a package:

![A grid of 26 features against ten other frameworks, showing which are built in, official packages, third party or missing](/blog/media-1225/capabilities.svg)

All 26 are built in on our side. The closest framework, Qt, has 12, Electron has 9, and Flutter has 1. Every square that isn't built in is a package you choose and keep up to date, code you write for each platform, or something you can't get.

## Desktop

Everyone hates how heavy desktop apps got. We built the same window, with 1,000 records, in nine toolkits:

![Installed size and idle memory of one desktop app in nine toolkits](/blog/media-1225/desktop.svg)

**Electron** needs 276.5 MB of disk and 260.4 MB of memory to show a list. We need 7.9 and 40.4. Cold, it starts in 973 ms and we start in 189.

**Tauri** is the usual answer to that, and its download is smaller than ours, 4.1 MB. That's because the browser is already on the machine. Open the app and the browser loads: 288.7 MB idle, more than Electron, and a cold start of 1,124 ms.

**Qt** is the one to respect here. It uses less memory than we do, 27.3 MB, and takes 56 MB on disk. You write it in C++, and you add most of that feature list yourself.

**Swing and JavaFX** take 58.8 and 66.2 MB, because a Java runtime ships with them. If you have one of those apps, we can probably compile it: drop the sources in, and the same code becomes a native app without a JVM, on phones too.

## Servers

![Requests per second and idle memory for the same service on eight server stacks](/blog/media-1225/server-load.svg)

Start with the Java stacks. For one small service we answered 112,587 requests a second. Micronaut, the fastest of the others here, answered 55,450 and Spring Boot 27,136. We idle at 6.2 MB. The best of the native images needs 38.0, and Spring Boot on the JVM needs 161.7. We start in 34 ms, and it takes 4.9 seconds.

The Java server that gave us a real fight is **Vert.x**. In a separate test we read an order 165,731 times a second to its 112,365, and it beat us on creating them, 66,934 to 59,745.

So we went looking for a harder fight. This is an orders service that keeps its orders in memory, on two cores and 128 MB, against Rust, Go and .NET compiled ahead of time:

![Reading, listing and creating orders against Actix, Go and ASP.NET Core, and creating them again with a third core](/blog/media-1225/server-orders.svg)

At 8 connections we read an order 252,772 times a second. Actix, in Rust, manages 151,403, ASP.NET Core 120,014 and Go 100,170. We list 100 orders faster than all three. Against Go's Gin, in a separate run, we were ahead in all nine cells.

**Creating an order is about tradeoffs.** Actix frees memory as each request ends, and that suits a server that mostly writes. On two cores it creates 179,199 orders a second to our 94,094. We gave our cores to reads and lists, because that's what most services do all day, and the garbage collector gets a thread of its own. With only two cores, that thread competes with the requests.

So give the server a third core. Now we create **133,217** orders a second to Actix's 129,635. We read 354,426 to its 132,844, and we list 14,972 to its 12,302. That's all three at 8 connections, on the hardware the design is meant for.

Push it to 64 connections and Actix's trade pays off on writes again, and it edges past us on single reads, while we stay ahead on lists. We could hand one of our request threads to the collector to smooth out the writes. We measured that too: it takes 28% off our reads and a third off our lists. We'll keep the reads.

Then count what comes along. A hello world on Actix pulls in **138** third-party packages, each with its own maintainers and its own bad days. Our server has zero.

## Games

The last time we ran our game benchmark, the simulation step was our weak spot. So we fixed the compiler.

The test moves 1,000, 5,000 and 20,000 rectangles, and finds the ones that touch. Each step creates a small object per rectangle, which is how people write games and what garbage collectors hate. Our compiler now sees that these objects never leave the method and keeps them out of the heap. After its first step, the loop allocates nothing. It's the same source, a few weeks apart:

| Rectangles | Median step before | Median step now |
|---|---:|---:|
| 1,000 | 0.35 ms | 0.05 ms |
| 5,000 | 0.90 ms | 0.305 ms |
| 20,000 | 5.33 ms | 2.245 ms |

That was a run of its own, on a different day, so its numbers differ from the chart below. For the chart we ran the engines with no frame cap, in interleaved rounds:

![Median step, slowest step, cold start and size against libGDX, Godot and Bevy](/blog/media-1225/game.svg)

**Our median step was the fastest of the four at every size and in every round**, ahead of Bevy, which is Rust, and well ahead of libGDX and Godot with C#. We used 37 to 43 MB of memory, a third of the lightest rival's or less. The game is 7.1 MB. Bevy's is 40.0.

This is a simulation of rectangles on a software renderer, on a busy machine, so it measures the engine loop under pressure and says nothing about how a shader looks. On an earlier, quieter run Bevy's median at 20,000 was 1.10 ms, below our 1.40 here, so on an idle machine this one is still open. And our worst step is too slow: 149 ms at 20,000 objects, against 84 for Bevy and Godot, and 155 at 5,000, where Bevy needs 24. That's the next thing we're going after.

**We don't ship to retail consoles.** If your plan depends on PlayStation, Nintendo Switch or Xbox, choose Unity, Godot, GameMaker or MonoGame today. It's a real gap, and it holds back what we want to do in games. What works now is Steam, including the Steam Deck, and Xbox in Developer Mode for testing. Retail support needs agreements with the platform holders, and we're working toward it.

If your game is for phones, the browser, desktops, TVs and Steam, one Java, Kotlin or Python project reaches all of them.

## Everything else we measured

**Web and hybrid (13).** No losses, and this group needs explaining, because a web UI is a special case for us. We have two ways into a browser:

- **The JavaScript port** compiles your whole app, toolkit and renderer included. It takes the app you already have to the browser. It isn't designed to compete with React or Angular on a web page, so we didn't measure it against them.
- **The web engine** is for websites. Our server renders HTML pages, and [htmx](https://htmx.org/) updates them in place. That's what we put next to React and Angular, and it gets a lot of its advantage from htmx: there's hardly any JavaScript to download. The page is 22 KB and responds in 9 ms. React ships 72 KB and takes 28 ms, Angular 74 KB and 33.

So your website isn't the same source file as your phone app. You write its pages as HTML, and share the language, the data classes, and the logic behind them.

We did measure the JavaScript port where it's the right comparison, a complete app in the browser. It's 1,212 KB, smaller than Blazor's 1,535, and on a slow phone connection it's ready for input two seconds sooner. On a fast one Blazor is ready 50 ms before us.

**Python (13).** A compiled Python program starts in 6.1 ms and holds 4.5 MB. CPython takes 18.1 ms and 6.6 MB. On the AWFY suite we run in 9% of CPython's time and PyPy runs in 13%. Kivy, BeeWare and Flet put an interpreter in your app, and we compile it.

**Embedded and kiosks (9).** A gauge cluster draws its first frame in 46 ms and holds 18 MB. Slint does it in 45 ms and 23 MB, Qt in 73 and 23, and a Chromium kiosk in 717 ms and 398 MB.

**Native toolchains (9).** A native hello world is 0.39 MB with us and 8.18 MB with GraalVM. Against Rust, we allocate short-lived objects six times faster and build strings twice as fast, while Rust starts sooner and wins on long recursion. The whole suite took us 21.6 seconds and Rust 25.0. Rust got there in 55 MB of memory and we used 298.

**Low code (5).** FlutterFlow, OutSystems, Mendix, Power Apps and AppSheet get you a first screen quickly. The hard screen is outside the box, and the app lives on their platform. We have no losses in this group, and an agent now writes the first screen anyway.

## The 25 rows we lose

They fall into five piles. A row sums up several measurements, so a single number can go the other way inside a row we call level or ahead. Qt's memory on the desktop, the idle memory of Go and ASP.NET Core in the orders test and Vert.x's writes are the ones to know about.

| What | Rows | Who beats us |
|---|---:|---|
| **App or binary size** | 8 | Jetpack Compose, SwiftUI, Tauri, Slint, Actix, Gin, Go, Go's net/http |
| **Memory** | 5 | Actix, Go, Rust, Axum, SwiftUI |
| **Cold start** | 3 | Axum, Bevy, Rust |
| **Game consoles** | 6 | Unity, Godot, GameMaker, MonoGame, Defold, libGDX |
| **Slowest frame in a game** | 3 | Bevy, Godot, libGDX |

Drawing our own UI isn't on that list, and it never will be. We chose it, and it's one of the best reasons to pick us. Your app looks the way you designed it on every device, an OS update can't rearrange it, and you test one screen instead of one per platform. When you want a native view, a map, a video player or a control you wrote in Swift or Kotlin, you add it to the layout like any other component.

Consoles need agreements. The rest is engineering, and we like engineering. The game step was on this list last time.

## What none of the 116 do

Put the benchmarks away for a moment. Suppose you pick any tool in the table below, and your app works. What now?

You need a landing page, so you subscribe to a waitlist service. You need to know what people search for, so you buy a keyword tool. You need screenshots in nine languages, an analytics product, a crash reporter, a referral service, a subscription backend, a push provider and a script that uploads to the stores. Each has an SDK, an account, a price and a privacy policy.

That last one deserves a closer look, because every one of those SDKs hands your users to another company. Take OneSignal, the usual pick for push:

- It keeps user data [indefinitely on paid plans](https://documentation.onesignal.com/docs/en/data-questions.md), until you delete it. On the free plan it waits for 18 months of inactivity.
- Its [privacy policy](https://onesignal.com/privacy_policy) lists IP addresses and, where the user allows it, precise location among the data its mobile SDK collects. It says the information may be used to match a person across browsers, phones, tablets, and set-top boxes.
- For years it paid for the free plan by [sharing anonymized data with advertisers](https://onesignal.com/blog/onesignal-will-no-longer-share-data-with-advertisers/). It says it stopped. By then, apps on the free plan had already shared theirs.

And what a vendor keeps, a vendor can lose. In November 2025 an attacker [exported customer data from Mixpanel](https://openai.com/index/mixpanel-incident/), and OpenAI had to write to its own users about it. Your users never heard of these companies. They installed your app, and you're the one who answers for it.

We charge developers for a seat, so your users aren't the product. Our analytics collects nothing until the user agrees, by category. It drops full IP addresses, and deletes old data by itself, after 30 days on Basic and 180 on Pro. Crash reports are scrubbed of email addresses on the device, before they're sent. When someone taps an invitation and never installs, we collect nothing about them.

Some of our competitors cover a piece. Expo uploads to the App Store and Google Play. FlutterFlow does too, and it makes screenshots for the review. Firebase has analytics, crash reports and tester signup. Unity has analytics and can run your ad campaigns.

**Not one of the 116 takes you the whole way**, from a page that tests the idea to a friend's invite three months after launch. We do, in one place, on one account, from the command line:

{{< mermaid >}}
flowchart TB
    A[Test the idea: launch page and prototype] --> B[Build it: one codebase, every platform]
    B --> C[Beta testers from the waitlist]
    C --> D[Listing: screenshots and copy in every language]
    D --> E[Release: 18 stores uploaded for you, more prepared]
    E --> F[Get found: search ranks and store funnel]
    F --> G[Get paid: subscriptions in each store]
    G --> H[Grow: invites, push and reviews]
    H --> E
{{< /mermaid >}}

| The job | What you'd usually add | With Codename One |
|---|---|---|
| Launch page, waitlist and referrals | [Prefinery](https://prefinery.com/pricing), from $39 a month | Free |
| A prototype on that page | A design tool and a developer | Free |
| Beta tester signup | A form and a spreadsheet | Free |
| Purchase and subscription server | [RevenueCat](https://www.revenuecat.com/pricing), 1% of revenue from $2,500 a month | Every plan, up to a sales volume, no percentage |
| Store screenshots | [AppScreens](https://appscreens.com/pricing), free for one project, then from $8.25 a month | Free, made by your agent |
| Store submission | Scripts you maintain | Basic for test tracks, Pro for production |
| Search ranks | A keyword tool | Basic |
| App analytics | [Mixpanel](https://mixpanel.com/pricing), priced by events | Basic, custom events in Pro |
| Crash reports | [Sentry](https://sentry.io/pricing), free for one user, then from $26 a month | Pro, filed as GitHub issues |
| Funnel from store to purchase | Two products and a spreadsheet | Pro |
| Invites with attribution | [Branch](https://www.branch.io/pricing), quoted on request | Pro |
| Push | [OneSignal](https://onesignal.com/pricing), free to start, then from $19 a month | Basic |

**Basic is $25 a month and Pro is $85**, billed yearly, per developer. The price doesn't change when you release a second app or when the first one takes off. The [pricing page](/pricing/) has the limits of each plan.

An agent can write an app in an afternoon. Everyone's agent can. What's scarce is an app somebody wants, that they can find, that keeps working. Since all of this runs from a command line and an MCP server, you can hand that part to the agent as well: have it run the experiment, read the result and propose the next one.

## More This Week

### Test the idea before you build it

Launchpad turns a mockup into a prototype people can tap, on a hosted page with a waitlist. Make two and let strangers choose.

```bash
mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch
mvn cn1:launchpad-publish
```

Here's [a live one](https://cloud.codenameone.com/launch/quantum-office):

![A live launch page made with Launchpad](/blog/media-1225/launch-quantum-desktop.png)

Saturday's post has the full recipe, including how to launch a second and a fifth time: {{< post-link path="/blog/find-out-who-wants-your-app" text="Find Out Who Wants Your App Before You Build It" >}}. It continues where {{< post-link path="/blog/i-see-dead-apps" text="I See Dead Apps" >}} stopped.

### Find out where you lose people

The cloud checks your search rank on the App Store and Google Play each day, and draws one funnel from the store impression to the purchase inside your app.

![The store funnel from impressions to a purchase](/blog/media-1225/aso-funnel-chart.png)

```text
[INFO]   Biggest leak: Product page views -> Downloads 20% (target 35%):
         Lead with the screenshot that shows the outcome.
```

What each leak means, and what to change first: {{< post-link path="/blog/why-nobody-installs-your-app" text="Why Nobody Installs Your App, and What to Fix" >}}.

### Be where your rivals aren't

The console now covers 41 channels. 18 upload automatically, two get a pull request, 14 get a kit you upload and seven are next. The automatic ones include the App Store, Google Play, Samsung, Huawei, Amazon, the Microsoft Store, winget, Homebrew, and Steam. One APK can sell through each Android store's own billing:

```properties
codename1.arg.android.billing.stores=huawei,samsung,rustore
```

Being the only good app in a small store beats any ad you can afford, and four users who tell their friends beat four hundred who don't: {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="Be the Only Choice in a Small Store" >}}.

### A new platform: the browser itself

You can write a browser extension in Codename One now. The popup is an ordinary `Form`, the background code is Java, and one project covers Chrome, Edge, Firefox, and Safari on the Mac and the iPhone. An extension can do what no web app can: read another tab, point at a button on it, and walk the user through a process.

![A guide from a browser extension walks the user through a page](/blog/media-1225/extension-guide-2.png)

This wasn't on my list for the year, or the next one. How we ended up here: {{< post-link path="/blog/build-a-browser-extension" text="Build a Browser Extension That Runs in Safari Too" >}}.

### See what the agent did to your screens

`mvn cn1:ui-diff` captures your screens before and after a change and names the CSS rule or class behind a change. There are no reference images to maintain.

![UI diff with both versions of a screen and the list of changes](/blog/media-1225/ui-diff-screens.png)

With the Code Visualizer for the code and DB Studio for the database and the ORM, it answers the three questions you have about work you didn't type yourself. It also writes a page you can attach to each pull request: {{< post-link path="/blog/see-every-screen-your-agent-broke" text="See Every Screen Your Agent Broke" >}}, with a video.

### Python on a real iPhone, without a build

Codename One Instant, our iPhone and iPad app that runs your project directly, now runs Python. Write it on the phone, or push it from your computer:

```bash
mvn compile cn1:push -Dcn1.push.lan
```

New versions come out most weeks, so [join the beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y) and update. If you're new to Codename One, start with this one: {{< post-link path="/blog/python-on-your-iphone-kotlin-on-your-server" text="Python on Your iPhone, Kotlin on Your Server" >}}.

### Kotlin on the server

```kotlin
@RestController
class Orders(private val prices: Prices) {
    @PostMapping("/orders")
    fun place(@RequestBody order: OrderRequest): OrderReply =
        OrderReply(order.item, order.quantity, order.note, prices.unit(order.item) * order.quantity)
}
```

Data classes, `suspend` handlers and `Flow`, compiled into one native executable. It came with a faster request path and an ORM fix that turned 25 queries into 3. The full story is in Thursday's post: {{< post-link path="/blog/python-on-your-iphone-kotlin-on-your-server" text="Python on Your iPhone, Kotlin on Your Server" >}}.

### Tell old versions to update

An app can now find out that a newer version is live, and ask or require the user to install it. You set the policy in the console, for each store, without a new build:

{{< code-langs >}}
```java {class="cn1-no-try"}
AppUpdates.check(info -> {
    if (info.getLevel() >= AppUpdates.LEVEL_AVAILABLE) {
        updateBadge.setVisible(true); // a tap calls AppUpdates.openStore()
    }
});
```
```python
from java.com.codename1.system import AppUpdates


def on_update_info(info):
    if info.getLevel() >= AppUpdates.LEVEL_AVAILABLE:
        update_badge.setVisible(True)  # a tap calls AppUpdates.openStore()


AppUpdates.check(on_update_info)
```
{{< /code-langs >}}

Or call `AppUpdates.enforce()` and let it show the prompts. Analytics shows which store each install came from, so you can see where your best users find you. Monday's post covers both.

### Apple's new age questions

From January 12, 2027, Apple wants every app to say whether it shares users' locations with each other and whether it's for dating. Put the answers next to your store listing, and the push sends them:

```properties
# common/cn1-metadata/apple/age_rating.properties
sharedLocation=false
datingAndRelationships=false
```

It takes a minute today. In the middle of a release in January it will take longer. Answer for what your app does, because either one can change its rating.

### A new Initializr

The [Initializr](/initializr/) asks four questions in order now: language, starting point, project, build tool. Python projects got the most attention, with their own starters and a preview of the app you'll get. We redesigned it with the same {{< post-link path="/blog/ai-built-uis-that-dont-look-ai-built" text="design skills" >}} your agent gets in a new project.

### And also

- **Faster web rebuilds.** The JavaScript build now translates only what you changed.
- **Fixes all over** the backend, the JavaScript port and accessibility.

## Start the year with a list

If you have an app that deserves more users, or an idea you haven't dared to start, here's January:

1. **Week 1.** Put up a launch page with a prototype. Send it to ten strangers.
2. **Week 2.** Track five search terms, and rewrite the first screenshot around what people type.
3. **Week 3.** Connect two stores your rivals ignore.
4. **Week 4.** Ask happy users to invite a friend. Read the funnel, and fix its worst step.

Then do it again in February. Most apps die because this list never gets written.

The framework is free and open source, and a project from the [Initializr](/initializr/) is all you need to start.

## All 116, one by one

![One bar for each of the 116 competitors, showing the rows where Codename One is ahead, level and behind](/blog/media-1225/scorecard-116.svg)

Each name links to a page with the rows, the sources and the benchmarks. The [comparison hub](/vs/) lets you search them.

**Cross-platform mobile**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [.NET MAUI](/vs/codename-one-vs-dotnet-maui/) | 13 | 7 | 0 | - |
| [Avalonia UI](/vs/codename-one-vs-avalonia/) | 4 | 10 | 0 | - |
| [B4X](/vs/codename-one-vs-b4x/) | 6 | 6 | 0 | - |
| [Delphi FireMonkey](/vs/codename-one-vs-delphi-firemonkey/) | 7 | 7 | 0 | - |
| [Dioxus](/vs/codename-one-vs-dioxus/) | 9 | 8 | 0 | - |
| [Flutter](/vs/codename-one-vs-flutter/) | 8 | 8 | 0 | - |
| [Kotlin Multiplatform](/vs/codename-one-vs-kotlin-multiplatform/) | 7 | 9 | 0 | - |
| [Lynx](/vs/codename-one-vs-lynx/) | 10 | 5 | 0 | - |
| [NativeScript](/vs/codename-one-vs-nativescript/) | 12 | 3 | 0 | - |
| [OpenFL](/vs/codename-one-vs-haxe-openfl/) | 6 | 9 | 0 | - |
| [Qt](/vs/codename-one-vs-qt/) | 7 | 13 | 0 | - |
| [React Native](/vs/codename-one-vs-react-native/) | 17 | 5 | 0 | - |
| [Skip](/vs/codename-one-vs-skip/) | 15 | 3 | 0 | - |
| [Solar2D](/vs/codename-one-vs-solar2d/) | 6 | 8 | 0 | - |
| [Uno Platform](/vs/codename-one-vs-uno-platform/) | 4 | 9 | 0 | - |
| [Valdi](/vs/codename-one-vs-valdi/) | 13 | 4 | 0 | - |

**Platform-native toolkits**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [AppKit](/vs/codename-one-vs-appkit/) | 15 | 2 | 0 | - |
| [GTK](/vs/codename-one-vs-gtk/) | 9 | 4 | 0 | - |
| [Jetpack Compose](/vs/codename-one-vs-jetpack-compose/) | 13 | 8 | 1 | Release app size |
| [SwiftUI](/vs/codename-one-vs-swiftui/) | 15 | 6 | 2 | Release app size; Memory after filtering |
| [WinUI 3](/vs/codename-one-vs-winui/) | 13 | 4 | 0 | - |
| [WPF](/vs/codename-one-vs-wpf/) | 14 | 3 | 0 | - |

**Desktop UI**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [Dear ImGui](/vs/codename-one-vs-imgui/) | 7 | 8 | 0 | - |
| [Eclipse SWT](/vs/codename-one-vs-swt/) | 11 | 5 | 0 | - |
| [egui](/vs/codename-one-vs-egui/) | 8 | 8 | 0 | - |
| [Electron](/vs/codename-one-vs-electron/) | 14 | 5 | 0 | - |
| [Fyne](/vs/codename-one-vs-fyne/) | 9 | 9 | 0 | - |
| [GPUI](/vs/codename-one-vs-gpui/) | 9 | 7 | 0 | - |
| [iced](/vs/codename-one-vs-iced/) | 9 | 7 | 0 | - |
| [JavaFX](/vs/codename-one-vs-javafx/) | 11 | 7 | 0 | - |
| [JUCE](/vs/codename-one-vs-juce/) | 8 | 6 | 0 | - |
| [Lazarus](/vs/codename-one-vs-lazarus/) | 9 | 6 | 0 | - |
| [Neutralinojs](/vs/codename-one-vs-neutralinojs/) | 11 | 6 | 0 | - |
| [Swing](/vs/codename-one-vs-swing/) | 12 | 7 | 0 | - |
| [Tauri](/vs/codename-one-vs-tauri/) | 11 | 7 | 1 | Release app size |
| [Wails](/vs/codename-one-vs-wails/) | 11 | 5 | 0 | - |
| [Windows Forms](/vs/codename-one-vs-winforms/) | 14 | 3 | 0 | - |
| [wxWidgets](/vs/codename-one-vs-wxwidgets/) | 12 | 4 | 0 | - |

**Server frameworks**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [Actix Web](/vs/codename-one-vs-actix-web/) | 6 | 4 | 2 | Server memory; Deployable size |
| [ASP.NET Core](/vs/codename-one-vs-aspnet-core/) | 3 | 8 | 0 | - |
| [Axum](/vs/codename-one-vs-axum/) | 5 | 3 | 2 | Server cold start; Server memory |
| [Django](/vs/codename-one-vs-django/) | 2 | 5 | 0 | - |
| [Dropwizard](/vs/codename-one-vs-dropwizard/) | 3 | 4 | 0 | - |
| [Eclipse Vert.x](/vs/codename-one-vs-vertx/) | 3 | 4 | 0 | - |
| [FastAPI](/vs/codename-one-vs-fastapi/) | 7 | 4 | 0 | - |
| [Firebase](/vs/codename-one-vs-firebase/) | 1 | 6 | 0 | - |
| [Gin](/vs/codename-one-vs-gin/) | 5 | 5 | 1 | Deployable size |
| [Go net/http](/vs/codename-one-vs-go-net-http/) | 4 | 6 | 1 | Deployable size |
| [Helidon](/vs/codename-one-vs-helidon/) | 2 | 5 | 0 | - |
| [Jakarta EE](/vs/codename-one-vs-jakarta-ee/) | 2 | 5 | 0 | - |
| [Javalin](/vs/codename-one-vs-javalin/) | 4 | 3 | 0 | - |
| [Ktor](/vs/codename-one-vs-ktor/) | 2 | 5 | 0 | - |
| [Micronaut](/vs/codename-one-vs-micronaut/) | 6 | 5 | 0 | - |
| [NestJS](/vs/codename-one-vs-nestjs/) | 5 | 6 | 0 | - |
| [Node.js and Express](/vs/codename-one-vs-nodejs-express/) | 7 | 4 | 0 | - |
| [Quarkus](/vs/codename-one-vs-quarkus/) | 6 | 5 | 0 | - |
| [Ruby on Rails](/vs/codename-one-vs-rails/) | 3 | 4 | 0 | - |
| [Spring Boot](/vs/codename-one-vs-spring-boot/) | 6 | 5 | 0 | - |
| [Supabase](/vs/codename-one-vs-supabase/) | 2 | 6 | 0 | - |

**Game engines**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [Bevy](/vs/codename-one-vs-bevy/) | 9 | 9 | 2 | Cold start; Slowest simulation step in a minute |
| [Cocos Creator](/vs/codename-one-vs-cocos/) | 9 | 7 | 0 | - |
| [Defold](/vs/codename-one-vs-defold/) | 8 | 7 | 1 | Game consoles |
| [GameMaker](/vs/codename-one-vs-gamemaker/) | 5 | 8 | 1 | Game consoles |
| [Godot](/vs/codename-one-vs-godot/) | 10 | 8 | 2 | Game consoles; Slowest simulation step in a minute |
| [libGDX](/vs/codename-one-vs-libgdx/) | 10 | 8 | 2 | Game consoles; Slowest simulation step in a minute |
| [MonoGame](/vs/codename-one-vs-monogame/) | 8 | 6 | 1 | Game consoles |
| [Unity](/vs/codename-one-vs-unity/) | 3 | 11 | 1 | Game consoles |

**Web and hybrid**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [Angular](/vs/codename-one-vs-angular/) | 17 | 4 | 0 | - |
| [Apache Cordova](/vs/codename-one-vs-cordova/) | 9 | 8 | 0 | - |
| [Blazor](/vs/codename-one-vs-blazor/) | 13 | 4 | 0 | - |
| [GWT](/vs/codename-one-vs-gwt/) | 11 | 4 | 0 | - |
| [Ionic and Capacitor](/vs/codename-one-vs-ionic-capacitor/) | 12 | 6 | 0 | - |
| [J2CL](/vs/codename-one-vs-j2cl/) | 12 | 3 | 0 | - |
| [JPro](/vs/codename-one-vs-jpro/) | 13 | 4 | 0 | - |
| [Kotlin/JS and Kotlin/Wasm](/vs/codename-one-vs-kotlin-js/) | 11 | 4 | 0 | - |
| [Leptos](/vs/codename-one-vs-leptos/) | 12 | 4 | 0 | - |
| [Progressive web apps](/vs/codename-one-vs-pwa/) | 9 | 7 | 0 | - |
| [React](/vs/codename-one-vs-react/) | 17 | 4 | 0 | - |
| [Vaadin](/vs/codename-one-vs-vaadin/) | 13 | 3 | 0 | - |
| [Yew](/vs/codename-one-vs-yew/) | 13 | 3 | 0 | - |

**Python application frameworks**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [BeeWare](/vs/codename-one-vs-beeware/) | 8 | 9 | 0 | - |
| [Chaquopy](/vs/codename-one-vs-chaquopy/) | 11 | 3 | 0 | - |
| [CPython](/vs/codename-one-vs-cpython/) | 9 | 8 | 0 | - |
| [Flet](/vs/codename-one-vs-flet/) | 6 | 11 | 0 | - |
| [Kivy](/vs/codename-one-vs-kivy/) | 5 | 11 | 0 | - |
| [Mojo](/vs/codename-one-vs-mojo/) | 12 | 4 | 0 | - |
| [NiceGUI](/vs/codename-one-vs-nicegui/) | 10 | 7 | 0 | - |
| [Nuitka](/vs/codename-one-vs-nuitka/) | 9 | 7 | 0 | - |
| [Pyodide](/vs/codename-one-vs-pyodide/) | 10 | 4 | 0 | - |
| [PyPy](/vs/codename-one-vs-pypy/) | 11 | 6 | 0 | - |
| [PySide and PyQt](/vs/codename-one-vs-pyside/) | 5 | 10 | 0 | - |
| [Streamlit](/vs/codename-one-vs-streamlit/) | 13 | 4 | 0 | - |
| [Tkinter](/vs/codename-one-vs-tkinter/) | 10 | 7 | 0 | - |

**Java to native toolchains**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [C++](/vs/codename-one-vs-cpp/) | 12 | 2 | 0 | - |
| [Go](/vs/codename-one-vs-go/) | 10 | 10 | 2 | Server memory; Deployable size |
| [GraalVM Native Image](/vs/codename-one-vs-graalvm-native-image/) | 11 | 7 | 0 | - |
| [J2ObjC](/vs/codename-one-vs-j2objc/) | 13 | 2 | 0 | - |
| [Multi-OS Engine](/vs/codename-one-vs-multi-os-engine/) | 13 | 2 | 0 | - |
| [OpenJDK with jlink and jpackage](/vs/codename-one-vs-openjdk-jlink/) | 13 | 6 | 0 | - |
| [RoboVM and MobiVM](/vs/codename-one-vs-robovm/) | 11 | 5 | 0 | - |
| [Rust](/vs/codename-one-vs-rust/) | 14 | 9 | 2 | Server cold start; Server memory |
| [Swift on Android and Windows](/vs/codename-one-vs-swift-cross-platform/) | 5 | 9 | 0 | - |

**Embedded and kiosk UI**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [Altia](/vs/codename-one-vs-altia/) | 7 | 5 | 0 | - |
| [Android Open Source Project](/vs/codename-one-vs-aosp/) | 11 | 1 | 0 | - |
| [Chromium kiosk](/vs/codename-one-vs-chromium-kiosk/) | 10 | 5 | 0 | - |
| [Embedded Wizard](/vs/codename-one-vs-embedded-wizard/) | 11 | 1 | 0 | - |
| [flutter-pi](/vs/codename-one-vs-flutter-pi/) | 14 | 2 | 0 | - |
| [Kanzi](/vs/codename-one-vs-kanzi/) | 8 | 4 | 0 | - |
| [LVGL](/vs/codename-one-vs-lvgl/) | 12 | 3 | 0 | - |
| [Slint](/vs/codename-one-vs-slint/) | 7 | 10 | 1 | Release app size |
| [TouchGFX](/vs/codename-one-vs-touchgfx/) | 13 | 1 | 0 | - |

**Low-code and app builders**

| Compared with | Ahead | Level | Behind | Where they beat us |
|---|---|---|---|---|
| [AppSheet](/vs/codename-one-vs-appsheet/) | 10 | 3 | 0 | - |
| [FlutterFlow](/vs/codename-one-vs-flutterflow/) | 10 | 7 | 0 | - |
| [Mendix](/vs/codename-one-vs-mendix/) | 12 | 4 | 0 | - |
| [Microsoft Power Apps](/vs/codename-one-vs-power-apps/) | 10 | 4 | 0 | - |
| [OutSystems](/vs/codename-one-vs-outsystems/) | 10 | 5 | 0 | - |

## A final word

When we started this comparison, Codename One wasn't as good as it is now.

Our first run of that orders test created 22,338 orders a second. Today it's 94,094, on the same two cores and 128 MB. The game step that Bevy used to beat is the fastest in our latest run. We fixed both because we stood next to somebody better and didn't like the view.

It has always worked that way for us. Each time we took Codename One to a new platform, or measured it against another competitor, we learned how their choices shaped their product, and where we could improve by following their lead.

Codename One is a far better product thanks to this work, and we intend to keep it that way. We'll keep measuring.

With 1,751 rows, we probably got something wrong. If you spot it, tell us in the [issue tracker](https://github.com/codenameone/CodenameOne/issues), the [discussion forum](https://github.com/codenameone/CodenameOne/discussions) or the comments below. We'll fix the page, and if you're right about the product too, we'll fix that.

Tomorrow: {{< post-link path="/blog/find-out-who-wants-your-app" text="Find Out Who Wants Your App Before You Build It" >}}.
