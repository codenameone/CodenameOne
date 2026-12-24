---
title: "Build a Browser Extension That Runs in Safari Too"
slug: build-a-browser-extension
url: /blog/build-a-browser-extension/
date: '2026-12-29'
author: Shai Almog
description: "Codename One now builds browser extensions for Chrome, Edge, Firefox and Safari, on the Mac and the iPhone, from one project. The popup is an ordinary form, the background code is Java, and guides can walk your users through somebody else's website step by step."
feed_html: "<img src=\"https://www.codenameone.com/blog/build-a-browser-extension.jpg\" alt=\"Build a browser extension that runs in Safari too\" /> A new platform for your app: Chrome, Edge, Firefox and Safari from one project, with guides that walk your users through somebody else's website."
series: ["release-2026-12-25"]
---

![Build a browser extension that runs in Safari too](/blog/build-a-browser-extension.jpg)

Browser extensions weren't on my bingo card for 2027. If you had asked me in the fall which platform Codename One would support next, I'd have said a game console. This one came out of left field.

It started with push notifications. To send a push to an iPhone you need a key from Apple. Getting it means signing in to Apple's site, finding the right page out of several that look right, creating the key, downloading a file you can only download once, and copying two IDs into our console without mixing them up. Documentation only helps so much, because the instructions are in one tab and the problem is in another.

What we wanted was somebody pointing at the screen: "Click this one. Good. Now I need that number." A web page can't do that, since it can't see the other tab. An extension can.

So we set out to build one extension for our own console. Then we looked at what it needed and asked why only we should have it.

## Somebody pointing at the screen

This is a guide, running on a made-up developer portal. The panel and the highlight come from the extension:

![A guide panel on a web page, with the Create key button highlighted](/blog/media-1225/extension-guide-1.png)

The user clicks the button. The guide notices that the key was created, moves on, and reads the ID off the page:

![The second step of the guide, with the key ID read from the page and a box for the file](/blog/media-1225/extension-guide-2.png)

At the end the user checks everything and presses *Send*. Only then does it reach your app:

![The review step, with the key ID and the file listed before they are sent](/blog/media-1225/extension-guide-3.png)

Your app describes the steps, and the extension does the rest:

{{< code-langs >}}
```java {class="cn1-no-try"}
Guide guide = new Guide("api-key", "Create an API key",
        "https://portal.example.org/settings")
    .addStep(new GuideStep("open", "Open the keys page")
        .setText("Click Keys in the settings menu.")
        .setHighlight(Locator.role("link", "Keys")))
    .addStep(new GuideStep("create", "Create a key")
        .setText("Click Generate key and give it a name.")
        .setUrlPattern("https://portal.example.org/settings/keys*")
        .setHighlight(Locator.role("button", "Generate key"))
        .setWaitFor(Locator.text("Key created").partial())
        .addExtract("keyId", Locator.label("Key ID"))
        .addFile("keyFile", "Drop the key file you downloaded", ".pem"));

BrowserExtension.startGuide(guide, new GuideListener() {
    @Override
    public void stepChanged(GuideSession session, int step) {
    }

    @Override
    public void completed(GuideSession session, Map<String, String> values) {
        saveKey(values.get("keyId"), values.get("keyFile"));
    }

    @Override
    public void cancelled(GuideSession session, String reason) {
    }
});
```
```python
from java.com.codename1.extension import (
    BrowserExtension, Guide, GuideListener, GuideStep, Locator)

guide = (Guide("api-key", "Create an API key",
               "https://portal.example.org/settings")
         .addStep(GuideStep("open", "Open the keys page")
                  .setText("Click Keys in the settings menu.")
                  .setHighlight(Locator.role("link", "Keys")))
         .addStep(GuideStep("create", "Create a key")
                  .setText("Click Generate key and give it a name.")
                  .setUrlPattern("https://portal.example.org/settings/keys*")
                  .setHighlight(Locator.role("button", "Generate key"))
                  .setWaitFor(Locator.text("Key created").partial())
                  .addExtract("keyId", Locator.label("Key ID"))
                  .addFile("keyFile", "Drop the key file you downloaded", ".pem")))


class KeyListener(GuideListener):
    def stepChanged(self, session, step):
        pass

    def completed(self, session, values):
        save_key(values.get("keyId"), values.get("keyFile"))

    def cancelled(self, session, reason):
        pass


BrowserExtension.startGuide(guide, KeyListener())
```
{{< /code-langs >}}

Look at how it finds things: the *button* called "Generate key", the *field* labeled "Key ID". That's how you'd say it to a person, and it keeps working when the other site changes its CSS.

The guide points, and the user does the clicking. That's deliberate. Nobody should install something that presses buttons for them on the site that holds their certificates.

If your product ever asks a customer to "go to your DNS provider and add this record" or "create a token in your store's admin", you know how many of them never come back. This is for that moment.

## Then we made it a platform

A guide needs a web app to start it. But once the toolchain could package an extension, there was no reason to stop there. You can now write the whole extension in Java. Here's a reading list. A right click saves the page, the badge counts, a daily reminder nags, and the popup shows the list:

```java {class="cn1-no-try"}
public class ReadingList extends ExtensionApplication {
    @Override
    public void onInstalled(String reason) {
        Extension.setAlarm("remind", 60, 24 * 60);
        Extension.addContextMenu("save", "Save to reading list", "page");
    }

    @Override
    public void onContextMenu(String menuId, BrowserTab tab, String selection) {
        Extension.storage().put("item:" + tab.getUrl(), tab.getTitle());
        Extension.setBadge(String.valueOf(count()), 0x1565c0);
    }

    @Override
    public void onAlarm(String name) {
        if (count() > 0) {
            Extension.notify("remind", "Reading list", count() + " pages are waiting");
        }
    }

    @Override
    public Form createPopup() {
        Form f = new Form("Reading list", BoxLayout.y());
        for (String key : Extension.storage().keys()) {
            if (key.startsWith("item:")) {
                final String url = key.substring(5);
                Button open = new Button(Extension.storage().get(key));
                open.addActionListener(e -> Extension.openTab(url, true));
                int host = url.indexOf("//") + 2;
                f.add(BoxLayout.encloseY(open, new Label(url.substring(host, url.indexOf('/', host)))));
            }
        }
        return f;
    }

    static int count() {
        int n = 0;
        for (String key : Extension.storage().keys()) {
            if (key.startsWith("item:")) {
                n++;
            }
        }
        return n;
    }
}
```

The popup is a `Form`. It's the same class, the same components and the same CSS as your phone app. We added a few lines of CSS and ran it in Chromium:

{{< guide-block >}}
<figure style="margin:24px auto;max-width:420px"><img src="/blog/media-1225/extension-popup.png" alt="The reading list popup of an extension written in Java" loading="lazy" style="width:100%;height:auto;border-radius:12px" /><figcaption>A Codename One form in an extension's popup.</figcaption></figure>
{{< /guide-block >}}

The iPhone has no right click, so there you'd add a *Save* button to the popup. Safari doesn't show notifications from extensions either, and `Extension.notify` throws an `ExtensionException` there. Catch it, and the badge does the nagging alone.

The extension can also work with the page the user is on:

```java {class="cn1-no-try"}
Page page = tab.getPage();
page.waitFor(Locator.role("heading", "Order summary"), 10000);
String total = page.read(Locator.label("Total"));
page.highlight(Locator.role("button", "Place order"), "Total: " + total);
page.showPanel(new PagePanel("Reading list")
        .setText("Save this order for later?")
        .addButton("save", "Save"));
```

You don't write a manifest. The build reads which calls your code makes and asks the browser for the permissions they need, plus storage, and nothing else. You name the sites the extension may touch, and a pattern that covers every site fails the build, because that's the permission that scares users and slows down the store review.

## Safari is where the toolchain pays off

Extensions for Chrome, Edge and Firefox are a zip file. In Safari, [an extension lives inside an app](https://developer.apple.com/documentation/safariservices/packaging-a-web-extension-for-safari): one for the Mac, another for the iPhone and iPad, each signed, with a second bundle identifier and a provisioning profile for the extension itself. Apple's packager will [wrap your files](https://developer.apple.com/documentation/safariservices/packaging-and-distributing-safari-web-extensions-with-app-store-connect) in an app that has nothing else to do. Now you have a second product in the App Store, with its own listing and its own review, whose only job is to hold the extension.

Plenty of extension authors look at that and skip Safari. And with it the iPhone, where Safari is the browser that came with the phone.

Your extension already has a home there: the app your users have. Compiling a real app for the Mac and the iPhone, signing it, creating the profiles, uploading it to the store: it's what we do all day. The hard part of a Safari extension was already done, for other reasons, years ago.

{{< mermaid >}}
flowchart LR
    A[One Java project] --> B[Web build]
    A --> C[Mac and iOS builds]
    B --> D[Extension zip]
    D --> E[Chrome, Edge, Brave, Opera]
    D --> F[Firefox]
    C --> G[Your app with the extension inside]
    G --> H[Safari on the Mac, iPhone and iPad]
{{< /mermaid >}}

When you build your app for the Mac or the iPhone, the extension goes in with it, and the certificate wizard creates its identifiers along with the app's. There's nothing to turn on. The app your users already have from the App Store puts your extension in their Safari, and they switch it on in Safari's settings.

One rule follows from Apple's design: Safari needs a real app around the extension. A project that's only an extension builds for the other browsers.

## What you could do with one

We looked for this feature in 86 of the 116 tools we [compared this week](/vs/). None of them lists browser extensions as a target, and one, Blazor, has a package for it from a third party. There are good tools that make only extensions, such as WXT and Plasmo. They give you the extension. The app, the server and the store submission stay with you.

If you have an app already, start with one of these:

- **A budgeting app** that reads the order total off the page and records it in one click.
- **A read-later, recipe or shopping app** with a *Save* on every page, and your server to carry it to every device.
- **A help desk or CRM** that shows the customer's record beside the inbox.
- **An onboarding guide** for the setup step on someone else's website that loses you the most customers.

If your web app is built with Codename One, it can get a companion extension too, from Java, Kotlin, or Python. Its badge shows the unread count, and its widgets and live activities appear in the popup without new code. Two lines of configuration name your app's address and the sites a guide may visit:

```properties
codename1.arg.javascript.extension.appUrls=https://app.example.com/*
codename1.arg.javascript.extension.guideHosts=https://portal.example.org/*
```

## One more shelf with few rivals

Yesterday's post was about {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="being the only choice in a small store" >}}. Extension galleries are small stores that people forget to call stores. Somebody who searches one has a problem right now, in the browser, and the good answers from a phone app's category are often missing there. Being in Safari as well puts you in a smaller crowd again.

And once it's pinned, an extension is visible all day, with your icon and a number on it. Your app on the second page of the home screen doesn't get that.

The guide's chapter on [browser extensions](/developer-guide/#_browser_extensions) covers messages, side panels, keyboard shortcuts and store submission, and the [browser extensions page](/browser-extensions/) has the short version. Our console will get its own guides next. If one ever takes you by the hand through Apple's developer site, you'll know how all of this started.

Tomorrow: {{< post-link path="/blog/see-every-screen-your-agent-broke" text="See Every Screen Your Agent Broke" >}}. More places to run also means more screens to check.
