---
title: "How I Learned to Stop Worrying and Love the Vibe Coders"
slug: how-i-learned-to-stop-worrying-and-love-the-vibe-coders
url: /blog/how-i-learned-to-stop-worrying-and-love-the-vibe-coders/
date: '2027-01-01'
author: Shai Almog
description: "Codename One Vibe is in beta. Describe an app, a website or a game and build it with the AI you already have, or with a free model inside your browser. We charge nothing for AI, hosting starts at $0, and you can download the whole Codename One project on every plan."
feed_html: "<img src=\"https://www.codenameone.com/blog/how-i-learned-to-stop-worrying-and-love-the-vibe-coders.jpg\" alt=\"A coder in a cowboy hat riding a bomb labeled vibe\" /> Codename One Vibe is in beta: build an app, a website or a game with your own AI, host it from $0, and download the full source whenever you outgrow it."
series: ["release-2027-01-01"]
---

![A coder in a cowboy hat riding a bomb labeled vibe](/blog/how-i-learned-to-stop-worrying-and-love-the-vibe-coders.jpg)

I was never worried about vibe coders, and you shouldn't be either. I'm a huge Stanley Kubrick fan and I've waited years for an excuse to use that title.

The excuse is **[Codename One Vibe](/vibe/)**, which went into beta this week. You describe an app, a website or a game. It appears in front of you, and it works. You press a button and it's online.

Some of you remember Maker, our first attempt at letting people build apps without code. We didn't have the resources or the tooling to pull it off. Now we do.

**[Try Vibe now](https://cloud.codenameone.com/vibe/)**. You don't need an account until you put something online.

![The Vibe start page with a prompt box and finished apps and games to start from](/blog/media-0101/vibe-start.png)

## Coming This Week

Vibe is the big one, and there's a lot more behind it. One post a day:

- **Saturday**: {{< post-link path="/blog/find-out-why-apple-will-reject-you" text="Find Out Why Apple Will Reject You, Before Apple Does" >}}. One command reviews your app the way a store does, and helps you fix what it finds. [Jump to the preview](#apple-rejected-two-million-submissions).
- **Sunday**: {{< post-link path="/blog/your-app-should-work-in-a-basement" text="Your App Should Work in a Basement" >}}. Offline data that syncs itself, and two people editing one paragraph with no signal. [Preview](#your-app-in-a-basement).
- **Monday**: {{< post-link path="/blog/let-your-users-script-your-app" text="Let Your Users Script Your App" >}}. Macros, formulas and automations in JavaScript and Python. [Preview](#let-your-users-finish-your-app).
- **Tuesday**: {{< post-link path="/blog/one-link-for-every-platform" text="One Link for Every Platform" >}}. A short address and a QR code that send everyone to the right store. [Preview](#one-link-on-the-poster).
- **Wednesday**: {{< post-link path="/blog/write-a-python-app-in-a-browser-tab" text="Write a Python App in a Browser Tab" >}}. Nothing to install, and a real project at the end. [Preview](#python-nothing-to-install).
- **Thursday**: {{< post-link path="/blog/someone-is-recording-your-traffic" text="Someone Is Recording Your Traffic to Read It Later" >}}. Post-quantum encryption in a few lines. [Preview](#encryption-for-the-next-twenty-years).

There's also a [pile of smaller things](#also-in-this-release) for servers, the web and the desktop.

## People need cookie cutter apps

A yoga studio needs a timetable, bookings and a ten-class card. A book club needs a date and a vote. I don't want to write another one of those, and neither do you. But the studio owner does need it, and until now the choice was a subscription that almost fits or a quote from one of us that made them choke.

Letting people build the apps and games they want is what programming is for. I got into this because a computer did what I told it to. Why would I want to keep that feeling to myself?

When the problem gets interesting, that's where we come in. Anyone who has pushed an LLM through a codebase past a certain size knows the moment when every fix breaks two other things. Somebody has to understand the system, and that's a job. Every vibe coded app that succeeds grows into one that needs a programmer. Vibe coders are the best lead generation our profession ever had.

So the question I care about is what that programmer finds when they open the project.

## What the programmer finds

With Vibe, they find a normal Codename One project. Screens, server, database and store listing, in Java, in a folder you can put in Git.

![The project behind a yoga studio app made in Vibe, with its files and a plain language plan](/blog/media-0101/vibe-project.png)

```bash
./run.sh              # starts the app on your computer
./build.sh ios_cloud  # builds the iPhone app, no Mac needed
```

Open it in IntelliJ, VS Code, Eclipse, or NetBeans. Set a breakpoint. Hand it to Claude Code. It builds without Vibe, the framework under it is open source, and the download is on **every plan, including the free one**.

From there you have the whole framework: native code, maps, payments, 3D games, watches, and TVs. The app that came out of a sentence already runs on iPhone, Android, Windows, Mac, Linux and the web, because that's what every Codename One app does.

{{< mermaid >}}
flowchart LR
    A["One sentence"] --> B["Vibe app"]
    B --> C["Online at your address"]
    B --> D["App Store, Google Play and 25 more"]
    B -->|"outgrew the tool"| E["Full Codename One project"]
    E --> F["Your IDE, your Git, your server"]
{{< /mermaid >}}

Ask the other builders what you get when you leave. Some give you the front end and keep the back. Some give you a sample. {{< post-link path="/blog/we-looked-at-116-competitors" text="We spent December comparing" >}}, and the [app builder pages](/vs/#app-builders) have the answer for each one, with sources.

## Your AI, and your bill

Most of these tools resell you an AI by the credit. You pay when it gets things right, you pay when it gets them wrong, and you pay again when you ask it to fix what it broke.

Vibe plugs into the AI you already have. Claude works on its free plan. So do ChatGPT Business, Claude Code, Codex, Cursor, Gemini CLI, Ollama, LM Studio or your own API key. We charge **nothing** for AI, because we don't sell any.

![Vibe connected to Claude Code, with the book club app it made from one sentence](/blog/media-0101/vibe-assistant.png)

Don't have any AI? Press *Quick model* and Vibe downloads one into your browser. It's 1 GB, once. Then it runs on your own computer, and your prompts never leave it.

Ask a model that small for a complete app and you'd get three thousand lines of something. Here it doesn't write three thousand lines. It starts from a finished app and fills in a plan that looks like this:

```text
app: Lotus Yoga Studio
tagline: Book your class in three taps
icon: yoga
look: calm
currency: $

people:
- Customer: buys cards, books classes and sees the week
- Owner: sets classes, teachers and cards

LIST: Teachers
icon: person
run by: Owner
shown to: everyone
fields: Name, About (long text), Photo (photo)
```

Vibe turns that into ordinary Java and compiles it. Booking, sign-in, payments and nine languages are already there and already tested, so the AI has little to invent and little to break. A strong assistant makes bigger changes in one go. The tiny one is good for one change at a time, and that's enough to get a real app out of it.

You can also ignore the AI. Press a headline and write over it. Swap a color, a photo, a price. Every change is one step, and Undo takes it back whether you made it or the AI did.

## Hosting that a yoga studio can afford

An app needs a server, and that's where the cheap tools get expensive. Give each small app its own machine or container and somebody pays for thousands of them to sit idle.

Vibe apps share. One multi-tenant service runs many businesses, and the data of each is kept apart. It runs on our own backend, the one that {{< post-link path="/blog/we-looked-at-116-competitors" text="idles in 6.2 MB" >}} where Spring Boot takes 161.7. That's why the prices look like this:

| Plan | Price | What you get |
|---|---:|---|
| **Free** | $0 | One live app with its website, or a game, for up to 100 people |
| **Your name** | $12 a month | Your own web address and up to 1,000 people |
| **In the stores** | $25 a month | Three live apps for up to 5,000 people each, released to 27 stores |

Those are the yearly rates, and [the pricing page](/vibe/pricing/) has the monthly ones. We take no cut of what you sell. If you outgrow the hosting, the download has a server in it, and you can run that wherever you want.

And since every app comes with a desk for the person running the business, nobody has to manage bookings in a spreadsheet:

![The desk of a yoga studio with today's classes and bookings](/blog/media-0101/vibe-yoga-desk.png)

## Break it for us

It's a beta, and I want it in the hands of people who know what good looks like. That's you. Here's what would help the most:

1. **[Open Vibe](https://cloud.codenameone.com/vibe/)** and build the thing a friend keeps asking you for. Give it ten minutes.
2. Press **"Beta. What is missing?"** at the top and tell us where it got stuck. We read all of it.
3. Download the project and read the code. If you'd be embarrassed to inherit it, tell me why in the comments or in the [discussion forum](https://github.com/codenameone/CodenameOne/discussions).
4. Send it to the non-programmer in your life who has "an idea for an app". Watch over their shoulder. That's worth more than any bug report.

Your answers decide what we do next. More templates and more ways to customize them are coming, and we pick them by what people ask for. We also want Vibe itself to be a native app, so it can use the model already on your device, such as Apple Intelligence.

What should the next template be? Tell me below.

Now for the rest of the week.

## Apple rejected two million submissions

Apple reviewed 9.1 million app submissions in 2025 and [rejected 2,093,244 of them](https://www.apple.com/legal/app-store/transparency/2025/). Many of those reasons are sitting in the code before anyone presses submit: a permission prompt that doesn't say why, a server address that points at your laptop.

```bash
mvn cn1:advisor
```

![The App Advisor overview with two blockers, six warnings and a verdict for each platform](/blog/media-0101/app-advisor-overview.png)

The App Advisor shows each permission your app will ask for, the line of code behind it, and every store rule it passes or breaks. You fix the finding in the same window, and it turns green when the rule passes. It runs on your machine and can fail a CI build.

**Saturday**: {{< post-link path="/blog/find-out-why-apple-will-reject-you" text="the full review, with a three minute video" >}}.

## Your app, in a basement

Your technician is next to a boiler, two floors underground. Your app shows a spinner. Add one annotation:

```java {class="cn1-no-try"}
@Entity
@Synced(counters = "visits")
public class WorkOrder {
    @Id(autoIncrement = false)
    public String id;
    public String technician;
    public String status;
    public String notes;
    public int visits;
}
```

Screens now read and write a database on the phone. Edits queue up and go out when the signal returns. Your server decides who sees which rows, and a conflict goes on a list where the user can settle it.

The same release has shared documents that merge when two people edit at once, from Java and from Python:

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-0101/collab-before.png" alt="Two copies of one note that say Meet at the station" loading="lazy" style="width:100%;height:auto" /><figcaption>One note, two devices.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/collab-offline.png" alt="Ann added URGENT to her copy while Ben changed station to harbor in his" loading="lazy" style="width:100%;height:auto" /><figcaption>Both edit it offline.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/collab-merged.png" alt="Both copies now say URGENT: Meet at the harbor" loading="lazy" style="width:100%;height:auto" /><figcaption>The signal is back.</figcaption></figure>
</div>
{{< /guide-block >}}

**Sunday**: {{< post-link path="/blog/your-app-should-work-in-a-basement" text="how both halves work" >}}.

## Let your users finish your app

Every business app has that one customer who needs a pricing rule nobody else has. Let them write it:

{{< code-langs >}}
```java
import com.codename1.script.*;

ScriptEngine engine = ScriptEngine.javascript();
engine.set("price", 40);
new Label("" + engine.eval("const tax = 0.2; price * (1 + tax)"))   // 48.0
```
```python
from java.com.codename1.script import ScriptEngine
from java.com.codename1.ui import Label

engine = ScriptEngine.javascript()
engine.set("price", 40)
label = Label(str(engine.eval("const tax = 0.2; price * (1 + tax)")))  # 48.0
```
{{< /code-langs >}}

Scripts can be JavaScript or Python, and they arrive while the app is running. They see the objects you hand them and nothing else. You get step limits, line numbers in errors and a debugger with breakpoints.

{{< guide-block >}}
<figure style="margin:24px auto;max-width:420px"><img src="/blog/media-0101/script-rule.png" alt="A price rule in a text area on a phone with the total it calculated below" loading="lazy" style="width:100%;height:auto" /><figcaption>The customer writes the rule. Your app runs it.</figcaption></figure>
{{< /guide-block >}}

**Monday**: {{< post-link path="/blog/let-your-users-script-your-app" text="a price rule your customer can edit" >}}.

## One link on the poster

`cn1.co/your-app` opens the App Store on an iPhone and Google Play on Android. A computer gets a page with its own download and a QR code. It's free on every plan, and it's a few lines in your project:

```properties
codename1.arg.install.slug=orbit
codename1.arg.install.appstore=https://apps.apple.com/app/id1234567890
codename1.arg.install.play=https://play.google.com/store/apps/details?id=com.example.orbit
codename1.arg.install.flathub=https://flathub.org/apps/com.example.orbit
codename1.arg.install.windows=https://example.com/downloads/orbit-setup.exe
```

{{< guide-block >}}
<figure style="margin:24px auto;max-width:320px"><img src="/blog/media-0101/install-page.png" alt="The install page of an example app on a Windows computer with a download button and a QR code" loading="lazy" style="width:100%;height:auto" /><figcaption>What a visitor on Windows sees, for an example app.</figcaption></figure>
{{< /guide-block >}}

**Tuesday**: {{< post-link path="/blog/one-link-for-every-platform" text="the link, the QR code, and a faster way through Google's twelve tester rule" >}}.

## Python, nothing to install

The [Playground](/playground/?lang=python) runs Python now. Type on the left and a phone on the right shows your app. There's completion, errors point at the line, and *Download* gives you a project.

![A Python bill splitting app in the Playground, with its code on the left and the running app on the right](/blog/media-0101/playground-python.png)

[Open this one](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEudWkgaW1wb3J0IEJ1dHRvbiwgQ29udGFpbmVyLCBGb3JtLCBMYWJlbCwgVGV4dEZpZWxkCmZyb20gamF2YS5jb20uY29kZW5hbWUxLnVpLmxheW91dHMgaW1wb3J0IEJveExheW91dCwgR3JpZExheW91dAoKZm9ybSA9IEZvcm0oIlNwbGl0IHRoZSBiaWxsIiwgQm94TGF5b3V0LnkoKSkKYmlsbCA9IFRleHRGaWVsZCgiODYuNTAiLCAiQmlsbCIpCnBlb3BsZSA9IDQKdG90YWwgPSBMYWJlbCgiIikKZWFjaCA9IExhYmVsKCIiKQoKCmRlZiBzaG93KHBlcmNlbnQpOgogICAgYW1vdW50ID0gZmxvYXQoYmlsbC5nZXRUZXh0KCkgb3IgMCkgKiAoMSArIHBlcmNlbnQgLyAxMDApCiAgICB0b3RhbC5zZXRUZXh0KGYiV2l0aCB7cGVyY2VudH0lOiAke2Ftb3VudDouMmZ9IikKICAgIGVhY2guc2V0VGV4dChmIkVhY2ggb2Yge3Blb3BsZX0gcGF5cyAke2Ftb3VudCAvIHBlb3BsZTouMmZ9IikKICAgIGZvcm0ucmV2YWxpZGF0ZSgpCgoKcm93ID0gQ29udGFpbmVyKEdyaWRMYXlvdXQoMSwgMykpCmZvciBwZXJjZW50IGluICgxMCwgMTUsIDIwKToKICAgIGJ1dHRvbiA9IEJ1dHRvbihmIntwZXJjZW50fSUiKQogICAgYnV0dG9uLnNldFVJSUQoIlJhaXNlZEJ1dHRvbiIpCiAgICBidXR0b24uYWRkQWN0aW9uTGlzdGVuZXIobGFtYmRhIGUsIHA9cGVyY2VudDogc2hvdyhwKSkKICAgIHJvdy5hZGQoYnV0dG9uKQoKZm9ybS5hZGRBbGwoTGFiZWwoIkJpbGwiKSwgYmlsbCwgcm93LCB0b3RhbCwgZWFjaCkKc2hvdygxNSkKZm9ybS5zaG93KCkK) and change it. When you want it on a real iPhone, **[join the Codename One Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)**. Instant runs your Java or Python on the phone in seconds, without a Mac, a certificate or a developer account.

**Wednesday**: {{< post-link path="/blog/write-a-python-app-in-a-browser-tab" text="from a blank tab to an app on your phone" >}}.

## Encryption for the next twenty years

Traffic recorded today can be decrypted once somebody has a large enough quantum computer. If your app sends medical records or contracts, that matters now.

`HybridKem` combines X25519 with ML-KEM-768, so your key is safe as long as one of them holds. `HybridSignature` does the same for signatures, and `Argon2` turns a password into a key that's expensive to guess. All three work from Java and Python:

{{< code-langs >}}
```java {class="cn1-no-try"}
byte[][] recipient = HybridKem.generateKeyPair();      // {publicKey, privateKey}
byte[][] sealed = HybridKem.encapsulate(recipient[0]); // {key, ciphertext}
byte[] key = HybridKem.decapsulate(recipient[1], sealed[1]);
```
```python
from java.com.codename1.security import HybridKem

public_key, private_key = HybridKem.generateKeyPair()
sealed_key, ciphertext = HybridKem.encapsulate(public_key)
key = HybridKem.decapsulate(private_key, ciphertext)
```
{{< /code-langs >}}

On Enterprise, your app's secrets can now require proof that a genuine copy of the app is asking.

**Thursday**: {{< post-link path="/blog/someone-is-recording-your-traffic" text="a message no future computer should open" >}}.

## Also in this release

### Servers give memory back

On the Linux and Mac servers you package, each connection now runs on a virtual thread, TLS included. We also changed the memory allocator, because a busy server was holding on to memory long after the rush:

| After 25 seconds of load | Before | Now |
|---|---:|---:|
| Memory held | 812 MB | **153 MB** |
| Requests per second, on 2 cores | about 8,000 | about 8,000 |

Same speed, a fifth of the memory. Put that in a smaller container and keep the difference.

More existing Java code moves over unchanged too. `java.nio.file` has `Path`, `Paths` and `Files` for everyday file work, and `Mac` and `KeyPairGenerator` are there for HMACs and for RSA, P-256 and P-384 keys.

### Text you can select on the web

An app in the browser draws its own text, so people couldn't select it. Turn this on and they can drag across labels and paragraphs, double-click a word, copy, and use the browser's own menu:

```properties
codename1.arg.javascript.textSelection=true
```

Buttons, sliders and anything you can drag keep working the way they did.

### Build hints your app can read

Staging server for testers, production server for the store. Until now you needed a constant and a good memory. List the hints that the app may read:

```properties
codename1.arg.appProperties=google.clientId,orders.url
codename1.arg.google.clientId=1234.apps.example.com
codename1.arg.orders.url=https://staging.example.com
```

{{< code-langs >}}
```java {class="cn1-no-try"}
String url = CN.getProperty("orders.url", "https://www.example.com");
```
```python
from java.com.codename1.ui import CN

url = CN.getProperty("orders.url", "https://www.example.com")
```
{{< /code-langs >}}

It works in the simulator as well. Anyone who has your app can read these values, so keep passwords out of the list.

### Tab goes where you expect

In a web app, Tab used to skip controls, because the browser and the form both moved the focus. Now it goes one step at a time, and a ring shows where you are until you use the mouse. You can style the focus on every platform:

```css
BookButton { border: 0.3mm solid #c9c9c9; }
BookButton.selected { border: 0.3mm solid #1565c0; }
```

If people fill in forms in your app all day, this is the change they'll notice.

### Desktop apps that open documents

An editor has to ask before it quits with unsaved work. Cmd+Q, the Dock, the close button and your own Quit command now all go through one listener:

![Every way to quit asks the exit request listeners first](/blog/media-0101/desktop-exit-request.svg)

{{< code-langs >}}
```java {class="cn1-no-try"}
Form form = CN.getCurrentForm();
Display.getInstance().addExitRequestListener(evt -> {
    if (form.isDocumentModified()
            && !Dialog.show("Unsaved changes", "Quit without saving?", "Quit", "Cancel")) {
        evt.consume();   // keep running
    }
});
```
```python
from java.com.codename1.ui import CN, Dialog, Display

form = CN.getCurrentForm()


def on_quit(evt):
    if form.isDocumentModified() and not Dialog.show(
            "Unsaved changes", "Quit without saving?", "Quit", "Cancel"):
        evt.consume()   # keep running


Display.getInstance().addExitRequestListener(on_quit)
```
{{< /code-langs >}}

Dialogs can have their own shortcuts, and a sandboxed Mac app can reopen yesterday's files. The [Desktop Integration chapter](/developer-guide/desktop-integration/) has the rest.

## Your turn

Half the programmers I know started with something real programmers sneered at: BASIC, HyperCard, Visual Basic, PHP. Vibe coding is next on that list, and I can't wait to meet the people it brings us.

**[Open Vibe](https://cloud.codenameone.com/vibe/)**, build something in ten minutes, and tell me what it got wrong. If you'd rather write the code yourself, the [Initializr](/initializr/) is where you start, and **[the Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** puts it on your iPhone.

Tomorrow: {{< post-link path="/blog/find-out-why-apple-will-reject-you" text="Find Out Why Apple Will Reject You, Before Apple Does" >}}.
