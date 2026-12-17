---
title: "Hand Out a Link, Approve Your Beta Testers Later"
slug: hand-out-a-link-approve-beta-testers-later
url: /blog/hand-out-a-link-approve-beta-testers-later/
date: '2026-12-21'
author: Shai Almog
description: "Recruiting beta testers for TestFlight and Google Play means collecting email addresses by hand and typing them into two consoles. Codename One now gives every app a signup link. Testers fill in a short form, you approve them when you have a minute, and an approved iOS tester lands in your TestFlight group automatically. It's included in every plan, the free one too."
feed_html: "<img src=\"https://www.codenameone.com/blog/hand-out-a-link-approve-beta-testers-later.jpg\" alt=\"Hand out a link, approve your beta testers later\" /> One link for your beta. Testers sign up, you approve them when you have a minute, and TestFlight and Google Play get the right address. Included in every plan."
series: ["release-2026-12-18"]
---

![Hand out a link, approve your beta testers later](/blog/hand-out-a-link-approve-beta-testers-later.jpg)

Someone on a forum says "I'd love to try your app." What happens next decides whether you get a tester.

Today you answer "great, send me the email on your Apple ID." They reply the next morning with a different address from the one on their phone. You paste it into App Store Connect, pick the group and hit invite. An Android user asks the same day, so you open the Play Console and do it again with a different list in a different shape. Multiply that by fifty and you've spent your launch week as a data entry clerk. Most indie developers give up at around a dozen testers, which is far too few to find anything.

We had this exact problem last week. We needed testers for {{< post-link path="/blog/run-your-app-on-an-iphone-in-seconds" text="Codename One Instant" >}}, and nobody here wanted to run a spreadsheet. So we built the thing we wanted, and it's in your build console today.

## One link

Open the build console, go to *Beta testers* and press *New program*. Give it a name and a description, pick the platforms, and you get a link you can post anywhere: a forum thread, your launch page, a QR code on a slide.

![The beta program editor with the store fields and signup options](/blog/media-1218/beta-console-editor.png)

The person who taps it sees one short form. First name, the email of their Apple ID or Google account, and an optional note to you. If your program covers both platforms the page asks which one they use. There's no account to create, no cookie banner and no tracking.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:620px">
<figure style="margin:0"><img src="/blog/media-1218/beta-tester-signup.png" alt="The tester signup form on a phone asking for a name, an email address and a note" loading="lazy" style="width:100%;height:auto" /><figcaption>What your tester sees.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/beta-tester-thanks.png" alt="The thank you page a tester sees after requesting access" loading="lazy" style="width:100%;height:auto" /><figcaption>And what they see ten seconds later.</figcaption></figure>
</div>
{{< /guide-block >}}

## You approve when you have a minute

Requests collect under *Pending*, each with the note the tester wrote. That note turns out to matter. "I run the planner on an iPad mini every day" tells you more about a tester than an email address ever will.

![The Beta testers page with pending requests and Approve, Decline and Block buttons](/blog/media-1218/beta-console-programs.png)

*Approve* is where the clerk work disappears:

- **On iOS** the tester is added to your external TestFlight group through your App Store Connect API key, and Apple sends the invitation. You never open App Store Connect.
- **On Android** the tester gets an email with your Google Play opt-in link. Google's API has no call that adds one person to a testing track, so point the program at a closed track whose tester list is a Google Group, or at an open testing track, and the link does the rest.

*Decline* is silent, the tester hears nothing. *Block* shuts out an address or a whole domain across every program in your organization. *Export approved* gives you a CSV, because it's your list and you should be able to take it with you.

{{< mermaid >}}
flowchart LR
    L[Your link] --> F[Tester fills the form]
    F --> P[Pending in your console]
    P -->|Approve| T[TestFlight group, Apple sends the invite]
    P -->|Approve| G[Email with your Google Play opt-in link]
    P -->|Decline or block| X[Nothing is sent]
{{< /mermaid >}}

## Two kinds of links

The open signup page is one link for everybody. It's the one you post in public, and *New link* kills the old one the moment it leaks somewhere you didn't want it.

*Send links* is for the opposite case. It mints up to 500 single-use links at a time, each good for exactly one signup. Hand them to customers, paste them into a mail merge, give ten to a reviewer. A link is spent only when someone completes the form, so a mail scanner that opens it doesn't burn it. Each one carries a 192 bit token, and we store only its hash.

![Send links after minting ten single-use links](/blog/media-1218/beta-console-send-links.png)

## Spam is our problem

A public form attracts garbage, and we've run public forms for a long time. Requests are rate limited per network. Disposable email domains are refused. A bot that submits the form gets the same thank you page a human gets, so it never learns it failed.

Pro and Enterprise accounts can also require email verification. The request reaches you only after the tester clicks a link in a confirmation email, which means every pending request is a working address that a person reads.

## What it costs

Nothing extra. Beta programs are in every plan, the free one included. The plan sets how many programs you can have open at once: one on Free, two on Basic, five on Pro and twenty five on Enterprise. Close a program and its slot is free again. Programs belong to your organization, so anyone on the team can approve testers.

Your agent can run it too. The endpoints are on the BuildCloud MCP server, so "approve everyone who mentioned an iPad" is a sentence, not an afternoon.

## Why a framework company built a signup form

Because the framework was never the hard part of shipping an app.

Last week I wrote about {{< post-link path="/blog/i-see-dead-apps" text="apps that die with four ratings" >}} because nobody planned the launch. Beta testers are where a launch starts. They're your first reviews, your first bug reports and the first people who tell a friend. A toolkit that renders your UI and then leaves you alone with App Store Connect has solved the easy half.

So we keep going past the framework: the build, the signing, the store listing and screenshots, the submission, crash reports, push, analytics, invites, and now the beta. One account, one console, and your agent can drive all of it. That's the job as I see it. You bring the app, and everything between your code and your users is ours to make boring.

Try it on the first program we opened ourselves: [request access to the Codename One Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y). The full reference is under [Recruiting beta testers](/developer-guide/#beta-testers) in the developer guide.

Tomorrow: {{< post-link path="/blog/vibe-code-3d-apps-that-compile" text="a three.js API in Java, so your agent can build 3D that compiles" >}}.
