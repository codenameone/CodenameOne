---
title: "Server for $1 Per Month"
slug: server-for-1-dollar-per-month
url: /blog/server-for-1-dollar-per-month/
date: '2026-12-04'
author: Shai Almog
description: "Five Codename One backends fit in 1 GB and one CPU, the size of server Linode and Hetzner rent for about $5 a month. That's a Java backend for a dollar a month per app. Start on Firebase or Supabase for free, move to your own server for a dollar when the idea works, and know exactly when it has outgrown the box."
feed_html: "<img src=\"https://www.codenameone.com/blog/server-for-1-dollar-per-month.jpg\" alt=\"A Java server for one dollar per month\" /> Five Java backends on one $5 server, 20 MB each at idle. Plus Firebase and Supabase clients, read-only transactions the build enforces, gRPC, a deterministic platformer engine, Design Import, the Code Visualizer and a language tutoring template."
series: ["release-2026-12-04"]
---

![A Java server for one dollar per month](/blog/server-for-1-dollar-per-month.jpg)

A Java backend now costs a dollar a month. Five Codename One backends run side by side in 1 GB of memory and one CPU, the size of Linode's $5 Nanode and of Hetzner's entry plans. We measured it in a container capped at exactly that. Each one idles at 20 to 23 MB of memory. Six of them served 50 active users each, and failed 3 requests out of 10,000.

Java got a reputation for being expensive to host. That reputation is deserved. Most of it comes from the JVM, and our backend doesn't ship one.

## TL;DR

- **[Most Java servers are bigger than their traffic.](#most-java-servers-are-idle)** Datadog's State of Java says 52% of Java web services handle fewer than one request per second at their busiest hour.
- **[Five backends, one $5 box.](#five-backends-one-small-box)** About 20 MB each when idle, measured with real sign-ins, screens and saves.
- **[Lambda's free tier runs out at 0.4 requests a second.](#lambda-is-a-bad-deal-once-anyone-shows-up)** A small server keeps its price when your app gets noticed. Lambda doesn't.
- **[Start at $0 with Firebase or Supabase.](#start-at-zero-with-firebase-or-supabase)** New REST clients for both, on every platform, with no native SDK.
- **[Spend money only on apps that earned it.](#spend-money-on-the-apps-that-earned-it)** The developer guide lists the exact signals that say an app has outgrown its server.

## Coming This Week

- **Saturday, December 5:** {{< post-link path="/blog/read-only-transactions-grpc-and-more" text="Faster Reads the Build Won't Let You Break, and gRPC for Your Java Backend" >}}. Read-only transactions, gRPC in all four shapes, GraphQL, IMAP and more.
- **Sunday, December 6:** {{< post-link path="/blog/build-a-side-scroller-your-server-can-verify" text="Build a Side Scroller Your Server Can Replay Frame for Frame" >}}. A fixed point platformer engine with cheat-proof leaderboards.
- **Monday, December 7:** {{< post-link path="/blog/turn-figma-sketch-and-html-into-forms" text="Turn Your Figma, Sketch or HTML Design Into Working Forms" >}}. With a workbench, or with your agent.
- **Tuesday, December 8:** {{< post-link path="/blog/review-ai-generated-code-visually" text="Review the 30,000 Lines Your Agent Wrote Without Reading Them Top to Bottom" >}}. Charts, call graphs and flowcharts, with the agent walking you through them.
- **Wednesday, December 9:** {{< post-link path="/blog/launch-a-language-tutoring-app" text="Launch Your Own Language Tutoring App With AI and Human Teachers" >}}. Lingo, a complete template.
- **Thursday, December 10:** {{< post-link path="/blog/firebase-supabase-and-twenty-new-components" text="Firebase, Supabase and Twenty New Components for Your App" >}}. Plus device and desktop services.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><a href="/blog/build-a-side-scroller-your-server-can-verify/"><img src="/blog/media-1204/platformer-hollowdeep.png" alt="Hollowdeep, an exploration platformer with a minimap" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Hollowdeep.</figcaption></figure>
<figure style="margin:0"><a href="/blog/review-ai-generated-code-visually/"><img src="/blog/media-1204/code-visualizer-graph.png" alt="The Code Visualizer change graph with new and modified classes" loading="lazy" style="width:100%;height:auto" /></a><figcaption>The change graph.</figcaption></figure>
<figure style="margin:0"><a href="/blog/turn-figma-sketch-and-html-into-forms/"><img src="/blog/media-1204/design-import-workbench.png" alt="The Design Import workbench next to the source design" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Design Import.</figcaption></figure>
<figure style="margin:0"><a href="/blog/launch-a-language-tutoring-app/"><img src="/blog/media-1204/lingo-phrase-scored.png" alt="Lingo scoring a spoken phrase word by word" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Lingo.</figcaption></figure>
</div>
{{< /guide-block >}}

## Most Java servers are idle

Datadog published its [State of Java](https://www.datadoghq.com/state-of-java/) report this year, built from the services it monitors. Three numbers from it should change how you buy servers:

- **52%** of Java web services handle fewer than one request per second at their peak hour.
- Only **7%** handle more than 100 requests per second.
- **38%** of services given 32 cores or more still handle fewer than one request per second.

Read that last one again. More than a third of the services sitting on 32 cores could be served by a single core with time to spare. Datadog is careful to say request rates aren't utilization, and they're right. But their own conclusion is that sizing practices haven't caught up, and you don't need a utilization chart to see why. A service that answers less than one request a second doesn't need a machine sized for a launch day that may never come.

Most of those services are like your app, or the app you want to build. A few hundred users. Maybe a few thousand. Real people with real needs, who open it a couple of times a day. That's not a scaling problem. That's a small business, and it deserves small business infrastructure.

## Five backends, one small box

A Codename One backend is your Java code, translated to C and compiled into one native Linux executable. There's no JVM, no warmup, and no heap sized for a worst case. It idles at about 20 MB.

We measured our sample apps on SQLite inside a container limited to 1 GB of memory and one CPU, with every simulated user signing in, opening the main screens and saving something, then pausing three to eight seconds before the next request. That pause is what real people do, and leaving it out is how benchmarks lie.

| What ran | Memory | Result |
| --- | --- | --- |
| One small backend, idle | 20-23 MB | |
| Six backends, idle | 160 MB | |
| Six backends, 50 active users each | 710 MB peak | 3 failures in 10,000 requests |
| Six backends, 100 active users each | over 1 GB | CPU saturated, one backend killed |
| One storefront, 52 stores, 1,560 products, 120 shoppers | 360 MB | product pages under 60 ms |

The test core was a fast laptop core, and a cloud host's shared core is usually slower. So we say five, not six. A few dozen users active at the same moment is an app with hundreds or thousands of installs. Five of those on a $5 server is a dollar per app.

The CPU runs out before the memory does, which is the right way around. When a box is overloaded, it gets slower before it falls over, and the guide adds a swap file so a burst turns into a slow minute instead of a killed process. I'll take a slow minute over a surprise invoice every time.

{{< mermaid >}}
flowchart LR
    I[Internet] --> C[Caddy<br/>HTTPS for every host name]
    C -->|shop.example.com| A[shop<br/>~20 MB]
    C -->|tutor.example.com| B[tutor<br/>~20 MB]
    C -->|game.example.com| G[game<br/>~20 MB]
    C -->|crm.example.com| D[crm<br/>~20 MB]
    C -->|blog.example.com| E[blog<br/>~20 MB]
    A --- AD[(shop.db)]
    B --- BD[(tutor.db)]
    G --- GD[(game.db)]
    D --- DD[(crm.db)]
    E --- ED[(blog.db)]
{{< /mermaid >}}

The setup in [Several apps on one small server](/developer-guide/#deploy-shared-server) is plain processes, not containers. Plain processes share memory, so the app that gets busy for five minutes borrows from the four that are asleep. One systemd unit file serves every app:

```ini
# /etc/systemd/system/cn1app@.service
[Service]
DynamicUser=yes
StateDirectory=%i
WorkingDirectory=/opt/%i/current
EnvironmentFile=/etc/%i/env
ExecStart=/opt/%i/current/%i
Restart=on-failure
```

Each app gets a two line environment file with its port and its database, `PORT=8081` and `DATABASE_URL=sqlite:/var/lib/shop/shop.db`. Enable it by name, `systemctl enable --now cn1app@shop`, and Caddy routes its host name and gets its certificate. Back up each SQLite file nightly with `sqlite3 ... ".backup"` and ship the copy off the machine. That's the whole operations story for an app with a thousand users.

Read paths are where a small box lives or dies, so this week read-only transactions stopped flushing before every query, and our sample backends now read only what each screen shows. That storefront row above is our Shopify clone, [Bazaar](/blog/full-shopify-clone-in-three-days/). Saturday's post covers the read-only work and why the build now refuses code that breaks it.

## Lambda is a bad deal once anyone shows up

AWS Lambda's free tier is a million requests and 400,000 GB-seconds a month. That sounds like a lot. A million requests over a 30 day month is 0.39 requests per second. Half of Datadog's Java services handle under one request per second, and that range runs right through the free tier's limit.

So let's price the box we just measured. Six backends with 50 active users each, pausing three to eight seconds between requests, is about 50 requests per second, and the box handled it with 3 failures in 10,000. Kept up all month, that's about 130 million requests. On Lambda, at AWS's published x86 rates, with a modest 512 MB Java function averaging 100 ms:

| Item | Math | Monthly |
| --- | --- | --- |
| Requests | 129M billable x $0.20 per million | $26 |
| Compute | (6.5M GB-s - 400k free) x $0.0000166667 | $101 |
| HTTP API Gateway in front | 130M x $1.00 per million | $130 |
| **Total** | | **about $257** |
| The server | | **$5** |

You won't run at peak all month, and Lambda's bill will shrink when you don't. That's the point of it. But the box's price never moves, and the box has over a hundred times the free tier's capacity sitting there waiting for the day somebody posts your app on Reddit. On Lambda, that day is an invoice. On the server, it's a slower afternoon.

I'd rather degrade performance a bit than pay for scale I don't need. If your app gets a burst, some requests get slower for a while. Nobody leaves an app over that. Plenty of indie developers have shut down an app over a cloud bill.

Lambda still has its place. Our backend ships `LambdaRuntime` for exactly that reason, and if you need to scale to zero across forty regions, use it. We support it and we still tell you not to start there. Start on a box you understand, with a price you can read.

## Start at zero with Firebase or Supabase

Before you need a server at all, you need to know whether anyone wants the app. For that phase the cheapest backend is somebody else's free tier. Codename One now talks to both Firebase and Supabase directly, over REST, on iOS, Android, desktop and the web. There's no native SDK to wire into each platform, so the same code runs everywhere.

```java {class="cn1-no-try"}
Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
supabase.from("countries").select("id,name").eq("continent", "Europe")
        .order("name", true).limit(10)
        .execute().ready(rows -> Log.p("Got " + rows.size() + " countries"));
```

Firestore works the same way, with documents, queries, batches, live snapshot listeners and resumable uploads to Firebase Storage. Supabase brings auth, Postgres queries, storage and live updates. Thursday's post covers both, along with twenty new components.

## Spend money on the apps that earned it

This is the part most "scale" advice skips. Most apps don't fail because they can't scale. They fail because nobody needed them. An indie developer should be running several cheap experiments, watching which one people come back to, and putting money only behind that one.

{{< mermaid >}}
flowchart LR
    A[Idea] --> B[Firebase or Supabase<br/>free tier, $0]
    B -->|people come back| C[Own Java backend<br/>shared $5 box, ~$1]
    B -->|nobody cares| X[Kill it, lose nothing]
    C -->|outgrew the box| D[Resize or move<br/>one app, minutes]
{{< /mermaid >}}

The developer guide spells out the signals in [Knowing when an app has outgrown it](/developer-guide/#deploy-shared-server). Move something when any of these holds for days, not minutes:

- Load stays above 0.7 at the busy hour on a one CPU server.
- CPU steal stays above 10%, which means the host itself is short.
- Available memory stays under 150 MB, or the server swaps at the busy hour.
- An app has requests waiting for a database connection.
- The kernel has killed a process.

A five minute cron script in the guide logs every one of those per app, so you know which app grew. When one grows, move that one: lower the DNS time to live a day ahead, stop it, copy its database file, start it on the new server. A minute of downtime. When they all grow, resize the box, which every provider does in minutes with the same address and disk.

That's the order of operations I'd want if I were starting today. Pay real money only once your users are paying you.

### The fine print

SQLite writes one transaction at a time, and five apps on one box is one machine that can fail. For the apps in this post that's the right trade: a nightly backup and a one minute restore beat a cluster nobody needs. When one app needs several servers behind a load balancer, the same code runs on PostgreSQL or MySQL, and the guide covers that move too. The backend's class library is the Codename One runtime rather than all of Java SE, so not every server library on Maven Central will translate. What you get in exchange is the 20 MB.

## More This Week

### Faster reads, enforced by the build

`@Transactional(readOnly = true)` now skips the flush that runs before every query. The catch with read-only transactions has always been that SQLite ignores the flag, so code that writes by mistake passes every test and fails on the first PostgreSQL deployment. The build now follows every call a read-only method makes through your code and fails when it can reach a write operation:

```text
@Transactional(readOnly = true) CartService.view reaches a write, which
PostgreSQL and MySQL reject in a read-only transaction: ... Mark the method
read-write, or call the write through a REQUIRES_NEW method.
```

The same release adds gRPC in all four call shapes, server and client, generated from your `.proto` files, plus GraphQL handlers, `@PreAuthorize` expressions compiled to plain Java, Argon2 and `scrypt` password hashes, IMAP, POP3 and DKIM, and Flyway undo and callbacks. Saturday's {{< post-link path="/blog/read-only-transactions-grpc-and-more" text="article" >}} has the details.

### A platformer engine that never uses a float

`com.codename1.gaming.platformer` is a new 2D and 2.5D side scroller engine in core. It's deterministic: 16.16 fixed point math, a fixed 60 ticks per second and a seeded random generator. That's what lets the server replay a player's run tick for tick from 10 bits of input per frame and reject a fake high score. Levels are plain text you can read:

```text
"............................=======.....H.................H...",
"................=====...................H#################H...",
"######################.......##########.............########..",
"######################^^^^^^^##########.............########^^",
```

<video controls playsinline preload="metadata" poster="/blog/media-1204/platformer-06-replay-ghost-race-phone.jpg" style="width:100%;max-width:420px;height:auto;display:block;margin:16px auto" aria-label="Racing a recorded ghost run on a phone"><source src="/blog/media-1204/platformer-06-replay-ghost-race-phone.mp4" type="video/mp4"><a href="/blog/media-1204/platformer-06-replay-ghost-race-phone.mp4">Download the ghost race video</a>.</video>

Sunday's {{< post-link path="/blog/build-a-side-scroller-your-server-can-verify" text="article" >}} explains why we built a second game engine next to the gaming API, and shows the four games built on it.

### Design files become forms

`mvn cn1:import-design` turns a Figma link, a `.fig` or Sketch file, a PSD, an SVG or a React or HTML prototype into a Codename One form: a generated base class, a subclass you own, a stylesheet and a unit test. You review it in a workbench, or let your agent drive the same steps through MCP tools. Monday's {{< post-link path="/blog/turn-figma-sketch-and-html-into-forms" text="article" >}} walks through it.

<video controls playsinline preload="metadata" poster="/blog/media-1204/design-import-tour.jpg" style="width:100%;height:auto;display:block;margin:16px auto" aria-label="A tour of Design Import"><source src="/blog/media-1204/design-import-tour.mp4" type="video/mp4"><a href="/blog/media-1204/design-import-tour.mp4">Download the Design Import tour</a>.</video>

### Review agent code with pictures

Your agent just changed 120 files. `mvn cn1:visualize` opens a window that shows where the change is, which methods matter most, and a before and after flowchart of each one. Click Ask on any box or line and your agent explains it right there, step by step. Tuesday's {{< post-link path="/blog/review-ai-generated-code-visually" text="article" >}} shows a real review.

![The Code Visualizer highlights view with before and after flowcharts](/blog/media-1204/code-visualizer-highlights.png)

### Lingo, a tutoring business in a template

Lingo is a language learning app with an AI tutor that can run on the phone, pronunciation scored word by word, teachers who publish courses and teach live classes, and certificates anyone can verify. It's a template in the Initializr, MIT-0 licensed. Wednesday's {{< post-link path="/blog/launch-a-language-tutoring-app" text="article" >}} has the tour.

### Firebase, Supabase and twenty components

Besides the cloud clients, core gained `SwipeDeck`, `SlideToConfirm`, `CreditCardField`, `CountryPicker`, `RatingBar`, `Confetti`, `StepFlow` and thirteen more components, plus battery, brightness, permissions, picture in picture, casting, Apple Pay and Google Pay, marker clustering on maps, and a system tray and global hotkeys on the desktop. Thursday's {{< post-link path="/blog/firebase-supabase-and-twenty-new-components" text="article" >}} has the list.

### A cleaner skins menu, with 49 devices built in

The simulator's skins menu used to be a pile. It's now grouped into Phone, Tablet, Watch and Desktop, and ships 49 device skins out of the box: 10 iPhones, 10 Android phones, 5 foldables, 10 iPads, 10 Android tablets and 4 watches, plus Mac, Windows and Linux desktop frames. Every skin is drawn in code from the device's screen size, density, cutout, safe areas and hinge, so there's nothing to download and nothing to go stale. Your own skins and the Skin Designer sit right under the built-in groups.

### StoreKit 2, opt-in

iOS and Mac builds can now use StoreKit 2 with one build hint:

```properties
codename1.arg.ios.storeKit2=true
```

Your purchase code doesn't change. `Purchase` and the callbacks you already use work as before, and two new callbacks report Ask to Buy approvals and refunds. Transactions are verified on the device, and one isn't finished until its receipt is saved. One thing does change: `Receipt.getOrderData()` becomes a signed JWS transaction instead of the old base64 receipt, and Apple's deprecated `verifyReceipt` endpoint rejects it. If your server validates receipts that way, move it to JWS or App Store Server API verification first. Commerce accepts both already. Apple adds new features only to StoreKit 2, so plan on turning it on.

## Go prove something

You don't need a cluster to find out whether your idea is good. You need a free tier, a $5 server and the discipline to put money only behind what people use. Java is a great language for that, as long as nobody makes you pay for a JVM sized for a launch day that hasn't happened.

Generate a backend project from the [Initializr](https://start.codenameone.com/), point your agent at our [llms.txt](/llms.txt), and ship five ideas this month for less than the price of a coffee. Tomorrow: {{< post-link path="/blog/read-only-transactions-grpc-and-more" text="faster reads and gRPC" >}}.
