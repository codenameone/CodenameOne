---
title: "Firebase, Supabase and Twenty New Components for Your App"
slug: firebase-supabase-and-twenty-new-components
url: /blog/firebase-supabase-and-twenty-new-components/
date: '2026-12-10'
author: Shai Almog
description: "Codename One now talks to Firebase (Firestore, Storage, Auth, Remote Config) and Supabase (auth, Postgres queries, storage, realtime) over REST on every platform, with no native SDK. Core also gained twenty components such as SwipeDeck, SlideToConfirm and CreditCardField, plus haptics, battery, picture in picture, casting, Apple Pay and Google Pay, map clustering and desktop tray icons."
feed_html: "<img src=\"https://www.codenameone.com/blog/firebase-supabase-and-twenty-new-components.jpg\" alt=\"Firebase, Supabase and twenty new components\" /> Firebase and Supabase clients for every platform, twenty new components and a batch of device and desktop services."
series: ["release-2026-12-04"]
---

![Firebase, Supabase and twenty new components](/blog/firebase-supabase-and-twenty-new-components.jpg)

Last Friday I argued that an app should start at [$0, then $1, then real money](/blog/server-for-1-dollar-per-month/), in that order. The $0 stage is somebody else's free tier, and for most mobile developers that means Firebase or Supabase. Until this week, using either from Codename One meant a cn1lib per platform or hand-rolled REST calls. Now both are in core.

## Firebase, without the native SDK

`com.codename1.cloud.firebase` talks to Firebase over its REST APIs. No CocoaPods, no Gradle plugin, no `google-services.json` wired into each build. The same code runs on iOS, Android, desktop and the web.

```java {class="cn1-no-try"}
Firestore db = new Firestore("my-project");
db.setTokenProvider(authTokens);

Map<String, Object> city = new HashMap<>();
city.put("name", "Tel Aviv");
city.put("population", 474530);
db.set("cities/tlv", city).ready(doc -> Log.p("Saved " + doc));

db.get("cities/tlv").ready(doc -> Log.p("Loaded " + doc));
```

What's covered:

- **Firestore:** documents, collections, structured queries, batched writes, geo points, and live snapshot listeners that stream changes, falling back to polling where streaming isn't possible.
- **Storage:** uploads and downloads, with resumable uploads for big files on bad connections.
- **Auth:** a token provider that signs users in and keeps their ID token fresh.
- **Remote Config:** feature flags and settings you change without shipping a build.

## Supabase, Postgres included

`com.codename1.cloud.supabase` covers the Supabase stack: auth, PostgREST queries against your Postgres tables, storage buckets, and realtime channels.

```java {class="cn1-no-try"}
Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");

supabase.from("messages").select("id,body,author")
        .eq("room", "general").order("id", false).limit(50)
        .execute().ready(rows -> showMessages(rows));

supabase.realtime().channel("room1")
        .onPostgresChanges("INSERT", "public", "messages", null, change -> addMessage(change))
        .subscribe();
```

A chat app's backend is those two calls. If the app takes off and you outgrow the free tier, that's a good problem, and the move to your own Codename One backend is a weekend because both sides are Java.

## Twenty new components

These are the components I kept seeing developers build by hand, badly, in every other app:

| Component | What it's for |
| --- | --- |
| `SwipeDeck` | A stack of cards you swipe left or right |
| `SlideToConfirm` | Slide to pay, slide to unlock, slide to delete |
| `CreditCardField` | Card number entry that detects the brand and formats as you type |
| `CountryPicker` | Countries with flags and dialing codes |
| `RatingBar` | Stars, tapped or dragged |
| `StepFlow` | A numbered wizard with progress |
| `Avatar`, `AvatarGroup` | Initials or photos, stacked |
| `Banner` | An important message inside the page, with actions and a close button |
| `Breadcrumbs`, `Paginator` | Navigation for deep or long content |
| `CircularSlider` | A dial for volume, temperature or time |
| `AnimatedNumber`, `TypewriterLabel` | Counters that roll, text that types itself |
| `Confetti` | For the moment the user finishes something |
| `CropOverlay`, `PinchZoom`, `ZoomContainer` | Cropping and zooming images |
| `IconMorph` | One icon animating into another |
| `SplitButton` | A main action with a menu of alternatives |

Existing components got upgrades too: sheets with half height detents, a collapsing toolbar, and date ranges in the picker. `InputMask` formats any text field as you type (phone numbers, dates, IBANs), and `Linkify` turns URLs, emails and phone numbers in text into links.

## Device services

- `Haptics` with impact, selection and success, warning and error feedback.
- `Battery`, `ScreenBrightness` and `SystemBars` for the edges of the screen.
- `Permissions`, one place to ask for and check runtime permissions.
- `AppUpdates`, to tell users a new version is out.
- `PictureInPicture`, `MediaLibrary`, and casting to Chromecast with `GoogleCast`.
- `BackgroundTransfer` for downloads that continue when the app isn't in front.
- `PlatformPay` for Apple Pay and Google Pay.
- `DynamicColors`, which picks up the user's Material You palette on Android.
- On maps, `MarkerClusterer` for thousands of pins and `PlacesAutocomplete` for address search.
- PDF417, Aztec and Data Matrix barcode encoders alongside QR codes.

## And the desktop

Codename One desktop apps gained a `SystemTray` icon with a menu, `GlobalHotkeys` that fire even while another app has focus, where the platform allows it, and native `DesktopNotifications`. The things that make a desktop app feel like it belongs on the machine.

## Try it

Every one of these is in core, documented in the [developer guide](/developer-guide/), and works from any project generated by the [Initializr](https://start.codenameone.com/). Point your agent at our [llms.txt](/llms.txt) and ask for a Supabase chat app with a `SwipeDeck` front end. That's the whole week: start free, prove it, and spend a dollar when it works.
