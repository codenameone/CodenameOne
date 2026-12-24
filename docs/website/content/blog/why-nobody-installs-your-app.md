---
title: "Why Nobody Installs Your App, and What to Fix"
slug: why-nobody-installs-your-app
url: /blog/why-nobody-installs-your-app/
date: '2026-12-27'
author: Shai Almog
description: "Is your problem that nobody finds the app, that nobody installs it, or that nobody comes back? Daily keyword ranks and one funnel from store impressions to day 30 answer that, from the command line, with an advisor that proposes the fix. How to read both and what to change first."
feed_html: "<img src=\"https://www.codenameone.com/blog/why-nobody-installs-your-app.jpg\" alt=\"Why nobody installs your app\" /> Search ranks every day, and one funnel from the store impression to the purchase. See the step where you lose people and what to change."
series: ["release-2026-12-25"]
---

![Why nobody installs your app](/blog/why-nobody-installs-your-app.jpg)

"My app gets no downloads" is three different problems. Nobody sees it. Or they see it and don't install. Or they install, and never open it again. Guess wrong and you fix the wrong one: buying ads for a listing that doesn't convert is a way to pay for people to say no.

We shipped two tools that tell you which problem you have. **Search rank tracking** shows where you appear for the words people type. **The store funnel** follows people from the impression to the purchase and names the step where you lose the most.

## First, be findable

Most people who install an app from a store searched for something. If you're at position 40 for the thing they typed, your beautiful screenshots are decorating an empty room.

Tell the cloud which terms matter:

```bash
mvn cn1:aso-track -Dterms="habit tracker,streaks" -Dstore=apple -Dcountry=us
mvn cn1:aso-track -Dcompetitors=1234567890 -Dstore=apple
```

```text
[INFO] Tracking "habit tracker" (apple/us): #28, difficulty 39/100
[INFO] Tracking "streaks" (apple/us): #4, difficulty 47/100
```

For Google Play, pass `-Dstore=google` and name competitors by package, such as `com.example.habits`. From then on it searches each store once a day for each term and records your position, the apps above you and how strong they are. It also watches the competitors you name and records when they change their listing.

![The search rank chart, one line per keyword with rank 1 at the top](/blog/media-1225/aso-console-rank.png)

### How to pick terms

Pick terms where you can win. "Planner" is hopeless for a new app, and being 300th for it is worth nothing. A phrase of three words that describes exactly what you do has less traffic, weaker rivals, and visitors who want precisely that. Look for low difficulty first and popularity second.

The popularity figure is an estimate, because the stores don't publish search volume, and it exists for the App Store only. Use it to compare two terms with each other.

![The search demand chart, estimated popularity per keyword](/blog/media-1225/aso-console-demand.png)

### Let the tool fit the keywords

Apple gives you 100 bytes for keywords. Words that already appear in your name or subtitle are wasted there, and so is a plural of a word you already have. It's a packing problem, so a program should do it:

```bash
mvn cn1:aso-report -Ddays=30
```

That saves the ranks to a file, and the advisor reads it:

```text
$ cat common/cn1-metadata/apple/en-US/keywords.txt
goal,daily,planner
$ java .agent-skills/codename-one/tools/AsoAdvisor.java --write
ASO advice for com.example.habits from target/cn1-aso/insights.json

== apple/en-US (primary), terms tracked in us
  "habit tracker": not indexed (tracker)
  keyword field now:      goal,daily,planner
  keyword field proposed: goal,daily,planner,tracker  (26/100 bytes)
  wrote common/cn1-metadata/apple/en-US/keywords.txt; check it with java tools/ListingCopy.java, then mvn cn1:metadata-push
$ cat common/cn1-metadata/apple/en-US/keywords.txt
goal,daily,planner,tracker
```

The app above ranks 28th for "habit tracker" although "tracker" isn't in its name, subtitle, or keywords. Now it will be.

The advisor updates the keyword file. It leaves your name, subtitle and description alone, since those are your words. Then `mvn cn1:metadata-push` sends the listing to the store. Gradle projects have `cn1AsoTrack` and `cn1AsoReport`.

## Then find the leak

Now people see you. What do they do next?

Store dashboards stop at the download. Analytics tools start at the first open. The interesting part, where most apps lose most of their people, falls in the gap between two products from two vendors. Since we handle both the store connection and the analytics, we can draw it as one picture:

![The store funnel from impressions and page views to downloads, first opens, retention and a purchase](/blog/media-1225/aso-funnel-chart.png)

Impressions, page views and downloads come from the store's own reports. Google Play doesn't report impressions, so there the funnel starts at the page view. First opens, the people who came back on day 1, 7 and 30, and the goals you define come from the app.

You don't need to be an analyst to read it, because the console points at the worst step with a card like this one:

![The biggest leak card: 20% of page views download against a 35% target](/blog/media-1225/aso-funnel-leak.png)

If you don't set a target, it compares you with a typical rate. The command line gives the same kind of answer:

```text
[INFO]   Biggest leak: Product page views -> Downloads 20% (target 35%):
         Lead with the screenshot that shows the outcome.
```

## What each leak means

| Where you lose people | What's wrong | Change this first |
|---|---|---|
| Few impressions | Nobody finds you | Keywords, then more languages |
| Impressions, no page views | The icon, name or rating loses in the results | Icon, subtitle, first screenshot |
| Page views, no downloads | The page doesn't show the benefit | The first three screenshots and their captions |
| Downloads, no first open | People forgot why they wanted it | Smaller download, a clearer promise |
| First open, no day 1 | The first minute disappoints | Onboarding. Remove the signup wall |
| Day 1, no day 30 | No reason to return | The product itself |

Read the table from the top and stop at the first bad row. Better onboarding does nothing for an app nobody finds, and more traffic does nothing for a page that doesn't convert.

{{< mermaid >}}
flowchart LR
    A[Read the funnel] --> B[Pick the biggest leak]
    B --> C[Change one thing]
    C --> D[Push the listing or release]
    D --> E[Wait one to two weeks]
    E --> A
{{< /mermaid >}}

**Change one thing.** The conversion chart marks your releases and listing pushes for you, so a jump in the line has a cause next to it. Change the icon, the screenshots and the subtitle on one day and you'll never know which of them did it.

![Conversion over time with releases and listing pushes marked](/blog/media-1225/aso-funnel-conversion.png)

## Define what success means

A download isn't success. Send an event at the moment that is, and define it as a goal in the console:

{{< code-langs >}}
```java {class="cn1-no-try"}
Analytics.event(AnalyticsEvent.create("trial_started").build());
```
```python
from java.com.codename1.analytics import Analytics, AnalyticsEvent

Analytics.event(AnalyticsEvent.create("trial_started").build())
```
{{< /code-langs >}}

The goal becomes the last stage of the funnel. Now you can see whether last month's thousand downloads started any trials. On Enterprise you can split that by country, and find the small one that pays.

## Hand it to your agent

Every number here is also in `target/cn1-aso/insights.json`, and available over MCP. The leak card has a button that copies a prompt with your numbers in it. Or give your agent a standing order:

```text
Run cn1:aso-report. Take the biggest leak in the funnel and propose ONE change
to the listing that addresses it. If it's the screenshots, edit
store/storyboard.json and render the new set. Show me before and after. When I
approve, push the metadata. In two weeks, compare the conversion before and after
the push, and keep or revert it.
```

The {{< post-link path="/blog/i-see-dead-apps" text="store asset tools" >}} render framed screenshots in every language you support, so a new first screenshot is an afternoon for the agent and five minutes for you.

![The first three store screenshots at the size people see them in search results](/blog/media-1225/store-assets-search-preview.png)

## What it costs

Keyword tools and mobile analytics are normally separate subscriptions. Here they're part of the plan you build with, and a plan is priced per developer. You don't pay again for each app or each install.

- **Basic, $25 a month billed yearly:** rank tracking for 10 keywords per app with 30 days of history.
- **Pro, $85 a month billed yearly:** 50 keywords and 5 competitors, a reviews inbox you can answer from, the store funnel with your own events as goals, and 180 days of history.
- **Enterprise:** 200 keywords, 20 competitors, breakdowns by source, country and campaign, targets, milestones, and 13 months.

The app has to be enrolled in [analytics](/developer-guide/analytics/), which by default sends nothing until the user agrees in your app. It works the way {{< post-link path="/blog/privacy-first-analytics" text="we described here" >}}. Then connect the store once in the console and run `cn1:aso-track` with five terms today. Rank history can't be bought later, so the best day to start recording it is before you need it. More about both tools is on the [search ranks](/app-store-optimization/) and [store funnel](/store-funnel/) pages.

Tomorrow: {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="Be the Only Choice in a Small Store" >}}. There's an easier way to rank first than beating two million apps.
