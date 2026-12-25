---
title: One Release. Every Store Your Users Shop In.
url: /app-distribution/
layout: product
description: "Release one app to the App Store, Google Play, Samsung, Huawei, Amazon, the Microsoft Store, Steam, winget, Homebrew, Flathub and more, with each store's billing and one update policy per store."
product:
  eyebrow: Distribution
  sub: "Your rivals are in two stores because the third is a week of work. For you it's a checkbox."
  ctas:
  - label: Create a project
    href: /initializr/
    event: dist-hero-project
  - label: See pricing
    href: /pricing/
    event: dist-hero-pricing
    variant: secondary
  visual:
    img: /blog/media-1225/console-submissions.png
    alt: Setting up App Store Connect and Huawei AppGallery in the console
  tldr:
  - big: 41 channels
    text: "App stores, desktop package managers, games and TV, in one console."
  - big: 18 automatic
    text: "Uploaded for you with each release. Most of the rest get a package that is ready to send."
  - big: 0% of revenue
    text: "Sell through each store's own billing, or your own Stripe or Paddle account on the web and desktop. We take no cut."
  - big: No Mac needed
    text: iPhone and Mac apps are built and signed in the cloud.
  sections:
  - kind: split
    eyebrow: Coverage
    title: Two stores is where everyone else stops
    sub: "Connect a store once. After that, a release goes to every connected store the build fits."
    body: "Your phone app is a native desktop app and a web app as well, so the same project fills shelves your rivals never think about."
    visual:
      charts:
      - title: How a release reaches 41 channels
        unit: number of channels
        bars:
        - name: Uploaded for you
          value: '18'
          pct: 100.0
        - name: Package prepared for you
          value: '14'
          pct: 77.8
        - name: Listed, automatic upload coming
          value: '7'
          pct: 38.9
          ref: true
        - name: Pull request opened for you
          value: '2'
          pct: 11.1
    detail: |-
      | | Channels |
      |---|---|
      | **Uploaded for you** (18) | App Store, Google Play, Managed Google Play, Samsung Galaxy Store, Huawei AppGallery, Amazon Appstore, Honor, OPPO, vivo, RuStore, Microsoft Store, winget, Scoop, Homebrew, AppImageHub, Steam, a hosted AltStore source and a hosted apt repository |
      | **Pull request opened for you** (2) | Flathub, F-Droid |
      | **Package prepared, you upload** (14) | EU and Japan iOS marketplaces, Aptoide, APKPure, Uptodown, ONE Store, Indus Appstore, Palm Store, Tencent MyApp, Setapp, GOG, Game Jolt, Samsung TV, LG TV, Microsoft Intune |
      | **Listed, automatic upload coming** (7) | Xiaomi GetApps, Meta Horizon, Snap Store, Chocolatey, Arch User Repository, itch.io, Epic Games Store |

      Most stores ask you to create the app and make the first submission by hand. After that, updates go through the console.
    detail_title: All 41 channels
  - kind: cards
    eyebrow: Where to go
    title: Be the only good app on a small shelf
    sub: "Four users who found you on purpose, and tell their friends, beat four hundred who tried ten apps that afternoon."
    cards:
    - title: Galaxy Store and AppGallery
      text: "They come with the phone, and an app that runs without Google services has far fewer rivals."
    - title: winget and Homebrew
      text: "Developers and administrators install from here, and then recommend it to everybody else."
    - title: Flathub
      text: "Linux users who went looking for a native app in your category, and found one."
    - title: Steam
      text: More than games, and the Steam Deck as well.
    - title: Amazon Appstore
      text: The store on Fire tablets, in kitchens and children's rooms.
    - title: Browser galleries
      text: "The same project can be a [browser extension](/browser-extensions/)."
  - kind: split
    reverse: true
    eyebrow: Get paid
    title: Every store's billing, the same purchase code
    sub: "A store that isn't Google Play usually has its own billing SDK. That's where most teams give up."
    body: "List the stores in your settings. One APK carries their billing and uses the one that belongs to the store it came from. Your purchase code doesn't change, and a subscriber on the iPhone is a subscriber on the desktop."
    visual:
      code: codename1.arg.android.billing.stores=huawei,samsung,rustore
      lang: properties
  - kind: split
    eyebrow: Grow
    title: Every install can bring the next one
    sub: "An invite that survives the trip through the app store, so you know who brought whom."
    body: "If each user brings half a user, 100 installs become 200. At 0.8 they become 500. {{< post-link path=\"/blog/invite-link-through-app-store\" text=\"How invites work\" >}}."
    visual:
      charts:
      - title: What 100 installs turn into
        unit: by the number of friends each user brings
        bars:
        - name: None
          value: '100'
          pct: 20.0
          ref: true
        - name: '0.5'
          value: '200'
          pct: 40.0
        - name: '0.8'
          value: '500'
          pct: 100.0
      caption: The sum of the series 100 / (1 - k).
  - kind: split
    reverse: true
    eyebrow: Stay current
    title: Move everyone off the bad build today
    sub: "Set a minimum and a recommended version for each store, and installed apps follow, without a new release."
    body: "Older installs get a prompt that opens the store that user came from. Analytics shows which store each user came from, so you can see where the good ones are."
    visual:
      code: AppUpdates.enforce();
      lang: java {class="cn1-no-try"}
      caption: Call it from `start()`, after your first form is showing.
  final:
    title: Search your keyword in five small stores
    text: "Connect the two emptiest. Start with a free account, and see the [pricing page](/pricing/) for submissions."
    ctas:
    - label: Create a project
      href: /initializr/
      event: dist-final-project
    - label: See pricing
      href: /pricing/
      event: dist-final-pricing
      variant: secondary
---
{{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="Be the only choice in a small store" >}} explains how to pick them.
