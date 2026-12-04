---
title: "Launch Your Own Language Tutoring App With AI and Human Teachers"
slug: launch-a-language-tutoring-app
url: /blog/launch-a-language-tutoring-app/
date: '2026-12-09'
author: Shai Almog
description: "Lingo is a complete language learning app and server in the Codename One Initializr: an AI tutor that can run on the phone, pronunciation scored word by word, streaks and leaderboards, teachers who sell courses and teach live video classes, and signed certificates anyone can verify. MIT-0, Java on both sides."
feed_html: "<img src=\"https://www.codenameone.com/blog/launch-a-language-tutoring-app.jpg\" alt=\"Launch a language tutoring app\" /> Lingo: an on-device AI tutor, word by word pronunciation scores, paid courses, live classes and verifiable certificates, as one template."
series: ["release-2026-12-04"]
---

![Launch a language tutoring app](/blog/launch-a-language-tutoring-app.jpg)

Language learning is a huge market served by a handful of giant apps. They're good at streaks and cartoon owls. They're bad at the thing a learner needs most: speaking out loud, getting corrected, and talking to a real teacher now and then.

That gap is a business. A tutor with a few hundred students, a school with its own curriculum, a niche language the big apps ignore. Each one needs the same app, and none of them should spend a year building it. So we built it once.

<video controls playsinline preload="metadata" poster="/blog/media-1204/lingo-1-pronunciation-lesson.jpg" style="width:100%;max-width:420px;height:auto;display:block;margin:16px auto" aria-label="A pronunciation lesson in Lingo with each word scored"><source src="/blog/media-1204/lingo-1-pronunciation-lesson.mp4" type="video/mp4"><a href="/blog/media-1204/lingo-1-pronunciation-lesson.mp4">Download the pronunciation lesson video</a>.</video>

## Speaking, scored word by word

A learner says the phrase. Lingo scores each word separately and colors it, so "you said *bonjour* fine but swallowed *monsieur*" is visible at a glance. Then they say it again. That loop is what builds speaking confidence, and it's the core of every lesson.

![A spoken phrase scored word by word](/blog/media-1204/lingo-phrase-scored.png)

## An AI tutor that can run on the phone

Role-play conversations are with an AI tutor that plays the waiter, the landlord or the border officer. The tutor runs wherever it can: the operating system's own model, Apple Intelligence or Gemini Nano, when the phone has one, a downloadable on-device model of about 470 MB on phones that can run it, the server when the learner opts into the cloud tutor, or a scripted tutor when none of those are available.

That order matters for your costs. A tutor on the phone costs you nothing per conversation. The cloud is off until the learner turns it on.

<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-1204/lingo-conversation.png" alt="A role-play conversation with the AI tutor" loading="lazy" style="width:100%;height:auto" /><figcaption>Role-play with the tutor.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1204/lingo-today.png" alt="The learner's day with streak, XP and lessons" loading="lazy" style="width:100%;height:auto" /><figcaption>Today: streak, XP, the next lesson.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1204/lingo-video-lesson.png" alt="A teacher's video lesson" loading="lazy" style="width:100%;height:auto" /><figcaption>Video lessons from teachers.</figcaption></figure>
</div>

Around it is the motivation layer people expect: daily goals, streaks, XP, badges, a leaderboard and practice reminders.

## Teachers earn, and teach live

This is where Lingo stops being a clone of the big apps. One app serves every role, and the server decides which screens an account sees. A creator opens on a studio showing what their courses earned (70% of every sale), writes courses of phrase drills, role-play scenes and video lessons recorded on the phone, and publishes them free or at a price.

Creators also schedule live classes. Learners with a seat get a notification when class starts and join from the Live tab, over WebRTC: they see the teacher and the teacher sees each of them.

<video controls playsinline preload="metadata" poster="/blog/media-1204/lingo-2-tutor-video-certificate-live.jpg" style="width:100%;max-width:420px;height:auto;display:block;margin:16px auto" aria-label="The tutor, a video lesson, a certificate and a live class in Lingo"><source src="/blog/media-1204/lingo-2-tutor-video-certificate-live.mp4" type="video/mp4"><a href="/blog/media-1204/lingo-2-tutor-video-certificate-live.mp4">Download the tutor and live class video</a>.</video>

{{< mermaid >}}
flowchart LR
    C[Creator] -->|publishes course| S[(Lingo server)]
    S -->|catalogue| L[Learner]
    L -->|buys| S
    S -->|70%| C
    C -->|live class, WebRTC| L
    L -->|finishes course| S
    S -->|signed PDF certificate| L
    E[Employer] -->|scans QR| S
{{< /mermaid >}}

## Certificates anyone can check

The last lesson of a course issues a PDF certificate signed by the server. Its QR code opens the server's verification page, so an employer or a school can confirm it's genuine without calling anyone. That's a feature learners will pay for, and it's a few lines of the template you don't have to write.

![A signed certificate with its verification result](/blog/media-1204/lingo-certificate.png)

## Every device, both themes

It's one Codename One app on phones, tablets and the desktop, where it lays itself out for a wide window, in light and dark mode, in English, Spanish, French, German and Hebrew, right to left included.

<video controls playsinline preload="metadata" poster="/blog/media-1204/lingo-3-tour-light-and-dark.jpg" style="width:100%;max-width:420px;height:auto;display:block;margin:16px auto" aria-label="A tour of Lingo in light and dark mode"><source src="/blog/media-1204/lingo-3-tour-light-and-dark.mp4" type="video/mp4"><a href="/blog/media-1204/lingo-3-tour-light-and-dark.mp4">Download the light and dark tour</a>.</video>

<video controls playsinline preload="metadata" poster="/blog/media-1204/lingo-4-desktop.jpg" style="width:100%;height:auto;display:block;margin:16px auto" aria-label="Lingo running as a desktop app"><source src="/blog/media-1204/lingo-4-desktop.mp4" type="video/mp4"><a href="/blog/media-1204/lingo-4-desktop.mp4">Download the desktop video</a>.</video>

## Yours to change

The app and the server are one Maven project, Java on both sides, MIT-0 licensed. No attribution, no strings: rename it, rebrand it, charge for it. And because the backend is a small native binary, you can run Lingo for your first few hundred students on the [$5 server from last Friday](/blog/server-for-1-dollar-per-month/).

Pick Lingo in the [Initializr](https://start.codenameone.com/). The [user's guide](/developer-guide/#lingo-users-guide) shows every screen by role, and the [implementor's guide](/developer-guide/#lingo-implementors-guide) explains what to change to make it yours. Tomorrow: {{< post-link path="/blog/firebase-supabase-and-twenty-new-components" text="Firebase, Supabase and twenty new components" >}}.
