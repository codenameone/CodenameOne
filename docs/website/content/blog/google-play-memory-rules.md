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

## What the trim code actually does

The change is small, and it's worth reading because it shows why "soft references" weren't enough. Android's runtime clears a `SoftReference` only when the heap is close to exhausted. A backgrounded app with plenty of headroom therefore kept every decoded bitmap until the system killed it, and that's precisely the memory Google samples.

So the port now remembers every soft reference it hands out for a cache value. It tracks images, bitmaps, and the pixel and encoded arrays the caches hold, and nothing else:

```java {class="cn1-no-try"}
SoftReference ref = new SoftReference(o);
if (o instanceof com.codename1.ui.Image || o instanceof Bitmap
        || o instanceof int[] || o instanceof byte[]) {
    LIVE_SOFT_REFS.put(ref, Boolean.TRUE);
}
return ref;
```

That filter matters. Core also uses soft references as handles to objects that are alive elsewhere, such as JavaScript objects in a `BrowserComponent` bridge and layout registries. Clearing one of those empties the handle while the object stays alive, which breaks it and frees nothing. The map is weakly keyed, so once a cache drops its reference the entry disappears too.

The callback is registered once per process, on the application context rather than on the activity:

```java {class="cn1-no-try"}
app.registerComponentCallbacks(new ComponentCallbacks2() {
    @Override
    public void onTrimMemory(int level) {
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            trimCaches();
        }
    }
    // onLowMemory and onConfigurationChanged do nothing
});
```

An activity stops getting callbacks once it's destroyed, yet a cached process with no activity is exactly the state Google measures. The application context hears about it either way.

| Trim level | What it means | What Codename One does |
| --- | --- | --- |
| Below `TRIM_MEMORY_UI_HIDDEN` | The app is visible and the system is tight | Nothing, so the screen never flickers or re-decodes |
| `TRIM_MEMORY_UI_HIDDEN` | The user left the app | Clears every tracked cache reference |
| Higher levels | The process is a candidate for reclaiming | Clears them again, which is cheap when they're already empty |

`onLowMemory` is deliberately ignored, because it also arrives while the app is visible and clearing every image there would re-decode the screen the user is looking at. And `trimCaches` doesn't call `System.gc()`. The cleared bitmaps are unreachable, and the runtime's own background collection reclaims them and their native pixel memory. The iOS port already dropped its equivalent cache when the app entered the background, so both platforms now behave the same way.

Images you hold in your own fields stay exactly where they are. If your app keeps a list of 300 full-resolution photos in a static `ArrayList`, the framework can't free those for you. Hold an `EncodedImage` or a `URLImage` instead, and the decoded copy goes away with the rest.

## Read your own numbers in Android vitals

Don't take my word for any of this. The data is already in your Play Console:

1. Open the app in the Play Console and go to **Monitor and improve**, then **Android vitals**.
2. Look at the memory metrics. Google reports them per device RAM tier and per process state, the same axes as the table above.
3. Compare the 90th percentile in each row with Google's limit for that tier, and filter by app version so you see the build you shipped before this release next to the one after.
4. For the DEX rule, open **App bundle explorer**, pick a release, and look at the obfuscation, optimization and shrinking figures.

The background bitmap number is the one this release moves the most. Rebuild, ship to a testing track, and the next week of data shows the difference.

{{< mermaid >}}
flowchart LR
    A[Rebuild with this release] --> B[Upload to a testing track]
    B --> C[Seven days of vitals data]
    C --> D{P90 under the limit<br/>for every RAM tier?}
    D -- Yes --> E[Promote to production]
    D -- No --> F[Find the images your code holds]
    F --> A
{{< /mermaid >}}

## All three DEX measures, on by default

Release builds of Codename One apps have always been shrunk and obfuscated. Optimization was the missing third. The build carried a `-dontoptimize` flag that dated back to the ProGuard era, so R8 renamed and removed code but never optimized it, and that measure sat close to zero.

That flag is gone. Release builds now use R8 with optimization, so the inlining, class merging and dead branch removal R8 does are on, and all three measures Google checks are covered. Smaller DEX loads faster and takes less memory, which helps with the first rule too.

If an optimized build ever misbehaves, there's a way back:

```properties
codename1.arg.android.dontOptimize=true
```

You shouldn't need it, and here's when you would. Optimization inlines methods, merges classes and removes branches it can prove dead. Code that finds a class or method by name at run time is invisible to that analysis. So if a native interface of yours, a third-party library pulled in with `android.gradleDep`, or an SDK of your own looks things up by reflection, and a release build crashes or misbehaves where the debug build doesn't, set the hint and rebuild. If the problem goes away, keep rules for that library in its own ProGuard config, then remove the hint, because the hint costs you the optimization measure again.

The details of the switch, for anyone who reads generated Gradle files:

| | Before | Now |
| --- | --- | --- |
| Generated `proguard.cfg` | Always carried `-dontoptimize` | Carries it only when `android.dontOptimize=true` |
| Default ProGuard file | `proguard-android.txt` on older AGP | Always `proguard-android-optimize.txt` |
| R8 full mode | Off | Still off |
| Play's optimization measure | Close to zero | Covered |

The flag dated back to ProGuard, whose optimizer broke reflection and native interfaces. It survived the move to R8 without anyone noticing, until Google started measuring. The setting lives in one place in the generated `proguard.cfg`, because R8 honors `-dontoptimize` from any config file, so the escape hatch still works whichever default file the build uses. We ran our full Android test app through the optimized build before switching the default.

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

Here's the whole round trip for a Standard request. Notice that the decision happens on your server, never on the phone:

{{< mermaid >}}
sequenceDiagram
    participant App as Your app
    participant Play as Play Integrity on the device
    participant Srv as Your server
    participant G as Google Play Integrity API
    Note over App,Play: App start: token provider prepared in the background
    App->>App: hash = SHA-256(account | amount | time)
    App->>Play: requestStandardIntegrityToken(hash)
    Play-->>App: token (a few hundred ms)
    App->>Srv: transfer + token
    Srv->>G: decode token
    G-->>Srv: verdict with requestDetails.requestHash
    Srv->>Srv: recompute hash from the transfer and compare
    Srv->>Srv: check device and app verdicts
    Srv-->>App: allow, or ask for a second factor
{{< /mermaid >}}

The server's checklist is short:

1. Decode the token with Google's Play Integrity API, using the credentials of the Cloud project you linked in the Play Console.
2. Recompute the SHA-256 from the transfer you received, and compare it with `requestDetails.requestHash`. A mismatch means the request changed in transit.
3. Check `requestDetails.timestampMillis` and refuse a verdict older than a window you choose, a few minutes at most. The hash ties the verdict to this transfer, not to this moment.
4. Check the app verdict, so a repackaged build fails, and the device verdict, so hidden root and unlocked bootloaders fail.
5. Decide. Allow, block, or ask for step-up authentication.

The provider is prepared again on its own when Google reports it expired, and concurrent requests wait for a preparation already in flight, so you never write retry logic for the warm-up.

## Classic requests and App Attest

Standard requests exist only on Google Play. For sign-in, for iOS, and for anything that should run the same everywhere, the classic call takes a nonce your server issued:

```java {class="cn1-no-try"}
if (!DeviceIntegrity.isAttestationSupported()) {
    // simulator, unsupported port, or the build hint is off
    requireSecondFactor();
    return;
}
DeviceIntegrity.requestIntegrityToken(serverNonce).onResult((token, err) -> {
    if (err != null) {
        requireSecondFactor();
        return;
    }
    // POST the token and the nonce to your server
});
```

| | Classic (Android) | Standard (Android) | App Attest (iOS) |
| --- | --- | --- | --- |
| Call | `requestIntegrityToken(nonce)` | `requestStandardIntegrityToken(hash)` | `requestIntegrityToken(nonce)` |
| Speed | Seconds | A few hundred milliseconds | Fast after the first attestation |
| Bound to | A server nonce | A hash of the action | A server nonce |
| Replay protection | Your nonce table | Google's | Your nonce table and a counter |
| Build hints | `android.playIntegrity=true` | Plus `android.playIntegrity.cloudProjectNumber` | `ios.appAttest=true` |
| Best for | Sign-in, occasional checks | Every sensitive action | Everything on iOS |

On iOS, `ios.appAttest=true` backs the classic call, so one server endpoint can verify both platforms. Apple's model differs from Google's. The device generates a hardware key once and attests it once, and every later request is a cheap assertion signed by that key. Codename One prefixes the token so your server can tell the two apart:

```text
cn1aa1:attest:<base64 keyId>:<base64 attestationObject>
cn1aa1:assert:<base64 keyId>:<base64 assertion>:<base64 clientData>
```

The first token in a device's life is an attestation, and your server stores the public key from it. Every token after that is an assertion your server checks against the stored key. Two calls keep that state machine correct:

```java {class="cn1-no-try"}
// after your server accepted the attestation and recorded the key
DeviceIntegrity.confirmAttestation(keyId);

// only when your server says it doesn't know this key
// (reinstall, restore from backup, key invalidated by the OS)
DeviceIntegrity.resetAttestation();
```

`confirmAttestation` tells the client the key is registered, so it moves on to assertions right away instead of waiting out a short grace period. `resetAttestation` throws the key away and attests a fresh one. Call it only for an unknown key, never on every failure, because Apple rate limits attestation and a retry loop gets your app throttled.

{{< guide-block >}}
<img src="/blog/media-1211/security-integrity-trust-boundary.svg" alt="The device integrity trust boundary: launch-time guards and the runtime report run on the device, while only attestation evidence is something your server can verify and act on" loading="lazy" style="width:100%;height:auto;margin:24px 0" />
{{< /guide-block >}}

The diagram is the rule to remember. Root checks and the runtime report run on a device the attacker may control, so they're great for warnings and for user experience, and useless as a gate. Attestation carries evidence the platform signed, and your server is the only place that should act on it. If you'd rather not build the verification, key storage and rotation yourself, [App Shield](/developer-guide/#app-shield) is this same API with all of that already built. The [Security chapter](/developer-guide/) of the developer guide covers the rest of `DeviceIntegrity`, including accessibility abuse and tapjacking defenses.

## What to do before February

If your app is built with Codename One, rebuild it with the current release and you're on the right side of both rules. Then open Android vitals in the Play Console and look at the memory numbers yourself, because Google will be.

If your app isn't built with Codename One, now is a good time to ask how much of its memory is your code and how much is the framework underneath it.

Tomorrow: {{< post-link path="/blog/card-terminals-and-pos-hardware" text="card payments and a whole register, from Java" >}}.
