---
title: "See Every Screen Your Agent Broke"
slug: see-every-screen-your-agent-broke
url: /blog/see-every-screen-your-agent-broke/
date: '2026-12-30'
author: Shai Almog
description: "An agent can change forty files before lunch, and a code diff won't tell you the checkout button moved. UI diff captures your screens before and after a change, in light and dark, phone and desktop, and names the CSS rule or class behind a change. No reference images to maintain, and it drops into a pull request."
feed_html: "<img src=\"https://www.codenameone.com/blog/see-every-screen-your-agent-broke.jpg\" alt=\"See every screen your agent broke\" /> Every screen, before and after a change, with the line of code behind each difference. One command, no reference images, ready for your pull requests."
series: ["release-2026-12-25"]
---

![See every screen your agent broke](/blog/see-every-screen-your-agent-broke.jpg)

You asked for a bigger price on the product page. The agent changed one CSS rule, the tests passed, and you merged it. On Friday a customer tells you the checkout button is off the bottom of the screen in dark mode.

The rule was shared. It usually is. The code review showed one changed line and it looked right, because it was right, for the screen you were thinking about.

```bash
mvn cn1:ui-diff
```

That command shows you all the others. It builds the commit your branch started from, captures its screens, captures the screens as they are now, and lists what changed: added, removed, moved, resized, restyled, or reworded. When a CSS rule or a class caused it, the line names it. With Gradle it's `./gradlew cn1UiDiff`. Out of the box that covers every form with a constructor that takes no arguments, and the report lists any it couldn't reach.

{{< guide-block >}}
<figure style="margin:24px 0"><video controls preload="none" poster="/blog/media-1225/ui-diff-screens.png" style="width:100%;height:auto;border-radius:10px"><source src="/blog/media-1225/ui-diff-tutorial.mp4" type="video/mp4"></video><figcaption>Five minutes with UI diff, on a food delivery app.</figcaption></figure>
{{< /guide-block >}}

## No reference images

Screenshot testing has been around for years, and most teams that tried it turned it off. The reason is the folder of reference images. Somebody has to refresh them after each intended change, they differ from machine to machine, and after a month everyone clicks "accept all".

UI diff has no such folder. The reference is a commit in your git history, built and captured on the same machine with the same settings, a few minutes before the thing you compare it with. There's nothing to refresh.

{{< mermaid >}}
flowchart LR
    A[Commit you branched from] --> C[Capture its screens]
    B[Your working tree] --> D[Capture its screens twice]
    C --> E[Compare components and pixels]
    D --> E
    E --> F[What changed, and the line behind it]
{{< /mermaid >}}

The current code is captured twice for a reason. Whatever differs between two captures of the same code, a clock or a chart of random data, is noise. It's marked as unstable and kept out of the list of changes.

It also compares components, along with pixels. That's how it can say "this label moved because the one above it got taller" and file forty shifted rows under the one edit that pushed them.

## Reviewing it

Open the result with `mvn cn1:visualize`:

![The Screens view: the list of screens, both pictures, and what changed](/blog/media-1225/ui-diff-screens.png)

Green is new, red is gone, amber looks or reads differently. Click an outline and you get the line of CSS or code that did it. You can put the two pictures side by side, drag a slider across them, fade between them, or see only the difference. Each screen is captured in light and dark, at phone and desktop size, since that's where these bugs hide.

If you care about spacing, there's a measuring tool with a grid, rulers and guides:

![Measuring the padding of a button and its distance to a label](/blog/media-1225/ui-diff-measure.png)

It measures both versions, so you know whether a gap moved and by how much. It also flags an edge that misses its neighbors by one to three pixels, which is nearly always a mistake.

## The loop with an agent

An agent works fast, and it can't feel that a screen looks wrong. Now it gets told:

```bash
java -jar target/cn1-ui-diff/ui-diff.jar list
java -jar target/cn1-ui-diff/ui-diff.jar show CartForm
java -jar target/cn1-ui-diff/ui-diff.jar reject 5301a4a4 --reason "the button lost its brand color"
```

You reject a change in the window, and the agent reads your reason from its shell. It fixes the screen, compares again, and your rejection is listed as resolved. Verdicts are stored in `ui-review.jsonl` in the project, with who decided and why. An approval by an assistant is marked as one, so you can tell what a person has looked at.

Put this in your agent's instructions and you'll rarely see the Friday bug again:

```text
Before you say a UI change is done, run cn1:ui-diff. Any screen that changed and
that I didn't ask about is a bug you introduced. Fix it, or explain why the
change is right and leave it for me to approve.
```

## In your pull requests

The goal writes one self-contained page, `index.html`, with each changed screen side by side. Attach it to the build and every reviewer sees the app as well as the code:

```yaml
name: UI diff
on: pull_request
jobs:
  ui-diff:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          fetch-depth: 0
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17
      - run: sudo apt-get update && sudo apt-get install -y xvfb
      - run: ./mvnw cn1:ui-diff -Dcn1.uidiff.base=origin/${{ github.base_ref }}
      - uses: actions/upload-artifact@v4
        if: always()
        with:
          name: ui-diff
          path: "**/cn1-ui-diff/index.html"
```

By default a difference doesn't fail the build, since most differences are the point of the change. When you know which screens should change, say so, and any other one fails the run. Make that a required check, and it stops the merge:

```bash
mvn cn1:ui-diff -Dcn1.uidiff.expect=Checkout,Cart
```

For a refactoring that shouldn't be visible at all, use `expect=none`. That's the most useful line in this post. "Upgrade the theme, move the layout code to one class, change nothing" is a job you can now hand to an agent and check.

The rest, such as screens that need a login or data, come from a small text file that taps its way there:

```text
# src/test/ui-flows/order.flow
form com.example.CartForm
tap Add to cart
type Email = me@example.com
settle
shot Cart
tap Pay now
ignore Last updated
shot Receipt
```

## Three questions after every change

UI diff is the third tool in a set. When an agent writes most of the code, you need a quick answer to three questions, and reading every line isn't quick.

**What did it do to the code?** Start with the dashboard. It shows where the change landed and which methods to study first.

![The dashboard with the summary of a change](/blog/media-1225/code-visualizer-summary.png)

Then the Code Visualizer draws the old and the new logic of each of those methods. Green steps are new and red ones are gone. It also graphs the classes a change touches and what calls them.

![The flowchart of a method before and after a change, next to its code](/blog/media-1204/code-visualizer-highlights.png)

**What did it do to the data?** DB Studio compares your entities with the database and points out the missing index before your users find it. It knows the traps of an ORM too: a collection that loads with every row, a column the mapping expects and the table lacks, a list whose order depends on the engine. We introduced it {{< post-link path="/blog/build-linux-servers-on-a-mac" text="earlier this month" >}}.

![DB Studio listing findings for a schema](/blog/media-1225/db-studio-findings.png)

**What did it do to the screens?** UI diff.

All three run on your machine, and all three are open to the agent as well as to you.

## Why agents do well here

A platform is good for agents when the agent finds out quickly that it was wrong.

- **One codebase.** A feature on five platforms is one change to write and one to review. Agents working on separate iOS and Android apps produce two versions that drift apart, and you get to compare them.
- **A compiler that says no.** Java or Kotlin that calls a method an agent made up doesn't build.
- **Eyes.** The simulator starts in seconds and answers over MCP: the agent can read the component tree, tap, type and take a screenshot.
- **No Mac in the loop.** The cloud builds and signs the iOS app, so an agent on a Linux box can go from an idea to TestFlight.
- **It can check its own work.** Skills in each new project cover design, tests and store rules, with {{< post-link path="/blog/ai-built-uis-that-dont-look-ai-built" text="a UI lint" >}} that fails on the usual generated look.
- **And now it can see what it broke.**

You can only ship weekly if you know that yesterday's work still stands. If you ship every week to {{< post-link path="/blog/be-the-only-choice-in-a-small-store" text="a dozen stores" >}}, you want this in place before you start.

Run `mvn cn1:ui-diff` on the branch you have open now. The first run builds the base commit and takes a few minutes, and later runs reuse it. The [agents page](/agents/) shows how to connect the rest.

Tomorrow: {{< post-link path="/blog/python-on-your-iphone-kotlin-on-your-server" text="Python on Your iPhone, Kotlin on Your Server" >}}, and the shortest path from never having used Codename One to seeing your own app on a phone.
