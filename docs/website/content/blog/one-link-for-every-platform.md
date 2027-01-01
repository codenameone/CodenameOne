---
title: "One Link for Every Platform"
slug: one-link-for-every-platform
url: /blog/one-link-for-every-platform/
date: '2027-01-05'
author: Shai Almog
description: "Put cn1.co/your-app on the poster. iPhones go to the App Store, Androids to Google Play, and computers get their own download with a QR code for the phone. It's free on every plan. Plus a shorter route through Google Play's rule of 12 testers for 14 days."
feed_html: "<img src=\"https://www.codenameone.com/blog/one-link-for-every-platform.jpg\" alt=\"One link for every platform\" /> One short address and QR code that send every visitor to the right store, free on every plan."
series: ["release-2027-01-01"]
---

![One link for every platform](/blog/one-link-for-every-platform.jpg)

You're at a meetup. Somebody likes your app and asks where to get it. You say "search for Orbit in the store." They find eleven apps called Orbit, and yours is ninth.

Or you have a flyer. It has an App Store badge, a Google Play badge, and a QR code that goes to one of them. Which one did you pick? Half the people who scan it land in the wrong store.

Now it's one address:

```text
https://cn1.co/orbit
```

## Where it goes

It looks at the device and does the obvious thing. A phone with one store configured goes straight to that store. Everyone else gets this page, with their own platform on top:

{{< guide-block >}}
<figure style="margin:24px auto;max-width:360px"><img src="/blog/media-0101/install-page.png" alt="The install page of an app on a Windows computer, with a download button, a QR code and links to the other platforms" loading="lazy" style="width:100%;height:auto" /><figcaption>What a visitor on Windows sees, for an example app.</figcaption></figure>
{{< /guide-block >}}

The QR code is the part I like. Someone reads about your app on their work computer, points a phone at the screen, and they're in the right store before they've forgotten why.

{{< mermaid >}}
flowchart LR
    A["cn1.co/orbit"] --> B{"What are you on?"}
    B -->|iPhone| C[App Store]
    B -->|Android| D[Google Play]
    B -->|Huawei or Amazon device| E[Its own store first]
    B -->|Computer| F["Your download, and a QR code"]
{{< /mermaid >}}

It knows 21 destinations, including Samsung, Huawei, Amazon, F-Droid, the Microsoft Store, Flathub, the Snap Store, TestFlight, a plain APK and your web app. If you took last week's advice and {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="went into the small stores" >}}, this is how people find them.

**It's free on every plan.** The link, the page and the QR code.

## Set it up in two minutes

Add the places your app lives to `codenameone_settings.properties`, and leave out the rest:

```properties
codename1.arg.install.slug=orbit
codename1.arg.install.appstore=https://apps.apple.com/app/id1234567890
codename1.arg.install.play=https://play.google.com/store/apps/details?id=com.example.orbit
codename1.arg.install.flathub=https://flathub.org/apps/com.example.orbit
codename1.arg.install.windows=https://example.com/downloads/orbit-setup.exe
```

Then publish it:

```bash
mvn cn1:install-link
```

With Gradle it's `./gradlew cn1InstallLink`. It prints your link and saves the QR code as `install-link.svg`, ready for the printer. Run it once before you print anything, because names are first come, first served, and it tells you if yours is taken.

After that you can forget about it. A release build on our cloud updates the page with the new version, and when a submission made through us goes live, its store appears on the page by itself.

Short names won't last. Go and get yours.

## Invites use it too

The same address works for {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="invites" >}}. Set `invite.domain` to `cn1.co` and `invite.slug` to the slug from your invite settings, and your users share `cn1.co/orbit/X7K2` with their friends. On Google Play the code survives the installation, so you know who brought whom. On an iPhone the App Clip carries it, once you've registered the address in App Store Connect. The [guide has the steps](/developer-guide/app-store-submission/#install-link).

Short links get shared more than long ones. They also survive being read out loud, which is how most recommendations still happen.

## Google wants twelve testers for fourteen days

If you opened a personal Google Play account after November 13, 2023, you can't just publish. Google wants a closed test with [at least 12 testers, opted in for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465).

So you go looking for twelve people, and each one has to be on a list in Play Console before the link works for them. Until now our {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="beta signup page" >}} got around that with a Google Group your testers had to join first. It's one more step, and every step loses you people.

The group is gone. Closed and internal tests work with a plain email list:

![Approved testers in the build console, with buttons to copy their addresses and to confirm they were added](/blog/media-0101/beta-console-play-list.png)

1. People sign up on your page and you approve them.
2. Press *Copy addresses* and paste them into your test's email list in Play Console. Save the list.
3. Press *I've added them*. Everybody you copied gets the link by email.

We wait for step three on purpose. Google's link doesn't work for an address that isn't on the list yet, and a tester who hits an error page doesn't come back.

Moving a program you already have? People who got an email before aren't queued again. If some of them aren't in the test yet, take their addresses from *Export approved*.

If your account can use open testing, it's simpler still. Approve a tester and the link goes out at once.

We eat our own cooking here. **[Codename One Instant](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** runs your Java or Python on a real iPhone in seconds, and that link is one of these signup pages. Join the beta and you'll see what your own testers would see.

## Before the next meetup

Run `mvn cn1:install-link`, print the QR code on a sticker, and put it on your laptop. The next time somebody asks where to get your app, turn the laptop around.

Tomorrow: {{< post-link path="/blog/write-a-python-app-in-a-browser-tab" text="Write a Python App in a Browser Tab" >}}.
