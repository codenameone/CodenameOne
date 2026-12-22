---
title: "Launchpad: a Free Launch Page and Waitlist for Your App"
slug: "launchpad"
url: "/launchpad/"
description: "A free waitlist page for an app that isn't out yet: confirmed signups, referral queue-jumping, A/B variants, ideas and votes, the app itself running on the page, and invites straight into TestFlight and Google Play testing."
---

# Launchpad: find out who wants the app before you ship it

Launchpad hosts a launch page for your app at
`cloud.codenameone.com/launch/<name>`, free. Visitors join a waitlist, confirm
their address, invite friends to move up the line, suggest features and vote on
them. When the beta is ready, you invite the front of the line straight into
TestFlight or Google Play testing.

What other waitlist services can't do: the page can run **the app itself**. A
Codename One project builds for the web too, so the page shows the real app in a
phone frame, and visitors try it before they join.

## What a site does

- **A waitlist with double opt-in.** Only confirmed addresses count. Disposable
  domains are refused, and the form has a honeypot, a time check and per-network
  rate limits against bots.
- **Referral queue-jumping.** Every subscriber gets a private page with their
  place in line, a referral link, share buttons and reward tiers. A friend who
  confirms moves the referrer up. Signups from the referrer's own network or
  mailbox aliases don't count.
- **A leaderboard and rewards.** Top referrers are shown with masked names, and
  reward tiers ("3 friends: skip the line") are listed on each subscriber's page.
- **A/B variants.** Up to four variants of the headline, description and
  blocks beside the base page, with weights. The report shows views, signups, confirmed signups and
  conversion for each. The version is picked from the visitor's network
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
- **Fast everywhere.** A live page with no A/B test running is served from
  Cloudflare's edge, and an edit reaches visitors within a minute and a half.

Launchpad is free, so it is guarded against abuse. Every page has a "Report
this page" link, confirmation mail has daily limits, and you can remove or
block any subscriber, or a whole domain.

## Build one in minutes with an agent

A site is content, not HTML: a title, a theme, a list of blocks (hero, features,
live app, waitlist, rewards, leaderboard, ideas, questions, quote, call to
action), signup questions, reward tiers and variants. A coding agent connected
to the Codename One MCP server writes it, previews the draft, and shows it to you
before anything goes public:

```text
Make a launch page for this app with a waitlist, referral rewards and the web
build running on the page. Show me the draft before you publish it.
```

Over the MCP connection, publishing, editing a live page or showing a visitor's
idea on it, exporting addresses and inviting testers each wait for your approval. See [Build and ship an app with an AI agent](/agents/) for connecting
the agent.

## Or keep it in the project

```bash
mvn cn1:launchpad-publish              # first run writes launchpad/site.json
mvn cn1:launchpad-publish              # creates or updates the site, prints its link
mvn cn1:launchpad-publish -Dlive=true  # publishes it, and is needed to change a live site
```

Gradle projects run `gradle cn1LaunchpadPublish` with the same options as
`-P` properties. The *Launch sites* page of the
[console](https://cloud.codenameone.com/console/) shows the A/B report,
the ideas waiting for review, the export and the beta invites.

The [developer guide](/developer-guide/) covers it under "Launch sites and
waitlists".
