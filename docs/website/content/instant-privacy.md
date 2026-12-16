---
title: "Codename One Instant Privacy"
date: 2026-11-29
slug: "instant-privacy"
---

## Codename One Instant: privacy policy

Codename One Instant is a Java editor and runtime for learning and prototyping
Codename One applications. This page covers the app on iPhone, iPad and Android.

**In short:** the app performs no tracking and collects nothing. Everything it
uses stays on your device. The only thing it ever talks to is a computer you
paired with it yourself, on your own network.

### No tracking

- No analytics, telemetry or usage statistics.
- No crash reporting service.
- No advertising and no advertising identifiers.
- No accounts and no sign-in.
- No third-party SDK that receives data. There is no server of ours involved.

### The network

The app looks for a computer running the Codename One Maven or Gradle plugin on
your local network, and accepts programs only from a computer you paired by
typing the six-digit code that computer shows. It makes no other connection of
its own and never downloads code from a server.

A program you write or send may make its own network requests. Those belong to
your program and go where your code sends them. That includes cloud AI: a program can
call an AI model provider such as OpenAI, Anthropic or Google only with an API
key you type into your own program, and the request goes from the device
straight to the provider you chose. The app has no AI provider or key of its
own.

### What the app can access, and why

The app runs programs that you write. So that those programs can use the
device the way a real Codename One application does, the system may ask your
permission for the following. **A prompt appears only when a program you wrote
calls that API.** Anything it returns goes to your program, on the device, and
nowhere else.

| Access | Why it is there |
|---|---|
| Local network | To reach the computer you paired with. Required for sending programs from a computer. |
| Camera | For your program, when it calls the camera API. |
| Photo library | For your program, when it calls the gallery API. |
| Microphone | For your program, when it calls the audio capture API. |
| Location (while in use) | For your program, when it calls the location API. |
| Contacts | For your program, when it calls the contacts API. |
| Saving to the photo library | For your program, when it saves an image through the gallery API. |
| Calendar | For your program, when it reads or adds events through the calendar API. |
| Reminders | For your program, when it reads or adds reminders through the reminders API. |
| Face ID / Touch ID | For your program, when it asks you to confirm with biometrics. The check happens on the device; the app never sees your face or fingerprint, only whether the check passed. |
| Motion sensors | For your program, when it reads motion or orientation, including VR head tracking. |
| Bluetooth | For your program, when it connects to your own accessories, while the app is open. |
| Notifications | For your program, when it schedules a local notification. Notifications are created on the device; nothing is sent from a server. |

These prompts are on iOS. On
Android the app asks only for network access (`INTERNET`, `ACCESS_NETWORK_STATE`).

You can refuse any prompt; the editor and every program that does not need
that access keep working. You can change your answer later in the system
settings.

### What is stored on the device

- Your projects and their source files.
- The program sent most recently from a computer, with its source, so it can be
  shown and run again. The next one replaces it.
- The computers you paired with: an identifier, the name you see, and whether
  you chose "Always". **Forget paired computers** in the app's settings deletes
  them.
- The address of the computer it last connected to.

None of this leaves the device except when you send it yourself. It is left out
of Android cloud backups. Uninstalling the app deletes all of it.

### Simulated purchases and sign-in

Programs often call in-app purchase or social sign-in APIs. In this app those
calls are simulated: nothing is sold or charged, no account is used, and no
data goes to Apple, Google, Facebook or any store.

### Children

The app collects no personal information from anyone, children included.

### Changes and contact

If this policy changes, this page changes with it. Questions:
[GitHub Discussions](https://github.com/codenameone/CodenameOne/discussions/).
