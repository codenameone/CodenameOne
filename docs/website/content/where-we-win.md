---
title: "What Only Codename One Ships"
url: /where-we-win/
description: "Features a Codename One app gets from the framework and its cloud with no extra vendor: 136 UI components, 3D, spatial sound, video editing, Bluetooth, NFC, card terminals, LLM clients, PDF, app attestation, over-the-air certificate pinning, a secrets vault, crash reports filed as GitHub issues, analytics with invite attribution, purchase validation, store submission, kanban boards and more."
keywords: ["Codename One security", "app attestation", "certificate pinning", "mobile secrets vault", "crash reporting GitHub issues", "invite attribution", "cross-platform features"]
---

Our [benchmarks](/vs/) compare speed, size and memory. This page covers something else: what an app gets from the framework before the team adds a single package.

Codename One ships 136 UI component classes in its core, from text fields and tabs to a data grid, a Gantt chart, a scheduler, a kanban board, a node graph editor and a chat view. Next to them sit APIs that other cross-platform frameworks leave to plugins, vendor SDKs or per-platform code:

- **Media:** 3D scenes loaded from glTF with lights and materials, spatial and surround sound (HRTF panning and 5.1 mixing), video recording, and video editing with frame access and export.
- **Hardware:** motion sensors, Bluetooth LE, NFC, card payment terminals and point-of-sale printers and scanners, ultra-wideband ranging, health data, CarPlay and Android Auto, and smart-home accessories.
- **AI:** clients for cloud and on-device language models with tool calls, and on-device vision for barcodes, text, faces and poses.
- **Documents:** PDF creation, viewing and signing, a spreadsheet engine that reads and writes XLSX and ODS, rich text and word processing, charts and maps.

All of it is one API you call from Java, Kotlin or Python, and it works on every platform whose OS and hardware offer the feature. In Flutter, React Native, .NET MAUI or Kotlin Multiplatform, most of these rows mean picking a package, checking that it is maintained, and wiring up its native setup on each platform. Some frameworks do ship parts of this list: Qt has 3D, spatial audio, Bluetooth, NFC, PDF and charts in its own modules, .NET MAUI has sensors and secure storage, and Electron gets 3D, audio and WebAuthn from Chromium. The table below says so cell by cell, with a source for each.

{{< capability-matrix >}}

The rest of this page covers the services a shipped product needs: crash reporting, analytics, purchases, attestation and secrets. On the UI frameworks you add these from different vendors, each with its own SDK, account, bill and data processor. In Codename One they come from the framework and the Codename One cloud, under one account. Where another vendor sells a comparable service, we say so. Choosing one stack doesn't stop you from using another vendor; it means you don't have to. ([How Codename One Wins, and What It Costs](/how-we-win/) explains the design choices behind the numbers.)

## Security out of the box

Security is where integration matters most. Every SDK added to an app is more code the team didn't review, running with the app's permissions.

- **App attestation and API shielding.** The app proves to your own backend that a request came from a genuine, unmodified build on a device that hasn't been tampered with. The cloud checks Apple App Attest and Google Play Integrity, applies your policy (an OS floor, for example) and issues signed tokens. Your server checks them against a published key set. *Enterprise plan. Comparable: Firebase App Check, Approov.*
- **Over-the-air certificate pinning.** Pin sets are signed, versioned and pushed to installed apps. You rotate a certificate without shipping an update, and the service won't publish an enforcing pin set until it has first run in a report-only phase, so a bad pin can't lock users out. *Enterprise plan.*
- **Build provenance.** The build server measures the signed artifact it produced, and the cloud ties that measurement to what attestation sees on the device, so a re-signed or repackaged copy of your app stands out. *Enterprise plan.*
- **Build hardening.** The cloud builders add hardening steps to Android, iOS and web builds, and the app can read back whether it was hardened and with what. *Enterprise plan.*
- **A secrets vault.** API keys, such as a maps key, live encrypted in the cloud rather than in the app binary, where anyone with a decompiler can read them. The app fetches them at run time, gated by its build key and attestation. *Comparable: a custom backend, or a cloud secrets manager plus your own fetch endpoint.*
- **Secure storage on the device.** Keychain-backed storage gated by biometrics, a password-protected vault that behaves the same on Android, iOS and the browser and reports what protection it actually has, keys you can use but not read, and encrypted SQLite.
- **Modern sign-in.** Passkeys (WebAuthn), OpenID Connect with PKCE, biometrics, and TOTP one-time codes, all in the core API.
- **A keyboard keyloggers can't read.** `SecureKeyboard` is drawn by the app itself, for PINs and passwords that a third-party keyboard should never see.
- **Prompt-injection defences** for server code that calls a language model.
- **Crash reports without personal data.** Crash Protection scrubs personal information from a report before it leaves the device.
- **A small supply chain.** The core framework has no third-party runtime dependencies, and nothing loads code after the build. Optional platform features, such as Google Play services or CameraX on Android, add pinned vendor libraries to the native build, and only when the app uses them.

The cloud account protects itself the same way: two-factor sign-in with TOTP or passkeys, rate-limited logins, API keys scoped to one job (CI, push), and a guard against server-side request forgery on URLs the cloud fetches for you. Apple certificates, provisioning profiles and push keys are created and kept through the App Store Connect API, so signing material doesn't sit on one developer's laptop.

## Knowing what happens in the field

- **Crashes filed as GitHub issues.** Native and Java crashes are symbolicated (ProGuard mappings, LLVM symbols), grouped by fingerprint, debounced and filed straight into your repository's issues, then kept in sync as you close them. Your crash list is where your team already works. *Pro plan and up. Comparable: Crashlytics, Sentry or Bugsnag, which keep crashes in their own dashboards.*
- **Analytics with consent built in.** One API sends events, goals and flows to the Codename One dashboard or to any provider you plug in. Consent is per category, so a user can allow crash reports and decline behavioural analytics, and every provider honours that. *Screen views and active users from the Basic plan; custom events and funnels from Pro. Comparable: Firebase Analytics, Mixpanel, Amplitude.*
- **Invite a friend.** Invite links with app-link and universal-link handling, attribution of who invited whom and who installed because of it, and what that invited group went on to do. On iOS the invite code survives the hop from an App Clip to the full app. *Comparable: Branch, AppsFlyer.*
- **Remote configuration** through one API, backed by Firebase or a JSON file you host, and **app review prompts** that ask at the right moment.

## Making money

- **Purchase validation and entitlements.** Apple and Google purchases are validated on the server, store notifications update entitlements, and revenue is reported across currencies. The framework adds a paywall and a customer center where users manage and restore subscriptions. *Volume caps per plan. Comparable: RevenueCat.*
- **Card payments in person.** One API over card terminals from Adyen, Clover, Dojo, Helcim, Mercado Pago, Mollie and others, plus MDB readers for vending machines.

## Shipping

- **iOS without a Mac.** Cloud builds produce signed iOS and macOS apps from Windows or Linux, and the cloud manages the certificates, profiles and devices.
- **Store submission.** Builds and store metadata go to the App Store, Google Play and Huawei AppGallery, with metadata checked first and review status tracked. Submission starts on the Basic plan, production releases need Pro, and automatic submission needs Enterprise. *Comparable: fastlane, which you host and maintain.*
- **Push notifications** with campaigns, per-organization policy and delivery analytics.
- **Teams.** Organizations with members, invitations and one shared subscription.
- **An MCP server for AI agents.** Coding agents can start builds, read logs and call the cloud API as the signed-in developer. Anything the sign-in doesn't cover waits for a human to approve it in the browser.

## Components other stacks leave to a package

These are part of the core framework, styled by the same theme and running on every target:

- **Kanban boards** with columns, swimlanes, drag and drop, and JSON save and load. *Comparable: commercial component suites such as Syncfusion or DevExpress.*
- **Node graphs** with automatic layout, **charts**, **spreadsheets**, **rich text and word processing**, and **PDF**.
- **An in-app support chat** where users talk to an AI assistant and to people on your team. *Comparable: Intercom, Zendesk.*
- **Continuity:** the app saves what the user was doing and brings it back after the system kills it, and on the user's other devices.
- **Platform reach that usually needs a plugin per feature:** CarPlay and Android Auto, smart-home accessories and Matter, health data and Bluetooth sensors, augmented reality, ultra-wideband ranging, and on-device vision and language models.

## What this doesn't mean

Several of these features run on the Codename One cloud, and some are paid. Attestation, pinning, provenance and hardening are on the Enterprise plan. If you'd rather use another vendor for crashes, analytics or purchases, the analytics and payment APIs take providers, and nothing stops you from adding an SDK. The cloud doesn't offer single sign-on with SAML, audit logs or dependency vulnerability scanning; with no third-party runtime dependencies in the core, there is far less for a scanner to find.

Start with the [comparison index](/vs/), or read [how Codename One wins, and what it costs](/how-we-win/).
