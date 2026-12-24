---
title: Get Found in the App Stores
url: /app-store-optimization/
layout: product
description: "See where your app ranks on the App Store and Google Play for the words people type, every day. Watch your rivals, find terms you can win, and let an advisor refit your keywords."
keywords:
- app store optimization
- keyword rank tracking
- ASO tool
- Google Play search rank
product:
  eyebrow: Search ranks
  sub: "People are searching for what you built. See which words you rank for, which ones you can win, and what to change to get there."
  ctas:
  - label: Create a project
    href: /initializr/
    event: aso-hero-project
  - label: See pricing
    href: /pricing/
    event: aso-hero-pricing
    variant: secondary
  visual:
    img: /blog/media-1225/aso-console-rank.png
    alt: "The search rank chart, one line per keyword with rank 1 at the top"
    caption: One line per keyword, checked every day.
  tldr:
  - big: Every day
    text: "Your rank for each term, on the App Store and Google Play, in the countries you pick."
  - big: Rivals too
    text: "Name the apps you are up against and see when they change their listing."
  - big: One command
    text: "An advisor finds the words your listing misses and rewrites the keyword file."
  - big: Agent ready
    text: "The same numbers as a JSON file and over MCP, so your agent can run the whole routine."
  sections:
  - kind: split
    eyebrow: The problem
    title: At position 40, nobody sees your screenshots
    sub: "Most people who install an app were searching for something. The best listing in the world does nothing on a page they never scroll to."
    body: "So the first question is where you stand. Give the cloud the terms that matter, and it searches both stores for them once a day. It records your position, the apps above you and how hard they are to beat."
    visual:
      code: |-
        $ mvn cn1:aso-track -Dterms="habit tracker,streaks" -Dstore=apple -Dcountry=us
        [INFO] Tracking "habit tracker" (apple/us): #28, difficulty 39/100
        [INFO] Tracking "streaks" (apple/us): #4, difficulty 47/100
      lang: text
      charts:
      - title: Difficulty of each term
        unit: out of 100, lower is easier to win
        bars:
        - name: habit tracker
          value: '39'
          pct: 39.0
        - name: streaks
          value: '47'
          pct: 47.0
      caption: The output of the command for an example app.
  - kind: split
    reverse: true
    eyebrow: Demand
    title: Pick fights you can win
    sub: "Being 300th for \"planner\" is worth nothing. Being third for the exact thing you do is a business."
    body: "For the App Store you also see an estimate of how popular each term is and where it's heading. The report lists two kinds of opportunity: terms where you're just off the first page, and terms people want that have weak results."
    visual:
      img: /blog/media-1225/aso-console-demand.png
      alt: The search demand chart, estimated popularity per keyword
      caption: "Estimated demand on the App Store, for comparing one term with another."
  - kind: split
    eyebrow: The advisor
    title: Stop wasting your 100 bytes
    sub: "Apple gives you 100 bytes for keywords. Most apps fill them with words they already have in their name."
    body: "The advisor knows what your name and subtitle already cover, finds the terms your listing doesn't index, and packs the field. It edits only the keyword file. Your name and description are your words, and they stay that way."
    visual:
      code: |-
        $ java .agent-skills/codename-one/tools/AsoAdvisor.java --write
          "habit tracker": not indexed (tracker)
          keyword field now:      goal,daily,planner
          keyword field proposed: goal,daily,planner,tracker  (26/100 bytes)
      lang: text
      charts:
      - title: Keyword field
        unit: bytes used of 100
        bars:
        - name: Before
          value: '18'
          pct: 18.0
          ref: true
        - name: Proposed
          value: '26'
          pct: 26.0
  - kind: steps
    eyebrow: The routine
    title: Fifteen minutes every two weeks
    sub: Or none, if your agent does it.
    steps:
    - title: Track
      text: Five terms and three rivals are enough to start.
    - title: Read
      text: "`mvn cn1:aso-report` lists ranks, demand, opportunities and what your rivals changed."
    - title: Change one thing
      text: "Let the advisor refit the keywords, or draw a new first screenshot."
    - title: Push
      text: "`mvn cn1:metadata-push` sends the listing to the store. The date is marked on your charts."
    detail: |-
      - `cn1:aso-track` takes terms with `-Dterms` or competitors with `-Dcompetitors`, and `-Dstore` and `-Dcountry`.
      - `cn1:aso-report -Ddays=30` writes `target/cn1-aso/insights.json`, which the advisor and your agent read.
      - Gradle projects use `cn1AsoTrack` and `cn1AsoReport`.
      - Ratings and reviews are in the same console, and you can answer them there.
      - The app has to be enrolled in [analytics](/developer-guide/analytics/), which by default sends nothing until the user agrees in your app.
    detail_title: Commands and options
  - kind: split
    reverse: true
    eyebrow: Screenshots
    title: Win the tap once they see you
    sub: "In search results people see three small screenshots and a name."
    body: "Your agent can render the whole set from the running app, framed and captioned, in every language you support. {{< post-link path=\"/blog/i-see-dead-apps\" text=\"See how the store asset tools work\" >}}."
    visual:
      img: /blog/media-1225/store-assets-search-preview.png
      alt: "The first three screenshots of a listing at the size people see them in search results"
  final:
    title: Rank history can't be bought later
    text: "Start recording it today. A free account is enough to build and release your first app, and the [pricing page](/pricing/) shows what each plan tracks."
    ctas:
    - label: Create a project
      href: /initializr/
      event: aso-final-project
    - label: See pricing
      href: /pricing/
      event: aso-final-pricing
      variant: secondary
    - label: Find where you lose users
      href: /store-funnel/
      event: aso-final-funnel
      variant: text
---
