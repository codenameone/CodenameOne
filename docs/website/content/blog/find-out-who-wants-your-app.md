---
title: "Find Out Who Wants Your App Before You Build It"
slug: find-out-who-wants-your-app
url: /blog/find-out-who-wants-your-app/
date: '2026-12-26'
author: Shai Almog
description: "Launchpad hosts a free launch page and waitlist for an app that doesn't exist yet. Your mockup becomes a prototype visitors can tap, two ideas can compete for signups, and your agent can run the whole experiment from the command line. A practical guide to validating, launching and relaunching an indie app."
feed_html: "<img src=\"https://www.codenameone.com/blog/find-out-who-wants-your-app.jpg\" alt=\"Find out who wants your app before you build it\" /> A free launch page with a waitlist, referrals and a prototype people can tap, made from your mockup. Test two ideas before you write either one."
series: ["release-2026-12-25"]
---

![Find out who wants your app before you build it](/blog/find-out-who-wants-your-app.jpg)

You have an idea for an app. You can spend four months building it and then learn whether anyone cares, or you can learn that next week. **Launchpad** is for the second option. It turns a mockup into a small prototype, puts it on a hosted launch page with a waitlist, and tells you how many people tried it and how many signed up. It's free.

Two weeks ago I wrote about {{< post-link path="/blog/i-see-dead-apps" text="dead apps" >}}: the thousands of good apps with a handful of installs, most of them from the developer's family. The cause of death is almost always the same. Nobody was waiting for them. This post is about getting people to wait.

## Let people tap the idea

Most waitlist pages ask a stranger for an email address in exchange for a paragraph and a picture. That's a lot to ask. A paragraph can describe any app, including the ones that never ship.

So give them the app. One command imports your design, turns the links you drew between screens into taps, and builds the result for the browser:

```bash
mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch
mvn cn1:launchpad-publish
```

The first publish writes a starter `launchpad/site.json` and stops. Put your pitch in it and publish again, and you get the link to your draft.

The prototype command reads Sketch, PSD, SVG, a Figma link or a folder of plain HTML pages. If you don't own a design tool, your coding agent can write the HTML.

![A launch page with a prototype running in a phone next to the pitch](/blog/media-1225/launchpad-step3-prototype.png)

The visitor sees a phone with your first screen in it, presses *Try it*, and starts tapping. We think that will convert better than a screenshot, because a person who has just planned a day in your planner has already used it once. You don't have to take our word for it: the A/B report below will tell you whether it's true for your app.

The prototype's screens are ordinary Codename One forms in your project. When the idea wins, you already have the first screens for iOS, Android, desktop and the web.

## Make two ideas compete

Asking friends which idea is better gets you politeness. Asking strangers to sign up gets you data.

A Launchpad site can hold up to four variants beside the base page, and each one can have its own prototype, screenshots, headline, and pitch. You're testing whole products, and nobody had to build one.

```bash
mvn cn1:launchpad-prototype -Dcn1.design=designs/week.sketch  -Dcn1.prototype=week
mvn cn1:launchpad-prototype -Dcn1.design=designs/focus.sketch -Dcn1.prototype=focus
```

Each command ends by printing the line to add to `launchpad/site.json`. Add the second idea to `variants` there, with its own pitch, and publish again.

{{< mermaid >}}
flowchart LR
    A[Two mockups] --> B[Two tappable prototypes]
    B --> C[One launch page]
    C --> D{Who signs up?}
    D -->|Idea A| E[Build A]
    D -->|Idea B| F[Build B]
    D -->|Nobody| G[New pitch or new idea]
    G --> A
{{< /mermaid >}}

"Nobody" is a useful answer. It cost you a weekend. The same answer after four months of development costs you the four months, and usually the will to try again.

A small site won't give you statistical certainty, so look for a large difference and ignore a small one. Twelve signups against three is worth acting on. Twelve against ten means the two ideas are about as good, and you should build the one you'd enjoy.

## Turn a list into a community

A list of addresses goes cold in a few weeks. The page gives people reasons to come back.

- **A place in line.** Each subscriber gets a private page with a referral link. When a friend confirms, the referrer moves up. You set the rewards, such as "3 friends: skip the line".
- **Ideas and votes.** Visitors suggest features and vote on them. You approve each idea before it appears. This is your roadmap, ranked by the people who intend to use it.
- **A leaderboard**, with masked addresses, for the people who enjoy that.
- **Updates.** You can export the list as CSV or receive each confirmed signup through a signed webhook, and write to people from whatever mail tool you already use.

![Rewards, top referrers and ideas on a Launchpad page](/blog/media-1225/launchpad-step4-community.png)

New lists look empty, and an empty list scares people away. So Launchpad hides the numbers until 50 people have confirmed. You can pick another threshold or never show them.

Every signup is confirmed by mail before it counts, and a referral from the referrer's own network or a mailbox alias earns nothing. The number you see is people.

## A real one

Here's [a live Launchpad page](https://cloud.codenameone.com/launch/quantum-office):

![A live launch page made with Launchpad](/blog/media-1225/launch-quantum-desktop.png)

Look at what the page does before it talks about features. The headline is what the reader gets. The next line says what's in it. Then there's one button. The screenshots, the questions and the idea board come after that, for people who want more.

Steal that order. A headline about the reader, one sentence of detail, one action.

## Have your agent run the experiments

A Launchpad site is a small JSON file plus a prototype. There's no HTML to write and no page builder to click through, so an agent can do all of it. Connect Claude Code or Codex to the `codenameone-cloud` MCP server ([setup is here](/agents/)) and give it a job:

```text
I have an idea for a planner that starts from the deadline and plans backwards.
Make two prototypes: one built around a week view, one around a single "do this
now" card. Publish a launch page that compares them, and show me the draft first.
Every Monday, read the report. If one variant is clearly ahead, tell me why you
think it is, and draft the next variant to test against the winner.
```

The agent draws the screens, builds the prototypes, writes the copy and shows you a draft. Publishing, changing a live page, showing a visitor's idea, exporting addresses and inviting testers each wait for you to approve them. The agent runs the experiment and you make the decision.

That changes what's practical for one person. Nobody working alone after their day job has time to run a new positioning test each week. Your agent does.

![The A/B report in the console with views and signups for each version](/blog/media-1225/launchpad-ab-report.png)

## From the waitlist to the beta

When there's something to install, link the site to a beta program and invite the next 10, 50 or 200 confirmed people. iPhone users are added to your TestFlight group, and Android users get your Google Play opt-in link. {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="Monday's post on beta testers" >}} covers that side.

Start with 10. They'll find the same three problems that 200 would have, and you'll still have 190 first impressions left.

## Launch again

Launch day gets treated like a wedding: one date, months of nerves, no second try. For an unknown app it's closer to an open mic night. If nobody came, nobody remembers, and you can go again next week with a better set.

A new version is a reason to launch. So is a new language, a new platform, or an audience you hadn't thought of. The tools are the same each time:

1. Write a new pitch for one group of people. "A planner for wedding photographers" beats "a planner for everyone".
2. Make a variant with a prototype of the screen that group cares about.
3. Post it where that group already talks, and answer every reply.
4. Read the report after a week. Keep the winner, change one thing, go again.
5. Invite the people who signed up and ask them what almost stopped them.

I'd plan for five of these in the first quarter. You'll be embarrassed by the first pitch by the time you write the fifth, which is the point.

## Start this week

1. Draw three screens, or ask your agent to.
2. Run the two commands at the top.
3. Read the draft on your phone. If you can't tell what the app does in five seconds, rewrite the headline.
4. Run `mvn cn1:launchpad-publish -Dlive=true` and send the link to ten people who don't love you.

A free account includes 5 launch sites. The [Launchpad page](/launchpad/) has the full feature list, and the developer guide walks through a complete site.

Tomorrow: {{< post-link path="/blog/why-nobody-installs-your-app" text="Why Nobody Installs Your App, and What to Fix" >}}. Your page is getting visits and your listing isn't getting installs. We'll find out where people leave.
