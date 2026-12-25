---
title: See Exactly Where Your App Loses People
url: /store-funnel/
layout: product
description: "One funnel from the store impression to the purchase inside your app. See the step where most people leave, what usually fixes it, and whether your last change helped."
product:
  eyebrow: Store funnel
  sub: "Your store dashboard stops at the download. Your analytics start at the first open. We draw the whole road, and mark the pothole."
  ctas:
  - label: Create a project
    href: /initializr/
    event: funnel-hero-project
  - label: See pricing
    href: /pricing/
    event: funnel-hero-pricing
    variant: secondary
  visual:
    img: /blog/media-1225/aso-funnel-chart.png
    alt: "The store funnel from impressions to downloads, first opens, retention and a purchase"
  tldr:
  - big: One picture
    text: "From the search result to the purchase, with nothing missing in the middle."
  - big: The worst step
    text: Named for you, with the change that usually fixes it.
  - big: Proof
    text: "Every release and listing update is marked on the chart, so you know what worked."
  sections:
  - kind: wide
    eyebrow: The answer first
    title: You don't have to be an analyst
    sub: "The console reads the funnel and points at the step to fix. A button copies a prompt with your numbers for your coding agent."
    visual:
      img: /blog/media-1225/aso-funnel-leak.png
      alt: "The biggest leak card: 20% of page views download against a 35% target"
  - kind: cards
    eyebrow: What it means
    title: Each leak has a usual cure
    sub: "Start at the top and stop at the first bad step. More traffic does nothing for a page that doesn't convert."
    cards:
    - big: '1'
      title: Few impressions
      text: "Nobody finds you. Fix your [keywords](/app-store-optimization/), then add languages."
    - big: '2'
      title: Seen, not opened
      text: "The icon, name or rating loses in the results. Change the icon and the first screenshot."
    - big: '3'
      title: Opened, not downloaded
      text: "The page doesn't show the benefit. Rewrite the first three screenshots."
    - big: '4'
      title: Downloaded, never started
      text: "They forgot why they wanted it. Make the download smaller and the promise clearer."
    - big: '5'
      title: Gone after a day
      text: The first minute disappoints. Remove the signup wall.
    - big: '6'
      title: Gone after a month
      text: No reason to come back. That one is the product.
  - kind: split
    eyebrow: Did it help?
    title: Change one thing and watch the line
    sub: A jump in the chart has its cause right next to it.
    body: "Releases and listing updates are marked for you. Change the icon this week and the screenshots in two weeks, and you'll know which of them did it."
    visual:
      img: /blog/media-1225/aso-funnel-conversion.png
      alt: "Conversion over time with releases and listing updates marked"
  - kind: split
    reverse: true
    eyebrow: Your definition of success
    title: Follow people past the download
    sub: A thousand downloads and no trials isn't growth.
    body: "Send an event at the moment that matters to you and make it a goal. It becomes the last stage of the funnel."
    visual:
      code: "Analytics.event(AnalyticsEvent.create(\"trial_started\").build());"
      lang: java {class="cn1-no-try"}
      caption: The same line works from Java, Kotlin, and Python.
    detail: |-
      - **In the store:** impressions, product page views and first downloads, from Apple's and Google's own reports. Google Play doesn't report impressions, so there the funnel starts at the page view.
      - **In your app:** first opens, the people who came back on day 1, 7 and 30, and the goals you define.
      - `mvn cn1:aso-report` prints the same funnel on the command line and saves it as JSON.
      - Break any step down by source, country or campaign, and set targets and milestones.
    detail_title: Where the numbers come from
  final:
    title: Find your leak this week
    text: "Connect the store once, and the numbers start to come in. The [pricing page](/pricing/) shows which plan includes the funnel."
    ctas:
    - label: Create a project
      href: /initializr/
      event: funnel-final-project
    - label: See pricing
      href: /pricing/
      event: funnel-final-pricing
      variant: secondary
---
{{< post-link path="/blog/why-nobody-installs-your-app" text="Why nobody installs your app, and what to fix" >}} walks through every leak with an example.
