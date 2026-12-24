---
title: "Launchpad: a Free Launch Page and Waitlist for Your App"
slug: "launchpad"
url: "/launchpad/"
description: "A free waitlist page for an app that isn't out yet: confirmed signups, referral queue-jumping, a playable prototype on the page, A/B tests of whole ideas, votes on features, and invites straight into TestFlight and Google Play testing."
---

# Launchpad: find out who wants the app before you build it

Launchpad hosts a launch page for your app at
`cloud.codenameone.com/launch/<name>`, free. Visitors join a waitlist, confirm
their address, invite friends to move up the line, suggest features and vote on
them. When the beta is ready, you invite the front of the line straight into
TestFlight or Google Play testing.

What other waitlist services can't do: the page lets people **play with the
idea**. One command turns your design into a small app that runs in a phone on the
page. Make two, and the page finds out which idea people want before you build
either.

## From a design to a playable page

```bash
mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch
mvn cn1:launchpad-publish
```

The first command imports every screen of a Sketch, PSD, SVG or HTML design, or of
the Figma link you give it, turns the links you drew between them into taps, and builds the result
for the browser. The second writes a starter launch page around it, a small file
to put your own words in; run it again for a private preview, and with
`-Dlive=true` to publish. No product, server or
hosting is needed, and no design tool either: a folder of simple HTML pages,
written by you or by a coding agent, is a design too.

- **The page stays fast.** Visitors get a picture of the first screen, and the
  prototype loads when they tap *Try it*. On a phone it fills the screen.
- **Compare ideas, not buttons.** Each version of the page has its own prototype,
  screenshots and pitch. The report shows how many people saw, tried and joined
  each one.
- **Screenshots work alone too.** Upload pictures, or use the ones the
  prototype command takes of every screen.
- **It's a head start.** The prototype's screens are ordinary Codename One forms
  in your project, ready to grow into the app for iOS, Android, desktop and web.

## What a site does

- **A waitlist with double opt-in.** Only confirmed addresses count. Disposable
  domains are refused, and the form has a honeypot, a time check and per-network
  rate limits against bots.
- **Referral queue-jumping.** Every subscriber gets a private page with a
  referral link, share buttons and reward tiers. A friend who
  confirms moves the referrer up. Signups from the referrer's own network or
  mailbox aliases don't count.
- **A new list never looks empty.** People see their place in line, the number
  waiting and the leaderboard only after 50 have confirmed. You can pick another
  number, or never show them.
- **Light or dark.** The page follows each visitor's system setting, or keeps the
  theme you choose.
- **A leaderboard and rewards.** Top referrers are shown with masked addresses, and
  reward tiers ("3 friends: skip the line") are listed on each subscriber's page.
- **A/B variants.** Up to four variants of the prototype, screenshots, headline,
  description and blocks beside the base page, with weights. The version is picked from the visitor's network
  address, so it stays the same on every visit from that network, and the page
  sets no cookie, so it needs no consent banner.
- **Ideas and votes.** Visitors suggest features and vote, one vote each.
  Nothing appears in public until you accept it.
- **Into the beta.** Link one of your beta programs and invite the next 10, 50 or
  200 confirmed people. iPhone testers are added to your TestFlight group,
  and Android testers get your Google Play opt-in link.
- **Analytics, webhooks, CSV.** Signups, confirmations and referrals arrive as
  events in your app's analytics, a signed webhook receives each confirmed
  signup, and the list exports as CSV with every custom answer.
- **Embed.** The form alone can sit in an iframe on your own site.
- **Fast everywhere.** Prototypes, pictures and any live page with no A/B test
  running are served from Cloudflare's edge.

Launchpad is free, so it is guarded against abuse. Every page has a "Report
this page" link, confirmation mail has daily limits, and you can remove or
block any subscriber, or a whole domain.

## Build one in minutes with an agent

A site is content, not HTML: a title, a theme, a list of blocks (hero, features,
prototype, screenshots, waitlist, rewards, leaderboard, ideas, questions, quote, call to
action), signup questions, reward tiers and variants. A coding agent connected
to the Codename One MCP server writes it, makes the prototype, and shows you the
draft before anything goes public:

```text
I have an idea for a planner that plans back. Make two playable prototypes of
it and a launch page with a waitlist that compares them. Show me the draft
before you publish it.
```

Over the MCP connection, publishing, editing a live page, showing a visitor's
idea, exporting addresses and inviting testers each wait for your approval. See [Build and ship an app with an AI agent](/agents/) for connecting
the agent.

## Or do it by hand

```bash
mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch -Dcn1.prototype=week  # repeat for each idea
mvn cn1:launchpad-publish              # first run writes launchpad/site.json
mvn cn1:launchpad-publish              # creates or updates the site, prints its link
mvn cn1:launchpad-publish -Dlive=true  # publishes it, and is needed to change a live site
```

Gradle projects run `gradle cn1LaunchpadPublish` with the same options as
`-P` properties. The *Launch sites* page of the
[console](https://cloud.codenameone.com/console/) shows the A/B report,
the ideas waiting for review, the export and the beta invites, and takes
prototypes and screenshots as uploads.

The [developer guide](/developer-guide/) covers it under "Launch sites and
waitlists".
