---
title: "We Moved Our Production Cloud Off Spring Boot. Here's What Broke."
slug: we-moved-our-cloud-off-spring-boot
url: /blog/we-moved-our-cloud-off-spring-boot/
date: '2026-12-20'
author: Shai Almog
description: "The Codename One build cloud ran on Spring Boot and GraalVM. It now runs on our own backend, the one we ship to you. The cutover took the site down once, rolled back once and broke a handful of endpoints. Every failure became a fix in the runtime, a deployment went from nearly an hour to ten minutes, and the backend is now in beta."
feed_html: "<img src=\"https://www.codenameone.com/blog/we-moved-our-cloud-off-spring-boot.jpg\" alt=\"We moved our production cloud off Spring Boot\" /> Our build cloud left Spring Boot and GraalVM for our own backend. It took the site down once and rolled back once. A deployment went from nearly an hour to ten minutes, and the backend is now in beta."
series: ["release-2026-12-18"]
---

![We moved our production cloud off Spring Boot](/blog/we-moved-our-cloud-off-spring-boot.jpg)

On December 8 our site answered with a Cloudflare 522 page. The server was up. The process was running. It had simply stopped answering anyone, and I was the one who had put it there.

That was day two of moving the Codename One build cloud off Spring Boot. It's the service that has compiled, signed and delivered your apps since 2012, and for years it has been a Spring Boot application compiled with GraalVM. As of this month it runs on the Codename One backend, the same one we've been asking you to try.

If you hit an error from us in the past two weeks, this post is your explanation and my apology. It's also the reason I can now say the backend is in **beta**.

## Why touch a server that worked

Spring Boot wasn't failing us. It's a good framework, it's the most tested server stack in the Java world, and it ran our cloud for years without drama.

GraalVM native image was the part that wore us down. Our deployment pipeline (tests, a native build, a rollout) took 22 to 34 minutes on a good month. By late October it had crept to between 51 and 59. When a fix takes an hour to reach production you batch fixes, and when you batch fixes you ship bigger risks less often. Every reflection config we forgot showed up as a runtime failure in a place the tests never went.

Meanwhile we had built a server runtime of our own. It takes Spring's annotations, resolves them at build time, and compiles the result to a native Linux binary through ParparVM, the same compiler that builds your iPhone apps. We'd benchmarked it. We'd written {{< post-link path="/blog/build-linux-servers-on-a-mac" text="posts about it" >}}. We had not bet the company's main service on it.

You can't tell developers a backend is ready while your own production runs on something else. So we moved.

## What moving looked like

Most of the code didn't change shape. A controller on our backend is a controller:

{{< code-langs >}}
```java {class="cn1-no-try"}
@RestController
@RequestMapping("/notes")
public class Notes {
    private final Map<Long, Map> store =
            Collections.synchronizedMap(new LinkedHashMap<Long, Map>());
    private final AtomicLong nextId = new AtomicLong(1);

    @GetMapping("/{id}")
    public Map read(@PathVariable("id") long id) {
        return store.get(Long.valueOf(id));      // null becomes a 404
    }

    @PostMapping
    @ResponseStatus(201)
    public Map create(@RequestBody Map note) {
        long id = nextId.getAndIncrement();
        Map stored = new LinkedHashMap(note);
        stored.put("id", Long.valueOf(id));
        store.put(Long.valueOf(id), stored);
        return stored;
    }
}
```
```python
from flask import Flask, abort, jsonify, request

app = Flask(__name__)
notes = {}


@app.post("/notes")
def create_note():
    body = request.get_json()
    if not body or "text" not in body:
        abort(400)
    note = {"id": len(notes) + 1, "text": body["text"]}
    notes[note["id"]] = note
    return jsonify(note), 201


@app.get("/notes/<int:note_id>")
def read_note(note_id):
    note = notes.get(note_id)
    if note is None:
        abort(404)
    return jsonify(note)
```
{{< /code-langs >}}

The annotations are Spring's names. What's underneath is different: there's no class path scanning, no proxies and no `ApplicationContext`. The build generates the wiring as plain code, so a missing bean is a compile error. Python developers get the same server through Flask and FastAPI, which is {{< post-link path="/blog/and-now-for-something-completely-different" text="Friday's story" >}}.

The parts that did change shape were the ones leaning on Spring's ecosystem: a starter here, a library that assumes the full JDK there. Our class library is the Codename One runtime, not Java SE, and there is no starter ecosystem. Each of those was a small rewrite.

## What broke

Here's the list.

**The first deployment was rolled back.** December 7. Behavior we hadn't caught locally: HTTP/2 handling that differed from what clients expected, an older PKCS#12 encoding in signing certificates, and JSON output that drifted from the Spring version in small ways. We went back to Spring, fixed all three and went out again.

**The site went dark.** December 8, the 522. Idle WebSockets and half finished TLS handshakes were each holding a request thread while they waited for the other side. With enough slow clients, every thread was waiting and nobody was serving. The fix went into the runtime: a connection that's waiting on its peer is parked on the event loop and holds no thread at all. That's now how the server treats slow uploads, slow downloads and stalled handshakes for everyone.

**Four minutes of errors during a deployment.** December 13. The new binary crash looped at startup. The earlier rollback to Spring had quietly undone a primary key change, and our schema check refused to start against a database it didn't recognize. The check was right. The rollback procedure was wrong.

**An endpoint returned 500.** Java records used as response bodies weren't serialized by the native build. The same tests passed on the JVM. A test that passes on the JVM and fails in the native binary is the class of bug I worry about most.

**The MCP tools were dead.** A resource file was never embedded in the native binary, so every agent tool that depended on it failed until we noticed.

**One you never saw.** Under a burst of push notifications the garbage collector could freeze the process. Soak testing caught it before release.

**One slow stream held up its neighbors.** A slow connection on HTTP/2 could hold up every other request multiplexed on it. In this week's release the streams of one connection run concurrently, within a budget, and a stream over that budget is refused instead of queued. Our production picks that up on its next update, along with you.

{{< mermaid >}}
flowchart TD
    A[Soak test: GC freeze caught before release] --> B[Dec 7: first cutover, rolled back]
    B --> C[Dec 8: slow clients pin every thread, site unreachable]
    C --> D[Runtime fix: waiting connections hold no thread]
    D --> E[Dec 13: schema check crash loop, 4 minutes]
    E --> F[Stable, backend declared beta]
    F --> G[This release: HTTP/2 streams run concurrently]
{{< /mermaid >}}

Every item on that list is a bug in our runtime that our production found before yours did. It's why this beta label means something. A framework vendor that doesn't run its own framework is guessing.

## What we got

**Deployments.** The whole pipeline, from push to a restarted server, takes between 9 and 12 minutes. Against the late October runs that's about six times faster. Against a typical run from earlier in the year it's three times. Either way, a fix now reaches you in the time it takes to make coffee, and that changes how we work more than any benchmark does.

**No GraalVM.** The Linux x86 binary is cross compiled on a Mac. There's no native image configuration to maintain and no reflection metadata to forget.

**Failures moved to build time.** The mistakes that used to surface as a runtime exception in an untested corner now stop the build. That's the same closed world idea behind our mobile compiler, pointed at a server.

**One small artifact.** A single binary that carries the whole service, a sixth of the size of the one it replaced.

## The numbers, wins and losses

We still had the last Spring Boot build, so this week we put the two side by side: the service on our backend, built against this release, and the GraalVM native image from the commit just before the port. Same laptop, same endpoints, alternating runs, 64 connections over HTTP/1.1.

| | Our backend | Spring Boot on GraalVM |
|---|---|---|
| Binary | 48.5 MB | 310 MB |
| Native build | 3 minutes, 2.2 GB of RAM | 7 minutes, 14 GB of RAM |
| Boot to first response | 0.55 to 1.1 s | 3.7 to 5.2 s |
| Memory at idle | 50 MB | 330 to 350 MB |
| Peak memory under load | 1.4 to 2.1 GB | 0.9 to 1.1 GB |
| Dynamic page, requests per second | 6,000 to 7,700 | 6,100 to 6,200 |
| Static file, requests per second | 4,600 to 4,900 | 8,100 to 8,700 |

We win where a deployment lives: a binary six times smaller, a boot five to seven times faster, idle memory seven times lower, and a native build that no longer needs a workstation's worth of RAM. On dynamic pages the two are level.

Spring wins three rows. It serves static files about 1.7 times faster. Its tail latency is steadier, with a p99 two to five times lower on two of the three endpoints we tried. And under sustained load it peaked at about half our memory. Tomcat has had twenty years of tuning on exactly those paths. We've had months, and now we have a list.

Read these as a rough picture. The laptop was busy with other builds, throughput swung up to two times between rounds of the same binary, the load generator shared the machine and neither runtime was tuned.

## Should you do this?

If you run Spring Boot today and it works, no. Stay where you are. Spring Boot is good and battle tested, and a migration like ours buys a team with a healthy pipeline very little. Our own guide says the same thing.

Start something new on it, though, and the answer flips. A new service on this backend is one small binary that fits {{< post-link path="/blog/server-for-1-dollar-per-month" text="five to a $5 server" >}}, shares its types with your mobile app, and comes with REST, WebSockets, an ORM for six databases, security, scheduling, messaging, gRPC, GraphQL and observability in the box.

Know the limits before you start:

- Native builds target Linux.
- The class library is ours, so a library that needs all of Java SE won't come along.
- Kotlin isn't wired into native packaging for servers yet.
- One process runs one server. You can't start a second one, on another port say, inside the same process.

Beta means the API is settling and we run it in production ourselves. It also means we'll still break something now and then, and you'll hear about it here first.

The full reference starts at the [backend chapter](/developer-guide/#_server_side_backend) of the developer guide.

Tomorrow: {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="hand out a link and approve your beta testers later" >}}.
