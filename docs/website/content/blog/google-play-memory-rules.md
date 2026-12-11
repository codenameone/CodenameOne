---
title: "Google Play Will Rank Apps by Memory. Here's What Changed in Your Build."
slug: google-play-memory-rules
url: /blog/google-play-memory-rules/
date: '2026-12-14'
author: Shai Almog
description: "From February 15, 2027 Google Play measures every app's memory per device tier, caps bitmap memory in the background, and requires large apps to be optimized, shrunk and obfuscated, or risk losing visibility. Codename One Android builds now run R8 optimization by default and drop decoded images when the app goes to the background. Play Integrity also gained Standard requests that answer in a fraction of a second."
feed_html: "<img src=\"https://www.codenameone.com/blog/google-play-memory-rules.jpg\" alt=\"Google Play memory rules\" /> Play's new memory and DEX rules start February 15, 2027. Codename One apps now optimize with R8 and release background bitmaps by default, and Play Integrity checks got fast enough to run on every sensitive action."
series: ["release-2026-12-11"]
---

![Google Play memory rules](/blog/google-play-memory-rules.jpg)

Google just told Android developers that bloat now has a price. From February 15, 2027, Google Play holds apps to memory limits measured on real devices, and an app that exceeds them "may affect your app's visibility and publishing capabilities on Google Play." Read that again. An app that uses too much memory can drop in search results.

The rules are in Google's [Memory Usage Optimization](https://support.google.com/googleplay/android-developer/answer/18852573) preview. If you build on Codename One, rebuild with this release and the framework's part of both rules is handled. Your own images are still yours to watch. Here's what we changed.

## What Google measures

Google takes your app's anonymous memory plus swap, and its bitmap memory, as a daily 90th percentile over a rolling seven days in Android vitals. The limits depend on how much RAM the device has and on what your app is doing at the time:

| Device RAM | Foreground | User-perceived service | Background |
| --- | --- | --- | --- |
| 4 GB | 2 GB | 1 GB | 1 GB |
| 6 GB | 2.25 GB | 1.25 GB | 1.25 GB |
| 8 GB | 2.25 GB | 1.5 GB | 1.5 GB |
| 12 GB | 3.25 GB | 1.75 GB | 1.75 GB |
| 16 GB | 4.25 GB | 2 GB | 2 GB |

Bitmaps get their own budget: 200 MB in the background and 400 MB once the app is cached, and Google tells apps to release them when they leave the foreground. Games get higher limits.

The second rule is about code. Apps with more than 10 MB of DEX must show at least 25% on each of three measures: obfuscation, optimization, and shrinking.

These numbers sound generous until you remember what most Android apps carry. A WebView-based app runs a browser engine. A React Native app runs a JavaScript engine next to the views. A Compose app ships the Compose runtime and builds a node tree for every screen. Each of those layers counts against the same budget your own code does.

## Why Codename One apps start ahead

A Codename One app is your Java code, compiled for the platform, drawing its own UI on one surface. There's no browser engine, no JavaScript engine and no second UI toolkit underneath. On Android the app is a single activity with one rendering pipeline, so the memory a screen costs is the memory its components and images actually use.

Images are where the remaining risk is, and that's where we went this week.

## Bitmaps leave when your app does

Decoded images are the biggest thing a typical app holds in memory. Codename One already keeps its decoded copies, the bitmap behind an `EncodedImage`, scaled copies, RGB arrays, behind soft references, so the system could reclaim them under pressure. But "could" isn't what Google measures. Google measures what you hold.

Now the Android port registers for the system's trim callbacks, and when your app's UI is hidden it clears every one of those cached images immediately:

{{< mermaid >}}
flowchart LR
    F[App in foreground<br/>images decoded and cached] --> H[User switches away]
    H --> T[onTrimMemory<br/>TRIM_MEMORY_UI_HIDDEN]
    T --> C[Every cached bitmap,<br/>scaled copy and RGB array released]
    C --> B[Background bitmap memory<br/>close to zero]
    B --> R[User comes back]
    R --> D[Images decode again on the next paint]
{{< /mermaid >}}

That matches exactly what Google asks for, and it needs no code from you. Your own soft references to anything else are left alone. When the user returns, images decode again as they're painted, which costs a few milliseconds on the first frame and keeps you well inside the background budget.

## All three DEX measures, on by default

Release builds of Codename One apps have always been shrunk and obfuscated. Optimization was the missing third. The build carried a `-dontoptimize` flag that dated back to the ProGuard era, so R8 renamed and removed code but never optimized it, and that measure sat close to zero.

That flag is gone. Release builds now use R8 with optimization, so the inlining, class merging and dead branch removal R8 does are on, and all three measures Google checks are covered. Smaller DEX loads faster and takes less memory, which helps with the first rule too.

If an optimized build ever misbehaves, there's a way back:

```properties
codename1.arg.android.dontOptimize=true
```

You shouldn't need it. Codename One generates no reflection-based code paths, which is the usual thing that breaks under R8 optimization, and we ran our full Android test app through the optimized build before switching the default.

## Play Integrity checks fast enough for every action

The same release improves something adjacent: proving that a request comes from your real app on a real device. `DeviceIntegrity` has supported Google Play Integrity's classic requests and Apple's App Attest for a while. Classic requests take seconds, so most apps check once at sign-in and hope.

Android now gets Standard requests too. The token provider is prepared when the app starts, so a check answers in a fraction of a second, and you can bind it to the exact action you're protecting:

```java {class="cn1-no-try"}
String transfer = "IL620108000000099999999|250.00|" + System.currentTimeMillis();
String hash = Hash.toHex(Hash.sha256(StringUtil.getBytes(transfer)));
DeviceIntegrity.requestStandardIntegrityToken(hash).onResult((token, err) -> {
    if (err != null) {
        // untrusted: ask for a second factor, or fall back to requestIntegrityToken
        return;
    }
    // send the token and the transfer to your server
});
```

Your server decodes the token with Google, recomputes the SHA-256 of the transfer, and compares it to the hash inside the token. If someone tampers with the amount between the phone and the server, the hashes don't match. Google protects Standard tokens against replay, so you don't need a nonce table either. Turn it on with two build hints:

```properties
codename1.arg.android.playIntegrity=true
codename1.arg.android.playIntegrity.cloudProjectNumber=123456789012
```

On iOS, `ios.appAttest=true` backs the classic call, so one server endpoint can verify both platforms. The Security chapter of the [developer guide](/developer-guide/), under platform attestation, covers the server side for both.

## What to do before February

If your app is built with Codename One, rebuild it with the current release and you're on the right side of both rules. Then open Android vitals in the Play Console and look at the memory numbers yourself, because Google will be.

If your app isn't built with Codename One, now is a good time to ask how much of its memory is your code and how much is the framework underneath it.

Tomorrow: {{< post-link path="/blog/card-terminals-and-pos-hardware" text="card payments and a whole register, from Java" >}}.
