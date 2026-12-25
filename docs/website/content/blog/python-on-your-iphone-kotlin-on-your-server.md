---
title: "Python on Your iPhone, Kotlin on Your Server"
slug: python-on-your-iphone-kotlin-on-your-server
url: /blog/python-on-your-iphone-kotlin-on-your-server/
date: '2026-12-31'
author: Shai Almog
description: "Codename One Instant now runs Python on an iPhone in seconds, with no Apple developer account, certificate or build. And the backend now speaks Kotlin, compiled to one native binary that starts in 34 ms. Plus the shortest route from zero to your own app, whichever language you know."
feed_html: "<img src=\"https://www.codenameone.com/blog/python-on-your-iphone-kotlin-on-your-server.jpg\" alt=\"Python on your iPhone, Kotlin on your server\" /> Codename One Instant now runs Python on the phone, and the backend now speaks Kotlin. Use the language you already know on both ends of your app."
series: ["release-2026-12-25"]
---

![Python on your iPhone, Kotlin on your server](/blog/python-on-your-iphone-kotlin-on-your-server.jpg)

You already know a language. An app shouldn't make you learn two more, one for the phone and another for the server.

This week we closed two gaps. **Python** now runs on an iPhone seconds after you typed it. And **Kotlin** joins Java and Python on the server. Whichever of the three you know, you can now write both halves of your app in it.

Let's start with the phone.

## Your Python, on an iPhone

Getting your own code onto an iPhone normally takes a Mac, Xcode, an Apple developer account, a certificate and a profile. People lose a weekend to that before they've drawn a button, and plenty never come back.

**Codename One Instant** skips it. It's an iPhone and iPad app that runs your project directly. At launch it ran Java. Now it runs Python too.

### Write it on the phone

Tap *New Python project* and you get a `main.py` that prints a line and shows a form. Press *Run* and the form appears.

```python
from java.com.codename1.ui import Form, Button, Label
from java.com.codename1.ui.layouts import BoxLayout


def main():
    form = Form("Tip", BoxLayout.y())
    bill = 48.0
    out = Label("Pick a tip")

    def show(percent):
        def on_tap(event):
            out.setText(f"Total: {bill * (1 + percent / 100):.2f}")
            form.revalidate()
        return on_tap

    for percent in (10, 15, 20):
        button = Button(f"{percent}%")
        button.addActionListener(show(percent))
        form.add(button)
    form.add(out)
    form.show()


main()
```

There's no server involved. The phone translates the Python, compiles the result and runs it. The API is the same one a Java program uses, so your Python gets the framework's UI and its device features: camera, location, Bluetooth, animations.

The terminal icon opens a console. Type an expression and see its value, the way you would at a Python prompt, except this one can put a button on a phone.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,170px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-1225/device-runtime-ide-phone.png" alt="The Instant editor on a phone" loading="lazy" style="width:100%;height:auto" /><figcaption>The editor, here with the Java starter.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/device-runtime-pair.png" alt="Instant waiting for a computer and showing the command to run" loading="lazy" style="width:100%;height:auto" /><figcaption>Waiting for a project from your computer.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/device-runtime-pushed.png" alt="A project sent from a computer running on the phone" loading="lazy" style="width:100%;height:auto" /><figcaption>A project sent from a computer.</figcaption></figure>
</div>
{{< /guide-block >}}

A *Java | Python* switch above the editor switches between your last Java project and your last Python one. Until you have any, it switches between the two starters, which build the same screen. If you know one of the languages and are curious about the other, it's a nice way to read them side by side.

### Or push from your computer

For real work, keep your editor and use the phone as the screen. In a Maven project with its sources in `src/main/python` or `src/main/java`:

```bash
mvn compile cn1:push -Dcn1.push.lan
```

Your sources, theme and images go over Wi-Fi, and the app starts. Change a line, push again. The first push asks you to type a six digit code on the phone. After that it's one command.

{{< mermaid >}}
flowchart LR
    A[Edit on your computer] -->|push over Wi-Fi| B[Runs on the iPhone]
    B -->|a few seconds| A
    B -->|happy with it| C[Build for the App Store]
    C --> D[Native app]
{{< /mermaid >}}

Pushed code is interpreted, so it's slower than the app you'll ship, and a small label on the screen says so. When you build for the store, your Python or Java is compiled to native code. {{< post-link path="/blog/run-your-app-on-an-iphone-in-seconds" text="The first Instant post" >}} explains how it works.

### Get it

Instant is in open beta through TestFlight: **[request access](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)**. We publish new versions often, usually every week, and TestFlight updates them for you. If you joined on the first day, update now, because the Python support is new.

## Your Kotlin, on the server

The other half of your app now has a third language. You write the controllers you'd write for Spring Boot, develop on the JVM with your usual debugger, and package one native executable with no JVM in the container.

```kotlin
data class OrderRequest(val item: String, val quantity: Int = 1, val note: String? = null)
data class OrderReply(val item: String, val quantity: Int, val note: String?, val total: Long)

@RestController
class Orders(private val prices: Prices) {
    @PostMapping("/orders")
    fun place(@RequestBody order: OrderRequest): OrderReply =
        OrderReply(order.item, order.quantity, order.note, prices.unit(order.item) * order.quantity)
}
```

The type system does the validation. `item` has no default and isn't nullable, so a request without it is refused. `quantity` has a default, so it may be missing. `note` is nullable, so it may be null. You didn't write an annotation for any of that.

Coroutines work as handlers, and a `Flow` comes back as a JSON array:

```kotlin
@GetMapping("/async")
suspend fun one(@RequestParam("id") id: Int = 7): Greeting = lookup(id)

@GetMapping("/stream")
fun many(): Flow<Greeting> = flow {
    for (i in 1..3) emit(Greeting("g$i", i))
}
```

There's a router DSL if you prefer your routes in one place, and entities can be plain Kotlin classes. You don't need a compiler plugin for `open` classes or no-argument constructors, and nothing uses `kotlin-reflect`.

Add `codenameone-backend-kotlin` to the backend module, use Kotlin 2.2 or newer, and you're set. The guide's Kotlin chapter has the Maven and Gradle setup.

### What the native binary buys

We measured one small service, written once for each framework:

![Requests per second and idle memory for the same service in Codename One, Spring Boot, Quarkus, Micronaut and ASP.NET Core](/blog/media-1225/server-load.svg)

| | Start | Idle memory | Requests per second |
|---|---:|---:|---:|
| **Codename One** | 34 ms | 6.2 MB | 112,587 |
| Micronaut (JVM) | 3,711 ms | 113.2 MB | 55,450 |
| Quarkus (JVM) | 2,903 ms | 99.9 MB | 35,307 |
| Quarkus (native image) | 288 ms | 38.0 MB | 16,429 |
| Spring Boot (JVM) | 4,884 ms | 161.7 MB | 27,136 |
| Spring Boot (native image) | 874 ms | 89.3 MB | 13,496 |

All of them ran on the same busy machine, so start times would be shorter for everyone on a quiet one. These are the Java versions. Kotlin compiles to the same bytecode format and goes through the same translator.

Small servers are cheap servers. A service that idles at 6 MB and starts in 34 ms can sit in the smallest container your provider sells, and it can scale to zero without your users noticing when it wakes up.

### 25 queries become 3

A page in our own cloud took two seconds to list builds. Almost all of it was the ORM fetching two collections for each row, one query at a time. You have probably written this bug. Most ORMs help you write it.

Eager element collections are now loaded for all the rows together. Twelve rows with two collections each took 25 queries. They take 3. You don't change anything, just update.

## One team, one language

The best reason to use this isn't in a chart. Your app and your server can be one project, in one language, sharing the classes that describe your data. Rename a field and the compiler shows you both sides. For a team of one, which describes many of the people reading this, that's half the work of a feature gone.

We run our own cloud on this stack, and {{< post-link path="/blog/we-moved-our-cloud-off-spring-boot" text="moving it off Spring Boot" >}} is the reason I trust it with yours. For a complete app with its server, pick one in the [Initializr](/initializr/) and look at how the two halves meet.

## New to Codename One? Start here

You write an app once, in Java, Kotlin, or Python. It becomes a native app for iOS, Android, Mac, Windows, Linux and the web. There are four good ways in, depending on how much time you have.

### Two minutes, nothing installed

Open the [Initializr](/initializr/). We rebuilt it this week, and it now asks four things in order: language, starting point, project name, build tool. A preview beside the form shows what you'll get.

![The new Initializr with its numbered steps](/blog/media-1225/initializr.png)

Pick an empty app, or start from a complete one with its server: ride hailing, food delivery, messaging, banking, video streaming and more. Starting from something that works and deleting what you don't need is a fine way to learn. Java users can also try code in the browser in the [Playground](/playground/).

### Ten minutes, Python

You need Python 3.9 or newer.

```bash
pip install codenameone
cn1 new hello && cd hello
cn1 run
```

The simulator opens with your app in it. `cn1 new --list-templates` lists the complete apps you can start from. Then read [Getting Started with Python](/python/getting-started/).

### Ten minutes, Java or Kotlin

Generate a project in the Initializr, open it in IntelliJ IDEA, Eclipse, NetBeans or VS Code, and run it. [Getting Started](/getting-started/) goes step by step.

### An evening, with an agent

Point Claude Code or Codex at the [agents page](/agents/) and describe the app you want. It creates the project, runs it, looks at the screens and fixes what's wrong.

Whichever way you came in, these come next:

| You want to | Go to |
|---|---|
| See your app on your own iPhone | [Join the Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y) |
| Learn layouts and styling | [Layout basics](/layout-basics/) and the [developer guide](/developer-guide/) |
| Find out how to do one specific thing | [How Do I?](/how-do-i/) |
| Read complete apps | [Demos](/demos/) and [Python demos](/python/demos/) |
| Give a friend a real beta | {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="Beta testers with a link" >}} |
| Release it | {{< post-link path="/blog/automated-store-submissions" text="Automated store submissions" >}} |
| Get people to want it | {{< post-link path="/blog/find-out-who-wants-your-app" text="A launch page with a prototype" >}} |

The free account includes 100 build credits a month, which is enough to build and release a first app.

## That's the week, and the year

On Friday we compared ourselves with 116 other tools. Then we spent six days on what they leave for you to figure out: finding out who wants your app, getting found, getting into stores nobody else bothers with, reaching people inside their browser, checking what your agent did, and using the language you know on the phone and on the server.

Next week you'll have a new calendar with nothing crossed off. Put one thing in it for the first week of January: a launch page for the idea you keep postponing. It takes an evening, and by the end of the month you'll know if it was a good one. Here's {{< post-link path="/blog/find-out-who-wants-your-app" text="how to do it" >}}.

Happy new year. Go build something people are waiting for.
