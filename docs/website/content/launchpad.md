---
title: Find Out Who Wants Your App Before You Build It
url: /launchpad/
layout: product
description: "A free waitlist page for an app that isn't out yet: confirmed signups, referral queue-jumping, a playable prototype on the page, A/B tests of whole ideas, votes on features, and invites straight into TestFlight and Google Play testing."
product:
  eyebrow: Launchpad, free
  sub: "Four months of work, or one weekend and a page. Turn a mockup into a prototype people can tap, and count who signs up."
  ctas:
  - label: Open the console
    href: https://cloud.codenameone.com/console/
    event: launchpad-hero-console
  - label: Create a project
    href: /initializr/
    event: launchpad-hero-project
    variant: secondary
  visual:
    img: /blog/media-1225/launchpad-step3-prototype.png
    alt: "A launch page with a prototype running in a phone next to the pitch"
  tldr:
  - big: Free
    text: The page, the waitlist, the prototype and the hosting.
  - big: Playable
    text: "Visitors tap through your idea. No other waitlist service we looked at has that."
  - big: A/B whole ideas
    text: Up to four variants, each with its own prototype and pitch.
  - big: 2 commands
    text: From a Sketch file or a Figma link to a page you can share.
  sections:
  - kind: split
    eyebrow: The prototype
    title: A paragraph can describe any app. Let them try yours.
    sub: "One command turns the screens of your design into a small app that runs in a phone on the page."
    body: "It reads Sketch, PSD, SVG, Figma and plain HTML, and turns the links between screens into taps. No design tool? Your coding agent can write the HTML. When the idea wins, the screens are already Codename One forms in your project."
    visual:
      code: |-
        mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch
        mvn cn1:launchpad-publish
      lang: bash
  - kind: steps
    eyebrow: The experiment
    title: Friends are polite. Strangers are honest.
    sub: "Let two ideas compete for signups, and build the one that wins."
    steps:
    - title: Make two prototypes
      text: Two mockups, two commands.
    - title: Publish one page
      text: Each visitor sees one version, the same one every time.
    - title: Send it around
      text: Ten strangers, a forum, a friend with an audience.
    - title: Read the report
      text: How many saw it, tried it and signed up, for each idea.
    visual:
      img: /blog/media-1225/launchpad-ab-report.png
      alt: The A/B report of a launch page with views and signups for each version
  - kind: split
    reverse: true
    eyebrow: The community
    title: A waitlist that grows by itself
    sub: People come back to a page where something happens.
    body: "Referrals move them up the line, and you set the rewards. They suggest features and vote, so your roadmap arrives ranked by the people who will use it. Numbers stay hidden until 50 people have confirmed, so a new list never looks empty."
    visual:
      img: /blog/media-1225/launchpad-step4-community.png
      alt: Rewards, top referrers and ideas on a Launchpad page
  - kind: wide
    eyebrow: In use
    title: See a live page
    sub: "One headline, one button, and a waitlist. [Open it](https://cloud.codenameone.com/launch/quantum-office)."
    visual:
      img: /blog/media-1225/launch-quantum-desktop.png
      alt: A live launch page made with Launchpad
    detail: |-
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
    detail_title: Everything a launch page does
  - kind: split
    eyebrow: With an agent
    title: Ask for it in one sentence
    sub: "A coding agent connected to our MCP server makes the prototypes, writes the page and shows you the draft."
    body: "Publishing, exporting addresses and inviting testers each wait for your approval. See [Build and ship an app with an AI agent](/agents/) for connecting the agent."
    visual:
      code: |-
        I have an idea for a planner that plans back. Make two playable
        prototypes of it and a launch page with a waitlist that compares them.
        Show me the draft before you publish it.
      lang: text
    detail: |-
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
    detail_title: Or do it by hand
  final:
    title: '"Nobody" is a useful answer too'
    text: "It costs a weekend now, or four months later. When people do want it, invite the front of the line into TestFlight or Google Play testing."
    ctas:
    - label: Open the console
      href: https://cloud.codenameone.com/console/
      event: launchpad-final-console
    - label: Create a project
      href: /initializr/
      event: launchpad-final-project
      variant: secondary
---
{{< post-link path="/blog/find-out-who-wants-your-app" text="Find out who wants your app before you build it" >}} is a practical guide to the whole experiment.
