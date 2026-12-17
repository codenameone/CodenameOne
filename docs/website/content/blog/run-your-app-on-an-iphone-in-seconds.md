---
title: "Run Your App on a Real iPhone in Seconds: No Certificate, No Cloud, No Cable"
slug: run-your-app-on-an-iphone-in-seconds
url: /blog/run-your-app-on-an-iphone-in-seconds/
date: '2026-12-19'
author: Shai Almog
description: "Codename One Instant is a third way to get your app onto an iOS device. You push the project over your own Wi-Fi and it runs in an interpreter on the phone within seconds, with no Apple certificate, no build and no cloud. The app also carries a Java compiler, so you can write and run code on the device itself. The beta is open today."
feed_html: "<img src=\"https://www.codenameone.com/blog/run-your-app-on-an-iphone-in-seconds.jpg\" alt=\"Run your app on a real iPhone in seconds\" /> Push your project to a real iPhone over your own Wi-Fi and watch it start in seconds. No certificate, no build, no cloud. The Codename One Instant beta is open."
series: ["release-2026-12-18"]
---

![Run your app on a real iPhone in seconds](/blog/run-your-app-on-an-iphone-in-seconds.jpg)

The first time you put an app on a real iPhone is the worst hour of iOS development. You pay Apple for a developer account. You generate a certificate, then a provisioning profile, then you register the device, then you find out the profile doesn't include the device you just registered. All of that happens before a single pixel of your app shows up on the phone in your hand.

Until this week Codename One gave you two ways through that: the build cloud, which has done it for developers since 2012, and a local build with Xcode. Both produce the real app and both work well. Neither is fast the first time, and both need the Apple account and the certificate.

Today there's a third way. It needs no Apple developer account, no certificate, no cable and no build, and it puts your project on a real iPhone in seconds. It's called **Codename One Instant**, and it's the biggest change to the daily work of building a Codename One app since the simulator.

Edit a screen, push, look at the phone in your hand. Real fonts, real touch, real network, real notch. Do it forty times before lunch.

## Push, and it runs

Instant is an app you install once on your iPhone or iPad. From then on your project gets to the device with one command:

```bash
mvn compile cn1:push -Dcn1.push.lan
```

Gradle projects use `./gradlew cn1Push -Pcn1.push.lan`. The project compiles on your machine, travels over your Wi-Fi and starts on the phone. There's no build server in that sentence, no certificate and no cable. It takes seconds.

The screenshots here say "Mac" because that's the machine on my desk. Nothing about the push needs one. It runs the same from Windows and Linux, which is the point: you no longer need Apple hardware, or an Apple account, to see your work on an iPhone.

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1218/instant-computer-push.jpg" style="width:100%;max-width:640px;height:auto;display:block;margin:16px auto" aria-label="A project pushed from a computer starting on an iPhone running Codename One Instant"><source src="/blog/media-1218/instant-computer-push.mp4" type="video/mp4"><a href="/blog/media-1218/instant-computer-push.mp4">Download the push video</a>.</video>
{{< /guide-block >}}

The whole project goes: every source file, your theme, your CSS, your images. It starts the way a built app starts, through your `Lifecycle` class, so what you see on the phone is your app with your styling. This is the entire program in the screenshot below:

{{< code-langs >}}
```java {class="cn1-no-try"}
public class Hello extends Lifecycle {
    @Override
    public void runApp() {
        Form f = new Form("Pushed from the Mac", BoxLayout.y());
        Button tap = new Button("Tap me");
        Label count = new Label("Tapped 0 times");
        int[] taps = {0};
        tap.addActionListener(e ->
                count.setText("Tapped " + (++taps[0]) + " times"));
        f.add(new Label("This program was compiled on the computer"));
        f.add(tap);
        f.add(count);
        f.show();
    }
}
```
```kotlin
class Hello : Lifecycle() {
    override fun runApp() {
        val f = Form("Pushed from the Mac", BoxLayout.y())
        val tap = Button("Tap me")
        val count = Label("Tapped 0 times")
        var taps = 0
        tap.addActionListener { count.text = "Tapped ${++taps} times" }
        f.add(Label("This program was compiled on the computer"))
        f.add(tap)
        f.add(count)
        f.show()
    }
}
```
{{< /code-langs >}}

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:560px">
<figure style="margin:0"><img src="/blog/media-1218/instant-pair.png" alt="The pairing screen in Codename One Instant, waiting for a six digit code" loading="lazy" style="width:100%;height:auto" /><figcaption>Pair once with a six digit code.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/instant-pushed.png" alt="A program pushed from a computer running on an iPhone with a Stop button" loading="lazy" style="width:100%;height:auto" /><figcaption>Every push after that starts at once.</figcaption></figure>
</div>
{{< /guide-block >}}

## It never leaves your network

Instant doesn't use our cloud. It doesn't use anyone's cloud.

The first push prints a six digit code in your terminal. You type it on the phone, press *Pair*, and choose whether to trust that computer once or always. After that the phone and the computer talk directly over your local network, and only a paired computer can send or stop a program. The pairing secret is derived from the code on both sides and is never sent over the wire.

There's no tracking and no analytics, and the app asks you for no account. Your projects stay on your device. I know some of you don't want to depend on a cloud service to see your own code on your own phone, even one with a generous free quota that has been running for fourteen years.

{{< mermaid >}}
flowchart LR
    subgraph before [The two ways you had]
        A[Your project] --> B[Build cloud or Xcode]
        B --> C[Apple account and certificate]
        C --> D[Signed app on the device]
    end
    subgraph now [Instant]
        E[Your project] -->|your own Wi-Fi| F[Instant on the device]
    end
{{< /mermaid >}}

## There's a compiler in your pocket

Instant isn't only a receiver. It includes a full Java compiler and an editor, so you can write a Codename One program on the phone and run it there, on a train, with no computer in sight.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,220px),1fr));gap:16px;align-items:end;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-1218/instant-editor-phone.png" alt="The Codename One Instant code editor on a phone with a Java source file open" loading="lazy" style="width:100%;height:auto;max-width:300px" /><figcaption>The editor on a phone.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/instant-editor-tablet.png" alt="The Codename One Instant code editor on a tablet with a file sidebar" loading="lazy" style="width:100%;height:auto" /><figcaption>On a tablet the files move to a sidebar.</figcaption></figure>
</div>
{{< /guide-block >}}

It's the same compiler that runs the Playground in your browser. It compiles Java 17 source in a fraction of a second, marks errors in the console, and tapping an error jumps to the line. Type a dot after a variable and it lists the methods. When a program a computer pushed is running, *View and edit source* shows you everything that runs, and *Edit* saves it as a project on the device so you can change it and run it again.

That compiler is also the rule we're building to. Apple's guidelines allow an app to run interpreted code when the user can see and edit the source, and Instant shows the source of every class it runs.

## What you're trading

Your code runs in an interpreter. Only your code: the framework, the Java API and the device APIs are compiled into Instant and run at full speed. A screen that builds a form, lays it out and answers taps feels normal.

Your own code runs about a hundred times slower than it does in the app you ship. You'll notice that in a `paint` method that draws a lot, in a game loop, and in heavy computation of your own. So don't measure performance in Instant. A frame rate you read there says nothing about your real app.

The real build takes longer and gives you the real app. Instant gets you to a real screen, real fonts, a real touch digitizer and a real network in seconds, which is where most layout and behavior bugs show up anyway.

A lot works: your own class hierarchies, lambdas, threads, blocking dialogs, network calls, your theme and resources. The camera, media, location, Bluetooth, on-device machine learning, AR and the health store all reach the real device APIs.

Some things can't work, because your program is a guest inside our app:

- **The Codename One version is baked in.** Codename One itself is compiled into Instant, so your project should use the version shown under *About and help*. Getting a newer framework means a new version of Instant.
- **Native interfaces don't travel.** The Java half of a cn1lib runs. Its native half doesn't, and `isSupported()` answers false so your code can carry on.
- **Purchases and social login are simulated.** Every in-app product costs nothing and every purchase succeeds. You're running under our app, and your program has no business charging through our store account. A dialog tells you the first time it happens.
- **The app's identity is ours.** The icon, the name, push notifications, widgets and URL schemes belong to Instant. Build hints don't apply.

More restrictions may arrive as we go through the stages of App Store review. I'll report them as they land.

## Join the beta

Instant isn't in the App Store yet. Getting an app like this through review is a project of its own, so we're opening it as a TestFlight beta first. Our CI builds the TestFlight version, so it stays current with Codename One. Once we reach the store, updates there will lag behind, because store review isn't on our clock.

**[Request access to the Codename One Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y).**

Fill in the form and we'll approve you. Paid accounts go to the front of the line, and the beta is open to everyone. You don't need a paid Codename One plan, and you don't need an Apple developer account.

That signup page is a new feature too. It's the same beta tester registration every Codename One developer can now use for their own apps, and it gets {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="its own post on Monday" >}}.

The full reference is the [Codename One Instant chapter](/developer-guide/#_codename_one_instant) of the developer guide.

Tomorrow: {{< post-link path="/blog/we-moved-our-cloud-off-spring-boot" text="we moved our production cloud off Spring Boot, and what that did to the backend" >}}.
