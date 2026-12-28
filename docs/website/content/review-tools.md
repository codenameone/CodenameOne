---
title: Review a Day of Agent Work in Minutes
url: /review-tools/
layout: product
description: "UI diff, the Code Visualizer and DB Studio show what a change did to your screens, code and data. App Advisor checks permissions and store rules before you submit."
product:
  eyebrow: Review tools
  sub: "Your agent changed forty files before lunch. These tools show you what that did to your screens, your code and your data, and what a store will say about it."
  ctas:
  - label: Create a project
    href: /initializr/
    event: review-hero-project
  - label: Build with an agent
    href: /agents/
    event: review-hero-agents
    variant: secondary
  visual:
    tabs:
    - eyebrow: Screens
      title: UI diff
      text: "Your screens before and after the change, with the CSS rule or class behind each difference. The old version comes from git, so there are no reference images to keep."
      img: /blog/media-1225/ui-diff-screens.png
      alt: "UI diff: a food delivery screen before and after a change, with the list of differences"
      width: 1600
      height: 1000
    - eyebrow: Code
      title: Code Dashboard
      text: "The change on one page: where it landed, how big it is, and the methods to study first."
      img: /blog/media-1225/code-visualizer-summary.png
      alt: 'Code Dashboard: the summary of a change'
      width: 1600
      height: 960
    - eyebrow: Logic
      title: Code Visualizer
      text: "The logic of a method as a flowchart, before and after the change, next to its code. Then graphs of the classes and calls around it."
      img: /blog/media-1204/code-visualizer-highlights.png
      alt: "Code Visualizer: a method's flowchart before and after a change, next to its code"
      width: 1600
      height: 960
    - eyebrow: Data
      title: DB Studio
      text: "What your ORM mapping gets wrong before a user finds out: a collection loaded with every row, a column that is missing, an index nobody added."
      img: /blog/media-1225/db-studio-findings.png
      alt: 'DB Studio: findings for a database schema'
      width: 1440
      height: 900
    - eyebrow: Stores
      title: App Advisor
      text: "Every permission your app will ask for and what causes it, build hints that put a release at risk, and the store rules you'd fail, with a suggested fix for many of them."
      img: /developer-guide/img/app-advisor-permissions.png
      alt: "App Advisor: the permissions of a hiking app, each with its reason"
      width: 1920
      height: 1240
    label: Review tools
  tldr:
  - big: Every screen
    text: "Before and after, light and dark, phone and desktop, with the line of code behind each difference."
  - big: No reference images
    text: "The old version is built from git. There is nothing to maintain."
  - big: Free
    text: They run on your machine, and nothing is uploaded.
  - big: Your agent sees it too
    text: "It reads your rejections, fixes the screen and compares again."
  sections:
  - kind: split
    eyebrow: UI diff
    title: The bug a code review can't show you
    sub: "Nobody reads a CSS change and sees that the checkout button moved."
    body: |-
      UI diff builds your last good version and the current one, captures every screen of both and lists what changed. Changes that only moved because something above them grew are filed under their cause, so you read three lines and not a hundred.

      ```bash
      mvn cn1:ui-diff
      ```
    visual:
      video: /blog/media-1225/ui-diff-tutorial.mp4
      poster: /blog/media-1225/ui-diff-measure.png
      caption: UI diff in five minutes.
  - kind: steps
    eyebrow: The loop
    title: Say no once, and the agent fixes it
    sub: "You reject a change in the window. The agent reads the reason from its shell."
    steps:
    - title: The agent changes the app
      text: And runs `cn1:ui-diff` before it says it's done.
    - title: You look at what moved
      text: Approve a screen, or reject one change with a reason.
    - title: The agent reads your reason
      text: It fixes the screen and compares again.
    - title: You see it resolved
      text: The verdicts stay in the project, with who decided and why.
  - kind: split
    reverse: true
    eyebrow: Pull requests
    title: Let reviewers see the app
    sub: One self-contained page, attached to the build.
    body: "A difference doesn't fail the build unless you ask for it. Name the screens that are supposed to change, and any other one stops the merge. For a refactoring nobody should notice, say `none`."
    visual:
      code: |-
        mvn cn1:ui-diff -Dcn1.uidiff.expect=Checkout,Cart
        mvn cn1:ui-diff -Dcn1.uidiff.expect=none
      lang: bash
  - kind: split
    eyebrow: Code Dashboard
    title: Read the risky parts first
    sub: "Which files grew, which commit did it, and the methods whose logic changed most."
    body: |-
      Both code views open with one command:

      ```bash
      mvn cn1:visualize
      ```
    visual:
      img: /blog/media-1225/code-visualizer-summary.png
      alt: The Code Dashboard with the summary of a change
  - kind: split
    reverse: true
    eyebrow: Code Visualizer
    title: See the logic change shape
    sub: "Green steps are new, red ones are gone. You see the missing branch before you read a line."
    body: "Step through the highlights, each with a flowchart of the method before and after. From there, open the graph of the classes and the calls that depend on it."
    visual:
      img: /blog/media-1204/code-visualizer-highlights.png
      alt: "Code Visualizer: a method's flowchart before and after a change, next to its code"
  - kind: split
    eyebrow: DB Studio
    title: Find the slow query and the ORM trap before your users do
    sub: "An ORM hides the database until the day it doesn't."
    body: |-
      DB Studio compares your entities with the real schema and explains what it finds, with the fix:

      - **Slow:** a foreign key with no index, a query that filters on an unindexed column, a collection loaded with every row of its owner.
      - **Wrong mapping:** a column that's missing, too short, or nullable on one side only.
      - **Different on another engine:** a list with no defined order, a reserved word, an empty string that Oracle stores as null.
    visual:
      img: /blog/media-1225/db-studio-findings.png
      alt: DB Studio listing findings for a schema
  - kind: split
    reverse: true
    eyebrow: App Advisor
    title: Hear it before the store tells you
    sub: "An agent adds one call, and your app starts asking for the address book."
    body: |-
      App Advisor lists what each platform will declare, and why. The permissions come from the code the builders run, so what you see is what the build writes. The same project gets the same answer every time.

      ```bash
      mvn cn1:advisor
      ```

      Open a finding and fix it right there. The red mark turns green only when the rule passes on what you saved. It also runs from the command line, for your agent and your CI. [Read the guide](/developer-guide/maven-appendix-goals/#advisor).
    visual:
      img: /developer-guide/img/app-advisor-fix.png
      alt: App Advisor with a suggested fix above the settings file
  final:
    title: Run it on the branch you have open
    text: "`mvn cn1:ui-diff` works on any Codename One project, and the tools are free."
    ctas:
    - label: Create a project
      href: /initializr/
      event: review-final-project
    - label: Build with an agent
      href: /agents/
      event: review-final-agents
      variant: secondary
---
{{< post-link path="/blog/see-every-screen-your-agent-broke" text="See every screen your agent broke" >}} has the full story.
