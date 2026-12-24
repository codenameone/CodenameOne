---
title: What Only Codename One Ships
url: /where-we-win/
layout: product
description: "Features a Codename One app gets from the framework and its cloud with no extra vendor: 136 UI components, 3D, spatial sound, video editing, Bluetooth, NFC, card terminals, LLM clients, PDF, app attestation, over-the-air certificate pinning, a secrets vault, crash reports filed as GitHub issues, analytics with invite attribution, purchase validation, store submission, kanban boards and more."
keywords:
- Codename One security
- app attestation
- certificate pinning
- mobile secrets vault
- crash reporting GitHub issues
- invite attribution
- cross-platform features
product:
  eyebrow: One stack, one account
  sub: "Other frameworks draw your screens and wish you luck. We ship the screens, the server, the security, the stores and the users who find you there."
  ctas:
  - label: Create a project
    href: /initializr/
    event: win-hero-project
  - label: Compare frameworks
    href: /vs/
    event: win-hero-compare
    variant: secondary
  visual:
    charts:
    - title: Features built into the framework
      unit: of the 26 in the table below
      bars:
      - name: Codename One
        value: '26'
        pct: 100.0
      - name: Qt
        value: '12'
        pct: 46.2
        ref: true
      - name: Electron
        value: '9'
        pct: 34.6
        ref: true
      - name: .NET MAUI
        value: '6'
        pct: 23.1
        ref: true
      - name: Uno Platform
        value: '6'
        pct: 23.1
        ref: true
      - name: Tauri
        value: '4'
        pct: 15.4
        ref: true
      - name: Ionic and Capacitor
        value: '2'
        pct: 7.7
        ref: true
      - name: Flutter
        value: '1'
        pct: 3.8
        ref: true
      - name: Avalonia
        value: '1'
        pct: 3.8
        ref: true
      - name: React Native
        value: '0'
        pct: 0
        ref: true
      - name: Kotlin Multiplatform
        value: '0'
        pct: 0
        ref: true
    caption: "The rest are packages you choose and maintain, code you write per platform, or missing."
  tldr:
  - big: 26 of 26
    text: "features built in, from 3D to PDF. The closest framework has 12."
  - big: '136'
    text: "UI components in the core, down to the Gantt chart and the kanban board."
  - big: 12 jobs
    text: "that usually mean 12 vendors: crash reports, subscriptions, push, invites, store uploads and more."
  - big: '0'
    text: "third-party runtime dependencies in the core. A hello world on Actix pulls in 138."
  sections:
  - kind: matrix
    eyebrow: The framework
    title: Stop shopping for packages
    sub: "Every square that isn't built in is a package to pick, check, wire up on each platform and replace when its author moves on."
    visual:
      img: /blog/media-1225/capabilities.svg
      alt: "A grid of 26 features against ten other frameworks, showing which are built in, official packages, third party or missing"
    matrix_title: Every cell, with its source
    detail: |-
      - **Media:** 3D scenes loaded from glTF with lights and materials, spatial and surround sound (HRTF panning and 5.1 mixing), video recording, and video editing with frame access and export.
      - **Hardware:** motion sensors, Bluetooth LE, NFC, card payment terminals and point-of-sale printers and scanners, ultra-wideband ranging, health data, CarPlay and Android Auto, and smart-home accessories.
      - **AI:** clients for cloud and on-device language models with tool calls, and on-device vision for barcodes, text, faces and poses.
      - **Documents:** PDF creation, viewing and signing, a spreadsheet engine that reads and writes XLSX and ODS, rich text and word processing, charts and maps.

      All of it is one API you call from Java, Kotlin or Python, on every platform whose OS and hardware offer the feature. Qt, .NET MAUI and Electron ship parts of this list, and the table says which.
    detail_title: What the features are
  - kind: cards
    eyebrow: The vendors you don't need
    title: One account in place of a dozen
    sub: "Each of these is normally an SDK, a contract, a bill and a privacy policy. Here they come with the framework and its cloud. Keep a vendor you love, since the APIs take providers."
    cards:
    - title: Push
      text: "One API for every platform's push service, sent from our cloud or your own server."
      instead: OneSignal
    - title: Store screenshots
      text: "Your agent renders the whole set from the running app, in every language."
      instead: a screenshot generator
    - title: Beta signup
      text: "Hand out one link, and approve testers later."
      instead: signup forms and spreadsheets
    - title: Crash reports
      text: "Symbolicated, grouped and filed as issues in your GitHub repository."
      instead: Crashlytics, Sentry, Bugsnag
    - title: Analytics
      text: "Events, goals and funnels, with consent for each category built in."
      instead: Firebase Analytics, Mixpanel, Amplitude
    - title: Subscriptions
      text: "Receipts validated on the server, a paywall and a customer center, with no cut of your sales."
      instead: RevenueCat
    - title: Invites
      text: "Who invited whom, who installed because of it, and what they did next."
      instead: Branch, AppsFlyer
    - title: Attestation
      text: "Your server knows a request came from your real app on a sound device."
      instead: Firebase App Check, Approov
    - title: Store submission
      text: "18 stores uploaded for you, from one console. [Distribution](/app-distribution/)."
      instead: scripts you maintain
    - title: Launch pages
      text: "A waitlist with a prototype people can tap. [Launchpad](/launchpad/)."
      instead: Prefinery, LaunchList
    - title: Search ranks
      text: "Where you rank, what people search for and what to change. [Search ranks](/app-store-optimization/)."
      instead: AppTweak, Appfigures
    - title: Support chat
      text: "Your users talk to an AI assistant and to your team, inside the app."
      instead: Intercom, Zendesk
  - kind: split
    eyebrow: Security
    title: Fewer strangers in your app
    sub: "Every package runs with your app's permissions, written by people you've never met."
    body: "The core has no third-party runtime dependencies, and nothing loads code after the build. On top of that you get attestation, certificate pins you can rotate without an update, a vault for API keys, passkeys, and a keyboard that other keyboards can't spy on."
    visual:
      charts:
      - title: Third-party packages in a hello world server
        unit: fewer is safer
        bars:
        - name: Codename One
          value: '0'
          pct: 0
        - name: Actix Web
          value: '138'
          pct: 100.0
          ref: true
      caption: "[How we counted](https://github.com/codenameone/CodenameOne/tree/master/scripts/compare/supply-chain)."
    detail: |-
      Security is where integration matters most. Every SDK added to an app is more code the team didn't review, running with the app's permissions.

      - **App attestation and API shielding.** The app proves to your own backend that a request came from a genuine, unmodified build on a device that hasn't been tampered with. The cloud checks Apple App Attest and Google Play Integrity, applies your policy (an OS floor, for example) and issues signed tokens. Your server checks them against a published key set. *Comparable: Firebase App Check, Approov.*
      - **Over-the-air certificate pinning.** Pin sets are signed, versioned and pushed to installed apps. You rotate a certificate without shipping an update, and the service won't publish an enforcing pin set until it has first run in a report-only phase, so a bad pin can't lock users out.
      - **Build provenance.** The build server measures the signed artifact it produced, and the cloud ties that measurement to what attestation sees on the device, so a re-signed or repackaged copy of your app stands out.
      - **Build hardening.** The cloud builders add hardening steps to Android, iOS and web builds, and the app can read back whether it was hardened and with what.
      - **A secrets vault.** API keys, such as a maps key, live encrypted in the cloud rather than in the app binary, where anyone with a decompiler can read them. The app fetches them at run time, gated by its build key and attestation. *Comparable: a custom backend, or a cloud secrets manager plus your own fetch endpoint.*
      - **Secure storage on the device.** Keychain-backed storage gated by biometrics, a password-protected vault that behaves the same on Android, iOS and the browser and reports what protection it actually has, keys you can use but not read, and encrypted SQLite.
      - **Modern sign-in.** Passkeys (WebAuthn), OpenID Connect with PKCE, biometrics, and TOTP one-time codes, all in the core API.
      - **A keyboard keyloggers can't read.** `SecureKeyboard` is drawn by the app itself, for PINs and passwords that a third-party keyboard should never see.
      - **Prompt-injection defences** for server code that calls a language model.
      - **Crash reports without personal data.** Crash Protection scrubs personal information from a report before it leaves the device.
      - **A small supply chain.** The core framework has no third-party runtime dependencies, and nothing loads code after the build. Optional platform features, such as Google Play services or CameraX on Android, add pinned vendor libraries to the native build, and only when the app uses them.

      The cloud account protects itself the same way: two-factor sign-in with TOTP or passkeys, rate-limited logins, API keys scoped to one job (CI, push), and a guard against server-side request forgery on URLs the cloud fetches for you. Apple certificates, provisioning profiles and push keys are created and kept through the App Store Connect API, so signing material doesn't sit on one developer's laptop.
    detail_title: All the security features
  - kind: split
    reverse: true
    eyebrow: Growth
    title: We start before the app exists and stay long after it works
    sub: "Most tools start at the first line of code and end at the compiler. Most apps die outside those two."
    body: |-
      - **Before you build:** a [launch page](/launchpad/) with a waitlist and a prototype people can tap.
      - **When you ship:** [submission to the stores](/app-distribution/), with screenshots and listings made by your agent.
      - **After it works:** [search ranks](/app-store-optimization/), [the exact step](/store-funnel/) where people leave, crashes filed as GitHub issues, and update prompts for old versions.

      None of the 116 tools we compared covers all three.
    visual:
      img: /blog/media-1225/aso-funnel-chart.png
      alt: The store funnel from impressions to a purchase
    detail: |-
      - **A launch page before the app exists.** [Launchpad](/launchpad/) hosts a waitlist page with referrals, votes on features and A/B tests, and turns a mockup into a prototype visitors can tap. *Free. Comparable: Prefinery, LaunchList, without the prototype.*
      - **Search ranks and demand.** The cloud checks where the app ranks on the App Store and Google Play every day, follows the competitors you name, and an advisor refits the keyword field. [Search ranks](/app-store-optimization/). *Comparable: AppTweak, Appfigures.*
      - **One funnel from the store to the purchase.** Page views and downloads from the stores, with impressions on the App Store, then first opens, retention and your goals from the app, with the worst step named. [Store funnel](/store-funnel/).
      - **Store screenshots and listing copy** made by your coding agent from the running app, in every language, checked against each store's limits.
      - **Purchase validation and entitlements.** Apple and Google purchases are validated on the server, store notifications update entitlements, and revenue is reported across currencies. The framework adds a paywall and a customer center where users manage and restore subscriptions. *Comparable: RevenueCat.*
      - **Card payments in person.** One API over card terminals from Adyen, Clover, Dojo, Helcim, Mercado Pago, Mollie and others, plus MDB readers for vending machines.
      - **Crashes filed as GitHub issues.** Native and Java crashes are symbolicated (ProGuard mappings, LLVM symbols), grouped by fingerprint, debounced and filed straight into your repository's issues, then kept in sync as you close them. Your crash list is where your team already works. *Comparable: Crashlytics, Sentry or Bugsnag, which keep crashes in their own dashboards.*
      - **Analytics with consent built in.** One API sends events, goals and flows to the Codename One dashboard or to any provider you plug in. Consent is per category, so a user can allow crash reports and decline behavioural analytics, and every provider honours that. *Comparable: Firebase Analytics, Mixpanel, Amplitude.*
      - **Invite a friend.** Invite links with app-link and universal-link handling, attribution of who invited whom and who installed because of it, and what that invited group went on to do. On iOS the invite code survives the hop from an App Clip to the full app. *Comparable: Branch, AppsFlyer.*
      - **Remote configuration** through one API, backed by Firebase or a JSON file you host, and **app review prompts** that ask at the right moment.
    detail_title: Growth, revenue and field data in detail
  - kind: split
    eyebrow: Agents
    title: Trust work you didn't type
    sub: "See what a change did to every screen, class and query before you merge it."
    body: "An agent can start builds, read logs and submit releases over MCP. What it isn't allowed to do waits for you. [Review tools](/review-tools/) and [building with an agent](/agents/)."
    visual:
      img: /blog/media-1225/ui-diff-screens.png
      alt: "UI diff with both versions of a screen and the list of changes"
    detail: |-
      - **Screens.** UI diff captures an app's screens before and after a change and names the CSS rule or class behind a change, with no reference images to keep.
      - **Code and data.** The Code Visualizer groups a change by what it means, and DB Studio shows the SQL behind your entities. [Review tools](/review-tools/).
    detail_title: The review tools
  - kind: split
    reverse: true
    eyebrow: Reach
    title: Go where the others can't
    sub: "Phones, desktops, the web, watches, TVs, cars, embedded screens and servers. And now the browser's own toolbar."
    body: "We looked for [browser extensions](/browser-extensions/) in 86 of the tools we compared, and none lists them as a target. Your project builds one for Chrome, Edge, Firefox and Safari. iPhone and Mac apps are built and signed in the cloud, so you don't need a Mac."
    visual:
      img: /blog/media-1225/extension-guide-1.png
      alt: "A guide from a browser extension highlighting a button on a page"
    detail: |-
      - **iOS without a Mac.** Cloud builds produce signed iOS and macOS apps from Windows or Linux, and the cloud manages the certificates, profiles and devices.
      - **Store submission.** The console covers 41 channels and uploads to 18 of them automatically. The App Store, Google Play, Samsung Galaxy Store, Huawei AppGallery, Amazon, the Microsoft Store, winget, Homebrew and Steam are among those. [Distribution](/app-distribution/). *Comparable: fastlane, which you host and maintain.*
      - **Push notifications** with campaigns, per-organization policy and delivery analytics.
      - **Teams.** Organizations with members, invitations and one shared subscription.
      - **An MCP server for AI agents.** Coding agents can start builds, read logs and call the cloud API as the signed-in developer. Anything the sign-in doesn't cover waits for a human to approve it in the browser.
    detail_title: Shipping in detail
  - kind: cards
    eyebrow: Components
    title: The parts you'd otherwise buy
    sub: In the core, styled by your theme, on every platform.
    cards:
    - title: Kanban boards
      text: Columns, swimlanes, drag and drop, saved as JSON.
      instead: a commercial component suite
    - title: Documents
      text: "Spreadsheets, word processing and PDF, with creation, viewing and signing."
    - title: Node graphs and charts
      text: With automatic layout, for editors and dashboards.
    - title: Continuity
      text: "People pick up where they left off, on this device or the next one."
    - title: Hardware
      text: "CarPlay and Android Auto, smart home, health data, augmented reality and ultra-wideband."
    - title: AI on the device
      text: Language models, barcodes, text, faces and poses.
  final:
    title: Build the app. Skip the integration year.
    text: "The framework is open source and free, and a free account includes 100 build credits a month. The [pricing page](/pricing/) shows what each plan adds."
    ctas:
    - label: Create a project
      href: /initializr/
      event: win-final-project
    - label: How we win, and what it costs
      href: /how-we-win/
      event: win-final-how
      variant: secondary
---
