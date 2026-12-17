---
title: "And Now for Something Completely Different"
slug: and-now-for-something-completely-different
url: /blog/and-now-for-something-completely-different/
date: '2026-12-18'
author: Shai Almog
description: "Python is now a first class language in Codename One. Write an app, a Flask server or a command line tool in Python, and it compiles to a native binary for iOS, Android, desktop, the web and Linux servers. No interpreter ships. On the AWFY benchmark suite the result runs about 30% faster than PyPy in less memory. This post covers how it works, why Python goes through Java source on its way to C, and what the compiler refuses."
feed_html: "<img src=\"https://www.codenameone.com/blog/and-now-for-something-completely-different.jpg\" alt=\"And now for something completely different: Python\" /> Python is a first class language in Codename One. pip install, write Python, ship a native binary to iOS, Android, desktop, web and servers. Faster than PyPy, in less memory, with no interpreter in the box."
series: ["release-2026-12-18"]
---

![And now for something completely different: Python](/blog/and-now-for-something-completely-different.jpg)

For fourteen years this blog has been about Java, and for the last few about Kotlin too. So without further ado:

```bash
pip install codenameone
cn1 new hello && cd hello
cn1 run
```

That's a Python project. `cn1 build ios` turns it into a native iPhone app. The same project builds for Android, Mac, Windows, Linux and the web, and it doesn't stop at phones and desktops: watches, TVs, cars, embedded boards and real-time devices are targets too. There's no interpreter inside any of them, no bundled CPython, no WebView. Your Python is compiled ahead of time into the same native code our Java apps get.

It's also fast. On the AWFY benchmark suite, thirteen unmodified Python programs, the native binary takes 9% of CPython's time. PyPy takes 13%. We use less memory than PyPy while doing it.

Consider it an early Christmas present. It took months to wrap, and a few of you already shook the box.

## TL;DR

- [**Python is a first class language**](#python-all-the-way-down): apps, servers and command line tools, from `pip install` to the App Store. [Getting started](/python/getting-started/).
- [**Native speed**](#faster-than-pypy-in-less-memory): about 30% faster than PyPy on AWFY, in less memory. A hello world starts in 6 ms and takes 4.5 MB.
- [**Flask and FastAPI**](#flask-compatibility) compile to a native server: 2.7 times the throughput of CPython with gunicorn and 8 workers, in 30% of the memory.
- [**Java and Python in one project**](#python-inside-your-java-project): drop Python into a Maven or Gradle project, call it from Java, call Java from it.
- [**The website speaks Python**](#the-site-speaks-python-now): flip the switch in the header and the guide, the samples and this blog's listings lead with Python.
- [**It's strict**](#nobody-expects-the-strict-compiler): some code CPython accepts is a compile error here. That's by design.
- [**Your app on a real iPhone in seconds**](#your-app-on-a-real-iphone-in-seconds): Codename One Instant pushes a project to a phone over Wi-Fi. No Apple account, no certificate, no build.

## Coming This Week

- **Saturday**: {{< post-link path="/blog/run-your-app-on-an-iphone-in-seconds" text="Run Your App on a Real iPhone in Seconds" >}}. Edit, push, and your project is running on a real iPhone seconds later. No Apple account, no certificate, no cable, no cloud. The beta is open today.
- **Sunday**: {{< post-link path="/blog/we-moved-our-cloud-off-spring-boot" text="We Moved Our Production Cloud Off Spring Boot" >}}. It hurt for two weeks. A deployment went from nearly an hour to ten minutes.
- **Monday**: {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="Hand Out a Link, Approve Your Beta Testers Later" >}}. Beta signup for TestFlight and Google Play, in every plan.
- **Tuesday**: {{< post-link path="/blog/vibe-code-3d-apps-that-compile" text="Vibe Code 3D Apps That Compile" >}}. A three.js shaped API, so your agent already knows it.
- **Wednesday**: {{< post-link path="/blog/your-own-support-chat-in-app-and-on-the-web" text="Your Own Support Chat, in the App and on the Web" >}}. A support desk that lives inside your app, can see what your user sees, and keeps every conversation in your own database.
- **Thursday**: {{< post-link path="/blog/ai-built-uis-that-dont-look-ai-built" text="AI Built UIs That Don't Look AI Built" >}}. New agent skills, a UI lint and a prompt injection guard.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,150px),1fr));gap:14px;align-items:start;margin:24px 0">
<figure style="margin:0"><a href="/blog/run-your-app-on-an-iphone-in-seconds/"><img src="/blog/media-1218/instant-pushed.png" alt="A project pushed from a computer running on an iPhone inside Codename One Instant" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Saturday: pushed to a real iPhone.</figcaption></figure>
<figure style="margin:0"><a href="/blog/hand-out-a-link-approve-beta-testers-later/"><img src="/blog/media-1218/beta-tester-signup.png" alt="The beta tester signup page on a phone" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Monday: the beta signup page.</figcaption></figure>
<figure style="margin:0"><a href="/blog/vibe-code-3d-apps-that-compile/"><img src="/blog/media-1218/scene-gallery.png" alt="A 3D scene with a metallic torus knot, instanced cubes, shadows and fog" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Tuesday: 3D with a three.js shaped API.</figcaption></figure>
<figure style="margin:0"><a href="/blog/your-own-support-chat-in-app-and-on-the-web/"><img src="/blog/media-1218/support-chat.png" alt="The support chat inside an app" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Wednesday: support chat in your app.</figcaption></figure>
<figure style="margin:0"><a href="/blog/ai-built-uis-that-dont-look-ai-built/"><img src="/blog/media-1218/tools-gamebuilder-editor-after.png" alt="The Game Builder editor after the UI rules were applied" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Thursday: UIs that pass the lint.</figcaption></figure>
</div>
{{< /guide-block >}}

## Python all the way down

If you're a Python developer and you've never heard of us: Codename One is an open source framework that has shipped native apps from one codebase since 2012. Think Flutter, but far more extensive, portable, robust, mature and performant, and not nearly as much of a dead parrot. One screen behaves the same on an iPhone, an Android tablet, a Mac, a browser and a watch. Until now that codebase had to be Java or Kotlin.

Here's a whole app:

```python
from java.com.codename1.ui import Form, Button, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout


def main():
    form = Form("Hello", BoxLayout.y())
    name = TextField("", "Your name")
    out = Label("Hello, world!")

    def on_greet(event):
        out.setText(f"Hello, {name.getText().strip()}!")
        form.revalidate()

    button = Button("Greet")
    button.addActionListener(on_greet)
    form.add(name).add(button).add(out)
    form.show()


main()
```

Those `from java.com.codename1.ui import ...` lines are the whole bridge. Every Codename One class is imported that way, and so is any Java class in your project. Where the API wants a listener you pass a plain function, as `on_greet` is passed above.

You can also subclass. `Component` is a Java class, and this is a Python class that extends it and paints itself:

```python
from java.com.codename1.ui import Component, Form
from java.com.codename1.ui.layouts import BorderLayout


class HiWorld(Component):
    def paint(self, g):
        g.setColor(0xff0000)
        g.fillRect(self.getX(), self.getY(), self.getWidth(), self.getHeight())
        g.setColor(0xffffff)
        g.drawString("Hi World", self.getX(), self.getY())


hi = Form("", BorderLayout())
hi.add(BorderLayout.CENTER, HiWorld())
hi.show()
```

{{< guide-block >}}
<figure style="margin:24px auto;max-width:260px"><img src="/blog/media-1218/python-hiworld.png" alt="A red screen with the words Hi World drawn by a custom component" loading="lazy" style="width:100%;height:auto" /><figcaption>The component above, filling a form.</figcaption></figure>
{{< /guide-block >}}

The project is a Python project. You need Python 3.9 or newer and nothing else. The first build fetches its own toolchain into `~/.codenameone` and leaves your `JAVA_HOME` alone. Configuration lives where you expect it:

```toml
[project]
name = "my-app"
version = "1.0"
requires-python = ">=3.9"
dependencies = []

[tool.codenameone]
package = "com.example.myapp"
display-name = "My App"
main = "main"
```

Dependencies in that list come from PyPI and are pinned in `python.lock`. Then:

```bash
cn1 run                      # the simulator
cn1 run --debug              # breakpoints on Python lines
cn1 build ios --release      # signed, from our build cloud, no Mac needed
cn1 build android --local    # or on your own machine
cn1 build linux --local --board rpi5
```

Breakpoints land on Python lines and stack traces name `util.py:7`. IntelliJ and VS Code attach to the simulator as they would to any JVM.

And it's the full platform, not a mobile toy: iOS, Android, native Mac, Windows and Linux executables with no runtime to install, the browser, a Raspberry Pi with or without a display, Linux servers and command line tools.

## Faster than PyPy, in less memory

Python has two worlds. CPython is slow and everything runs on it. PyPy is fast, heavy, and slow to warm up.

We're a closed world compiler. The build sees your whole program and every package in it at once, so it knows which functions are reachable, what shape each class has, and where an `int` is really an `int`. It's why this works:

![AWFY run time of each program relative to CPython for PyPy and Codename One](/blog/media-1218/python-awfy-time.svg)

That's the AWFY suite in a Linux arm64 container, with CPython 3.14 as the baseline and PyPy 7.3.20 beside us. Each program runs ten iterations inside one process, and the clock covers the whole process.

**That setup favors PyPy.** Ten iterations give its JIT time to warm up and then spread that cost thin, and they bury what a precompiled binary does best, which is running at full speed from the first instruction. The geometric mean is 0.13 for PyPy and 0.09 for us anyway. We win clearly on CD, Json, List, NBody, and Queens, and PyPy pulls level on Bounce and DeltaBlue.

Run something once, the way most scripts and requests run, and the gap is wider. PyPy's first CD iteration takes 554 ms and its tenth 137. Ours take 145 and 132.

![AWFY peak memory of each program on CPython, PyPy and Codename One](/blog/media-1218/python-awfy-rss.svg)

Memory, as a geometric mean: 52.6 MB against PyPy's 71.6. We're lower on 8 of the 13 programs and higher on the allocation heavy ones (CD, DeltaBlue, Storage). CPython is lower than both of us at 16.9 MB. Reference counting and a small interpreter are frugal, and they're also why it takes eleven times as long.

A native binary shows most at startup:

![Startup wall time and peak footprint on CPython, PyPy, GraalPy and Codename One](/blog/media-1218/python-startup.svg)

A hello world starts in 6.1 ms and peaks at 4.5 MB. CPython needs 18.1 ms and 6.6 MB, PyPy 16.5 ms and 21.9 MB. For a command line tool that's the whole user experience.

### What about Nuitka, Cython, mypyc and Codon?

Python has a row of compilers already. We haven't benchmarked against them yet. This is new, and a number I ran last week isn't one I'd publish. So here's the design difference instead.

- **Nuitka** compiles your program to C and links it against CPython. Everything works because the interpreter's runtime is still in there, which is also why the speedup is modest.
- **Cython** and **mypyc** compile modules into extensions that CPython loads. They speed up the part you point them at. The rest of the program and the deployment stay CPython.
- **Codon** drops CPython, compiles ahead of time and goes after real speed. That's the family we belong to. We made the same trade: a strict subset in exchange for performance.

Where we part from Codon is everything around the compiler. Your Python calls Java and Kotlin classes directly, and they call yours. The output isn't only a Linux or Mac executable. It's an iPhone app, an Android app, a Windows program, a page in the browser and a server. And it arrives with a platform that has been shipping apps for fourteen years: the UI toolkit, the device APIs, the build cloud and the libraries.

Before you rewrite a slow Python service in another language, compile it with this. It takes an afternoon to find out. Every script and every raw number behind these charts is in the repository under `scripts/python-bench`, and the [guide](/python/developer-guide/) walks through each one, including the cases we lose.

## Flask compatibility

When we built our server backend for Java, we gave it the API of Spring, the framework Java developers already know, so their code would look familiar from the first line. We wanted the same for Python developers, so the backend speaks Flask and FastAPI. You write the framework you know:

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


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
```

`cn1 new hello-server --kind server`, then `cn1 build`, and `./dist/hello-server` is one executable. `app.run()` lands on our native HTTP server. SQLAlchemy talks to SQLite, PostgreSQL, MySQL, and MariaDB. Jinja templates compile. FastAPI brings WebSockets.

![Requests per second of the Flask sample behind gunicorn with 8 workers against Codename One](/blog/media-1218/python-flask-fair-rps.svg)

That's a Flask to-do service under 30 seconds of load. We gave CPython and PyPy the production setup, gunicorn with 8 workers, because comparing against bare `app.run()` (699 requests a second) would be a cheap shot. They both land near 9,300 requests a second. The compiled server does 27,117. Capped at 128 MB it still does 25,619, in 30% of CPython's memory and 12% of PyPy's. The thing you deploy is 35 MB. A CPython image for the same service is 82 MB.

## Python inside your Java project

If you're one of our Java developers, you don't have to pick a side. Put Python sources in `common/src/main/python`, or point the import at an existing project:

```bash
mvn cn1:import-python-project -Dsource=/path/to/my-python-app
```

Gradle picks up `src/main/python` by itself. From then on the two languages are one program. Python calls Java by importing it. Java calls Python like this:

```java {class="cn1-no-try"}
PyModule pricing = Py.importModule("pricing");
Object total = Py.call(Py.getattr(pricing, "total"), cart);
```

Why would a Java developer want that? Because the library you need is on PyPI. A document converter, an SDK for some API, a parser somebody spent five years getting right. It's now a dependency of your iPhone app.

## Native methods are written in Java, not C

Here's where Python developers should sit down. A lot of PyPI is C wearing a Python coat. We can't load a `.so` built for CPython, and we don't try.

The import finds every compiled module in a package and writes a Java class for it with one stub per function the package uses. You fill the stubs in, in Java:

```java {class="cn1-no-try"}
new NativeModule("markupsafe._speedups")
        .function("escape", args -> Escapes.html(String.valueOf(args[0])))
        .install();
```

That's a "C extension" on Codename One. It's memory safe, it runs on every platform we target with no cross-compiler, and you can step through it in a debugger. Most C extensions are small accelerators, so the Java is usually short, and often it's one call into an API we already have. Packages that guard their accelerator with `try: ... except ImportError:` need nothing; the pure Python path runs, compiled.

We did this work up front for the packages people reach for first. The build carries its own Java backed versions of pieces of `numpy`, `pandas`, `PIL`, `lxml`, `pydantic`, `cryptography`, `yaml`, `requests` and `httpx`, among others.

The same trick hides code that can't be compiled. A file called `cn1-python.properties` reaches into any package without editing it:

```properties
remove=mytool.cli._tools_from_code
replace=mytool.rows._compile_code
```

`remove=` leaves a function out, and it raises if anything calls it. `replace=` keeps the function and swaps its body for Java you write. That's how a package that `exec`s a string in one corner of its command line still ships in your app.

The limit is real: a package that is mostly C, `scipy` or `torch`, isn't coming along. Not this year.

## Nobody expects the strict compiler

Python's charm is that everything is negotiable at run time. Any object can grow an attribute. Any class can be rebuilt on the fly. Any string can become code. An interpreter pays for that flexibility on every single operation, whether you use it or not.

We don't negotiate. If the build reaches one of these, it fails:

- `eval` or `exec` of a string, or an import by a computed name. There's no compiler in your app to run it.
- `getattr`, `setattr` and friends with a name computed at run time. That's reflection.
- A class with no fixed layout, such as one assembled at run time.
- `sys.settrace` and `sys.setprofile`. There's no interpreter loop to hook.
- Assigning to `__class__` after an object exists.

The error lists every offending place at once, with file and line, and ends with the line that fixes it. Code nothing reaches is never compiled, so a package's unused command line can do whatever it likes.

This is a departure from every other Python implementation, and I'd make it again. Our first version was flexible. It ran nearly anything, it was slow, and we couldn't tell why, because every operation went through the same generic path and the cost was smeared across the whole program. Once classes had a compiled layout and methods were sealed, typed code called typed code directly, fields stopped being boxed, and the profiler started pointing at actual problems.

Your side of the bargain is small. Annotate the hot path (`int`, `float`, `str`, lists of them, classes with `__slots__`) and it compiles to typed code. Leave annotations off and it still compiles and runs. The compiler sees the whole program, so it infers most types by itself. Where it can't work one out, that value takes the generic path, which works and is slower.

## A very silly architecture

Now the part that makes compiler people wince.

{{< mermaid >}}
flowchart LR
    P[Python source] --> T[Whole program transpiler]
    T --> J[Java source]
    J --> B[Java bytecode]
    B --> V[ParparVM]
    V --> C[C source]
    C --> N[Native binary: iOS, Mac, Windows, Linux, servers]
    B --> A[Android]
    B --> W[JavaScript for the browser]
    B --> S[JVM: simulator and debugger]
{{< /mermaid >}}

Python becomes Java source. Java becomes bytecode. The bytecode becomes C. C becomes your binary. That's four languages for a hello world.

Wouldn't it make more sense to compile Python straight to native code? No.

- **Java compatibility would be gone.** Python and Java share one object model here. A Python class extends a Java class, a Java method takes a Python list. Two compilers would mean a bridge between two worlds, and bridges are where performance and bugs live.
- **Native code in Java would be gone.** You'd be back to writing C for every platform.
- **The simulator would be gone.** You debug Python on a JVM with breakpoints, the component inspector and the network monitor, because at that point it is JVM code.
- **Android would be gone.** Android runs bytecode. We'd need a second backend for the largest phone platform on earth.

And performance is much better this way, which surprised me too. Lowering Python to Java source makes every gap in type inference visible. A boxed integer is a line of Java you can read. The generated Java also runs on an ordinary JVM, which is how the simulator works, so we pointed standard Java profilers at it. They showed exactly where a value fell back to `Object`. We fixed the inference there, and the native code improved with it. A direct Python to machine code compiler hides those same mistakes inside its own intermediate form, where only its authors can find them.

## What got ported

Most of our demos and templates now have a Python edition, eleven so far: the games Ledge, Skirmish, Dash and Papercut, the card game Tells, the chat app Parley, the Bastion dashboard, Slate for bookings, Fieldline for field work, Lingo for language learning and the Plaza social feed. Each comes with its backend.

```bash
cn1 new mygame --template ledge
cn1 new --list-templates
```

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,150px),1fr));gap:14px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-1218/ledge-python-level.png" alt="Ledge, a platform game, running from its Python edition" loading="lazy" style="width:100%;height:auto" /><figcaption>Ledge.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/lingo-today.png" alt="Lingo, a language learning app" loading="lazy" style="width:100%;height:auto" /><figcaption>Lingo.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/plaza-feed-latest.png" alt="Plaza, a social feed" loading="lazy" style="width:100%;height:auto" /><figcaption>Plaza.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/slate-book-slots.png" alt="Slate, a booking app showing available slots" loading="lazy" style="width:100%;height:auto" /><figcaption>Slate.</figcaption></figure>
</div>
{{< /guide-block >}}

Not everything moved. It's a lot of code and we ran out of time before we ran out of demos, so the rest is Java only for now. The [Python demos page](/python/demos/) has the current list.

## The site speaks Python now

There's a language switch in the header of this site. Flip it to Python and you're on the [Python home](/python/), with a Python edition of the [developer guide](/python/developer-guide/), a Python API reference and Python getting started pages. Flip it on any page and you land on that page's counterpart.

The guide isn't a translation somebody will forget to update. Of its 1,243 code samples, 1,224 have a Python twin that CI compiles on every change. The rest render in Java and say so. Chapters about Maven and Gradle simply aren't in the Python edition.

This blog follows the switch as well. From today, a post with code shows it in Java, Kotlin and Python where all three apply, and the language you picked comes first.

## What about other languages?

Python is the first language we've given center stage since Java.

Kotlin has been a peer of Java here for years. Compose code from a Kotlin Multiplatform module builds as a Codename One app. There's a Dart path, and an experimental layer that runs Unity's C# scripts. Those exist for compatibility: you have code, we run it.

Python is different because it's where we can give the most. Python developers have never had a good road to the App Store, and they've accepted a slow runtime as the price of a pleasant language. We can remove both problems at once, so Python gets the full treatment: its own tooling, its own guide, its own half of the website.

Will there be others? If you want one, tell us. Demand is what moved Python from an experiment to this post.

## More This Week

### Your app on a real iPhone, in seconds

In any other week this would have been the headline.

Getting an app onto a real iPhone has always started with an Apple developer account, a certificate, a provisioning profile and a wait. **Codename One Instant** removes all four. Install it on the device, run `mvn compile cn1:push -Dcn1.push.lan`, and your project is running on the phone seconds later, over your own Wi-Fi. No account, no certificate, no cable, no build, and nothing touches our cloud. You push from Windows, Linux or a Mac.

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1218/instant-computer-push.jpg" style="width:100%;max-width:640px;height:auto;display:block;margin:16px auto" aria-label="A project pushed from a computer starting on an iPhone running Codename One Instant"><source src="/blog/media-1218/instant-computer-push.mp4" type="video/mp4"><a href="/blog/media-1218/instant-computer-push.mp4">Download the push video</a>.</video>
{{< /guide-block >}}

Edit a screen, push, look at the phone. That loop used to take minutes on a good day, and now it's shorter than reading this paragraph. The app also carries a Java compiler and an editor, so you can write and run code on the device itself, on a train, with no computer at all.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:520px">
<figure style="margin:0"><img src="/blog/media-1218/instant-editor-phone.png" alt="The Codename One Instant code editor on a phone" loading="lazy" style="width:100%;height:auto" /><figcaption>A Java compiler on the phone.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/instant-pushed.png" alt="A program pushed from a computer running inside Codename One Instant" loading="lazy" style="width:100%;height:auto" /><figcaption>A project pushed from a computer.</figcaption></figure>
</div>
{{< /guide-block >}}

It's a TestFlight beta as of today: [request access](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y). Saturday's {{< post-link path="/blog/run-your-app-on-an-iphone-in-seconds" text="article" >}} covers pairing, what the interpreter costs and what a guest app can't do.

### Our cloud left Spring Boot

The Codename One build cloud, the service that has compiled your apps since 2012, now runs on our own backend instead of Spring Boot on GraalVM. The move wasn't smooth, and some of you felt it over the past two weeks. I'm sorry about that. What came out the other side is leaner, and a deployment that had crept up to nearly an hour now takes ten minutes. With that, the backend is officially in beta.

We benchmarked the new build against the last Spring Boot one on the same laptop:

| | Our backend | Spring Boot on GraalVM |
|---|---|---|
| Binary | 48.5 MB | 310 MB |
| Native build | 3 minutes, 2.2 GB of RAM | 7 minutes, 14 GB of RAM |
| Boot to first response | 0.55 to 1.1 s | 3.7 to 5.2 s |
| Memory at idle | 50 MB | 330 to 350 MB |
| Dynamic page, requests per second | 6,000 to 7,700 | 6,100 to 6,200 |

Spring still beats us on static files, tail latency and peak memory under load, and those rows are in the full table. Sunday's {{< post-link path="/blog/we-moved-our-cloud-off-spring-boot" text="article" >}} is the war story, including who shouldn't follow us.

### Beta tester links

Any app can now have a signup link for beta testers. You create one when you want it. They fill in a short form, you approve them when you have a minute, and an approved iOS tester is added to your TestFlight group for you. It's in every plan, the free one included.

![The Beta testers page with pending requests](/blog/media-1218/beta-console-programs.png)

Monday's {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="article" >}} walks through the whole flow.

### three.js in Java

Agents write 3D quickly because they've read a mountain of three.js. So we built a scene API with the same shape: `Scene`, `PerspectiveCamera`, `BoxGeometry`, `MeshStandardMaterial`, `OrbitControls`, 133 of the names an agent reaches for. The agent leans on what it already knows, and the compiler tells it when it's wrong, which JavaScript never did.

{{< guide-block >}}
<figure style="margin:24px auto;max-width:300px"><img src="/blog/media-1218/scene-gallery.png" alt="A 3D scene with a torus knot, glowing cubes, shadows and bloom rendered on an iPhone" loading="lazy" style="width:100%;height:auto" /><figcaption>Rendered with Metal on an iPhone.</figcaption></figure>
{{< /guide-block >}}

Tuesday's {{< post-link path="/blog/vibe-code-3d-apps-that-compile" text="article" >}} has the code and the parity matrix.

### Support chat

A support chat for your app and your website, like the one you rent from Intercom or Crisp, is now part of Codename One: a chat bubble in the app, a one line script tag for a static site, an agent inbox, and an AI assistant that reads your knowledge base and hands off to a person.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,160px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:620px">
<figure style="margin:0"><img src="/blog/media-1218/support-chat.png" alt="The support chat inside an app after the assistant handed over to a person" loading="lazy" style="width:100%;height:auto" /><figcaption>In the app.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/support-widget.png" alt="The support chat widget on a website" loading="lazy" style="width:100%;height:auto" /><figcaption>On a website.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/support-inbox.png" alt="The agent inbox listing open conversations" loading="lazy" style="width:100%;height:auto" /><figcaption>The agent inbox.</figcaption></figure>
</div>
{{< /guide-block >}}

Wednesday's {{< post-link path="/blog/your-own-support-chat-in-app-and-on-the-web" text="article" >}} covers the setup and why we built it.

### AI that builds better UIs

An agent can produce a working screen in a minute, and you can usually tell an agent made it. We rewrote the UI skills our projects hand to agents, added a lint that catches what they get wrong, and ran both over our own console. There's also a prompt injection guard for anything you build that puts user text in front of a model. Thursday's {{< post-link path="/blog/ai-built-uis-that-dont-look-ai-built" text="article" >}} has the rules and the tools.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,260px),1fr));gap:16px;align-items:start;margin:24px auto">
<figure style="margin:0"><img src="/blog/media-1218/tools-gamebuilder-editor-before.png" alt="The Game Builder editor before, with a fixed navy theme and oversized controls" loading="lazy" style="width:100%;height:auto" /><figcaption>Our Game Builder, before.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/tools-gamebuilder-editor-after.png" alt="The Game Builder editor after, using the native desktop theme" loading="lazy" style="width:100%;height:auto" /><figcaption>And after the same rules were applied.</figcaption></figure>
</div>
{{< /guide-block >}}

### Text sits on the baseline everywhere

A fix that may move your pixels. Text drawn with `drawStringBaseline`, or positioned with `getAscent()`, landed about 20% of the font size too low in the JavaScript port, because the port guessed the ascent instead of measuring it. It's measured now, the Android, Windows and Linux ports were tightened in the same change, and a test on every port holds the foot of a glyph to within two pixels of the baseline.

Text positioning is now consistent across platforms. If you compensated for the old offset by hand, your text will sit too high after you update, and the fix is to delete the compensation.

### Google will require credential restore

Google Play is adding a technical quality requirement: a user who moves to a new phone should be signed back into your app with zero taps. It takes effect in April 2027. We're already there:

{{< code-langs >}}
```java {class="cn1-no-try"}
RestoreCredentials.setServer(
        RestoreCredentials.backend("https://api.example.com"));

RestoreCredentials.restore().ready(restored -> {
    if (restored) {
        showNotes();
    } else {
        showSignIn();
    }
});
```
```kotlin
RestoreCredentials.setServer(
        RestoreCredentials.backend("https://api.example.com"))

RestoreCredentials.restore().ready { restored ->
    if (restored) showNotes() else showSignIn()
}
```
```python
from java.com.codename1.io.webauthn import RestoreCredentials

RestoreCredentials.setServer(
    RestoreCredentials.backend("https://api.example.com"))


def restored(ok):
    if ok:
        show_notes()
    else:
        show_sign_in()


RestoreCredentials.restore().ready(restored)
```
{{< /code-langs >}}

`Login`, `FirebaseAuth` and `OidcClient` report sign-in and sign-out to it by themselves, and the backend has the matching endpoint.

## No new templates this week

For months every one of these posts has announced a new template or demo. This one doesn't, and you'll see fewer from now on.

That's a good sign. Games, chat, commerce, dashboards, bookings, field work, social feeds: the catalog covers the apps people ask us about, in Java and now in Python. A platform that keeps adding samples is still proving it can do things. We're past that. The work now is depth, and making what's there better.

If there's a template you need and we don't have, ask. We read every request, and a good one will still get built.

Merry Christmas, happy holidays, and always look on the bright side of life.

Tomorrow: {{< post-link path="/blog/run-your-app-on-an-iphone-in-seconds" text="your project on a real iPhone in seconds, with no certificate and no cloud" >}}.
