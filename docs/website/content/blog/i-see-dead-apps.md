---
title: "I See Dead Apps"
slug: i-see-dead-apps
url: /blog/i-see-dead-apps/
date: '2026-12-11'
author: Shai Almog
description: "Most apps die with a handful of downloads because nobody started selling them until launch day. Every Codename One project now ships agent tools that storyboard and render your store screenshots in every language, write listing copy that fits each field, and hand it all to the build cloud, alongside invites, review prompts and analytics. Plus a practical launch playbook for indie apps."
feed_html: "<img src=\"https://www.codenameone.com/blog/i-see-dead-apps.jpg\" alt=\"I see dead apps\" /> Your app needs selling before it's built. Store screenshots, listing copy and localized captures from your agent, plus messaging, settings, Play's new memory rules, card terminals, photo and video editing and more."
series: ["release-2026-12-11"]
---

![I see dead apps](/blog/i-see-dead-apps.jpg)

I see dead apps. They're everywhere, and they don't know they're dead.

You've seen them too. Scroll any app store category past the first page and you're walking through a graveyard. Beautiful apps with careful animations, thoughtful onboarding and a dark mode, each one built by someone who poured months into it. Each one has four ratings, hasn't been updated in two years and has under a hundred downloads, most of them from the developer's family.

I've buried a few of my own. So has almost every developer I know. And the cause of death is almost never the code.

## TL;DR

- **[Selling starts before the first line of code.](#sell-before-you-build)** If you start marketing on launch day, the app is already dead.
- **[A launch playbook that works for indie apps.](#the-indie-launch-playbook)** A launch page, the first three screenshots, localization, reviews, referrals and the communities that don't hate you.
- **[Your agent now builds the store listing.](#your-agent-builds-the-store-listing)** Storyboarded screenshots in real device frames, every language, listing copy checked against every field limit, pushed through the build cloud.
- **[And a big week of code.](#more-this-week)** Mail and chat with ready UI, settings in one annotated class, Google Play's new memory rules, card terminals and POS hardware, agentic photo and video editing, a foldable social network, 3D poker that reads your face, DB Studio and more.

## Coming This Week

- **Saturday, December 12:** {{< post-link path="/blog/mail-chat-and-ai-in-one-api" text="Mail, Chat and an AI Assistant in Your App With One API" >}}. IMAP, SMTP, chat and an inbox UI you don't have to draw.
- **Sunday, December 13:** {{< post-link path="/blog/settings-screen-from-one-class" text="Your Settings Screen From One Annotated Class" >}}. Persisted, searchable, in the right menu on a Mac, with a hidden screen for testers.
- **Monday, December 14:** {{< post-link path="/blog/google-play-memory-rules" text="Google Play Is About to Police Your App's Memory. You're Covered." >}}. R8 optimization, background bitmap trimming and faster Play Integrity checks.
- **Tuesday, December 15:** {{< post-link path="/blog/card-terminals-and-pos-hardware" text="Take Card Payments and Run a Register From Java" >}}. Tap to Pay, twenty terminal providers, printers, scanners, cash drawers and scales.
- **Wednesday, December 16:** {{< post-link path="/blog/agentic-photo-and-video-editing" text="Photo and Video Editing Your Users Can Describe in Words" >}}. On phones, desktops and the web.
- **Thursday, December 17:** {{< post-link path="/blog/build-linux-servers-on-a-mac" text="Build Your Linux Server on a Mac, and Virtual Threads That Never Pin" >}}. Cross compiling the backend and a big round of runtime work.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><a href="#your-agent-builds-the-store-listing"><img src="/blog/media-1211/store-assets-search-preview.png" alt="The first three Wayline store screenshots at search result size" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Store screenshots.</figcaption></figure>
<figure style="margin:0"><a href="/blog/mail-chat-and-ai-in-one-api/"><img src="/blog/media-1211/messaging-chat.png" alt="A group chat in ChatView with replies, reactions and read receipts" loading="lazy" style="width:100%;height:auto" /></a><figcaption>ChatView.</figcaption></figure>
<figure style="margin:0"><a href="/blog/settings-screen-from-one-class/"><img src="/blog/media-1211/settings-screen.png" alt="A generated settings screen with Display and Sync groups" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Settings.</figcaption></figure>
<figure style="margin:0"><a href="/blog/agentic-photo-and-video-editing/"><img src="/blog/media-1211/media-editor.png" alt="The media editor with adjustment sliders and a prompt bar" loading="lazy" style="width:100%;height:auto" /></a><figcaption>The media editor.</figcaption></figure>
</div>
{{< /guide-block >}}

## Sell before you build

Here's how most apps die. A developer gets an idea and opens the IDE that night. Months later the app is done, polished, and tested. Now they need screenshots, so they grab a few from the simulator. They write a description at midnight the day before submission. They post a link on social media, their friends like it, and then nothing happens. Ever.

Nobody knew it existed, and by the time the developer thought about that, they were out of energy and out of time.

Marketing is the part we engineers hate. It feels like begging. It's slow, the feedback is vague, and it doesn't compile. So we postpone it until the end, and the end is the worst possible time to start. You need an audience waiting on launch day, and audiences take months to build.

So before you write a line of code, or a prompt, decide that you're going to sell this app, starting now. We want your app to make it, and over the past months we've been building the parts of your app that bring users in: invite a friend with attribution, analytics, review prompts. This week we added the store listing itself. More is coming in the weeks ahead.

{{< mermaid >}}
flowchart LR
    I[Idea] --> P[Launch page and waitlist]
    P --> B[Build in public]
    B --> L[Store listing ready before the app is]
    L --> D[Launch day with an audience]
    D --> R[Reviews, invites, updates]
    R --> B
{{< /mermaid >}}

We've walked many developers through launches and watched our own apps die more than once. What follows is the stuff that works.

## The indie launch playbook

### Put up a launch page before the code

One page. A headline that says what the app does for the person reading it, two or three mockups, and an email field. That's it. Post it wherever your future users hang out and count the signups.

This page does two jobs. It tests the idea before you spend months on it, and it builds the list you'll email on launch day. If a hundred strangers refuse to give you an email address for the promise, a thousand won't install the app. Rethink the promise, not the code.

Write the headline the way your user would say it. "Split rent without the awkward conversation" beats "A modern expense sharing platform" every time.

### Build in public

Post your progress: a short clip of a screen working, a design you're stuck between, a bug that made you laugh. The simulator records video for you, and a ten second clip does more than a paragraph. People who watch an app get built feel they own a piece of it, and they're the ones who rate it on day one.

### Write the store listing first

This sounds backwards, and it's the most useful thing on this list. Write the title, the one line promise and the captions for the first three screenshots before you build the screens. If you can't make those three captions compelling, the app doesn't have a clear story yet, and no amount of code will fix that.

Most people decide from the first three screenshots in a search result, at a size where only a short caption is readable. Build those three screens first, and make them great.

### Speak their language

An English-only listing ignores most of the planet. Localized listings with screenshots of the app actually running in that language beat English screens with a translated caption, and each language has its own keywords and its own search results, so a localized listing competes in a much smaller pond. If your app supports Spanish, German or Hebrew, prove it in the screenshots.

### Ask for reviews at the right moment

The worst time to ask for a review is at launch. The best time is right after the user did something that worked: finished a workout, sent the invoice, won the round. Ask a happy user, and route an unhappy one to you before they reach the store.

### Turn users into a channel

Every app needs a reason to share it and an easy way to do it. Give the sender something, track where installs come from, and double down on what works. Word of mouth is the only marketing channel that grows as you grow.

### Go where developers and users already are

Product Hunt, Hacker News, Reddit and niche forums all work, and all punish a drive-by link. Post as a person, tell the story of why you built it, answer every comment, and never ask for upvotes. A "Show HN" with a real story behind it and a founder in the comments has launched more indie apps than any ad budget.

### Keep shipping

An app that updates every few weeks looks alive, to users and to the store algorithms. Each update is a new reason to post, a new line of release notes and a new chance to ask for that review.

## Your agent builds the store listing

All of that is a lot of grunt work, and most of it is exactly the kind of work an AI agent is good at. So we built the tools, and they ship in the agent skill of every Codename One project.

Ask your agent to prepare the store listing. It gathers the facts about your app, its promise, its audience, its brand colors from `theme.css` and the languages it ships, then storyboards five to eight slides with the main story in the first three. Each slide names a screen to capture, a caption of two to five words with one highlighted word, and a layout. Then it stops. You approve the storyboard, the images and the text, every caption of it. The agent does the grunt work and the decisions stay yours.

![A full set of phone screenshots for the Wayline sample, including a Hebrew slide](/blog/media-1211/store-assets-phone-set.png)

If you use fastlane, this is the part it doesn't do: one storyboard for both stores, real right-to-left captures, field limits checked per language, and no Mac required. The agent captures the running app in the hidden simulator, framed in the same device skins the simulator uses, phones, tablets and foldables included. The composition is deterministic Java, so the same inputs always produce the same pixels and the agent can change one thing, render again and compare.

The whole set is one file, `store/storyboard.json`:

```json
{
  "app": "Bazaar",
  "metadata": "../common/cn1-metadata",
  "style": { "bg": ["17123f", "5b4ce0"], "accent": "ffd23f", "panorama": true },
  "locales": { "en-US": {} },
  "targets": [
    { "size": "apple-iphone", "skin": "skins/phone-ios.skin" },
    { "size": "google-phone", "skin": "skins/phone-android.skin" },
    { "size": "google-tablet-10-landscape", "skin": "skins/tablet-android.skin" }
  ],
  "slides": [
    { "only": ["apple-iphone", "google-phone"], "layout": "bleed",
      "screen": "shots/home-phone.png",
      "caption": { "en-US": "Shop *independent* stores" } },
    { "only": ["google-tablet-10-landscape"], "layout": "fold-half",
      "skin": "skins/foldable.skin", "screen": "shots/orders-tablet.png",
      "caption": { "en-US": "Orders on a *foldable*" } }
  ],
  "featureGraphic": { "icon": "../common/icon.png",
                      "tagline": { "en-US": "Independent stores, one app" },
                      "screen": "shots/home-phone.png" }
}
```

`PromoImage` renders every slide for every language and every store slot at its exact pixel size. It warns when a caption runs over five words, when it would be unreadable at search size, and when the screen covers too little of the image. It also renders the view that matters most, the first three images at search result size, so you judge them the way a stranger will.

### Every language, captured for real

For each language your app ships, the agent runs the simulator in that language with storage of its own:

```bash
mvn cn1:agent -Dcn1.agent.locale=he
```

That's an actual Hebrew run of the app, so right-to-left layouts, longer German words and every translated string show up as your users will see them. The captions flip to right to left and the composition mirrors:

![Three Hebrew App Store screenshots of Wayline with right to left captions](/blog/media-1211/store-assets-rtl-set.png)

Google Play's 1024 by 500 feature graphic comes from the same storyboard, one per language:

![The Wayline feature graphic with the icon, name and tagline beside a tilted phone](/blog/media-1211/store-assets-feature-graphic.png)

### Copy that fits

Store fields have hard limits, and the stores reject or truncate anything over them. The agent writes the title, subtitle, keywords, description and release notes for every language following a guide on store search, then checks them:

```text
java .agent-skills/codename-one/tools/ListingCopy.java
# == apple/en-US (primary)
#   App name              19/30   [#############.......]
#   Subtitle              27/30   [##################..]
#   Keywords              81/100  bytes [################....]
#   Promotional text      61/170  [#######.............]
# ...
# 0 error(s), 0 warning(s)
```

It fails on a field over its limit, a URL that isn't `https`, or an image of the wrong size or with an alpha channel. It warns about price words or emoji in a title and Apple keywords that repeat words already in your title, which Apple indexes anyway. That's a keyword slot you just got back.

The agent fills in a privacy policy, support page and account deletion page from templates if you don't have them, runs the store audit, and only then asks for your go-ahead. `mvn cn1:metadata-push` sends everything to the build cloud, which applies it to App Store Connect and Google Play. You don't need a Mac for any of it, and the agent submits to beta first and production only when you say so.

### The rest of the funnel is already in the box

A listing gets you the download. These keep the user and bring the next one. Invites carry attribution all the way to revenue:

```java {class="cn1-no-try"}
Invite invite = Invites.create(InviteRequest.create()
        .campaign("spring")
        .channel("share_sheet")
        .build());
Invites.share(invite, "Come and try this with me");
```

On the friend's device, `Invites.checkForInvite()` in `start()` recovers the invite that produced the download, and every later analytics event, including purchases, carries the campaign and the referrer. Or drop an `InviteButton` into a form and the whole flow is one component.

`AppReview` asks for the review at the moment you choose, or schedules it from engagement thresholds. It uses the native prompt on iOS and Android, and its fallback sends high ratings to the store and low ones to your inbox:

```java {class="cn1-no-try"}
AppReview.getInstance()
        .setStoreUrl(storeUrl)
        .setSupportEmail("support@example.com")
        .registerSession();
```

`Analytics` fans events out to Google Analytics or our own provider, and nothing is sent until the user consents. Together that's the whole funnel, from the search result to the friend they invite, and you wire none of it into each platform by hand.

## More This Week

The rest of the week was a lot of code.

### Mail, chat and AI conversations, with the UI

One model covers mail, chat and AI conversations, with ready components for the inbox, the chat thread, the mail reader and the composer. IMAP, SMTP and POP3 run in core over TLS sockets, and the backend compiles the same mail code.

```java {class="cn1-no-try"}
MailAccount account = new MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera");
ConversationList list = new ConversationList();
inbox.add(BorderLayout.CENTER, list);
account.connect().ready(c -> list.bind(account, null));
```

![An inbox rendered by ConversationList](/blog/media-1211/messaging-inbox.png)

Saturday's {{< post-link path="/blog/mail-chat-and-ai-in-one-api" text="article" >}} builds a mail client and a chat screen.

### Settings in one class

Every app needs a settings screen, and every one of us has written it ten times. Now you annotate static fields and the build generates a persisted, searchable settings screen. It lands under the app menu on a Mac, Tools on Windows and the overflow menu on a phone, and it has a developer section your testers unlock with seven taps on the version number.

```java {class="cn1-no-try"}
@PreferenceGroup("Display")
public class DisplayPrefs {
    @Preference(title = "Dark mode", description = "Use dark colors throughout the app")
    public static boolean darkMode;

    @Preference(title = "Server", visibility = SettingVisibility.DEBUG,
            choices = {"production", "staging", "local"})
    public static String server = "production";
}
```

Sunday's {{< post-link path="/blog/settings-screen-from-one-class" text="article" >}} shows both the annotation and the builder style.

### Ready for Google Play's memory rules

Starting February 15, 2027, Google Play holds apps to memory limits per device tier, including bitmap memory in the background, and requires apps with more than 10 MB of DEX code to be optimized, shrunk, and obfuscated. Apps that miss may lose visibility on the store. Codename One apps already shrink and obfuscate by default, and this week R8 optimization is on by default too, while Android builds now release decoded images the moment your app goes to the background. Monday's {{< post-link path="/blog/google-play-memory-rules" text="article" >}} has the details, plus Play Integrity's faster Standard requests.

### Card terminals and the whole register

Tap to Pay on iPhone and Android, Stripe and Adyen readers, and more than twenty terminal providers across Europe, the Americas and Asia, all behind one `PaymentTerminal` interface. Around it sits the rest of a register: thermal receipt printers, cash drawers, customer displays, barcode scanners and scales.

```java {class="cn1-no-try"}
TapToPay tap = new TapToPay(tokens, "tml_XXXX");
tap.collect(new TerminalPaymentRequest(450, "USD").setProviderReference(clientSecret))
   .ready(r -> { if (r.isApproved()) Dialog.show("Paid", r.getTransactionId(), "OK", null); });
```

Tuesday's {{< post-link path="/blog/card-terminals-and-pos-hardware" text="article" >}} builds a register.

### Photo and video editing your users describe

"Crop to a square, make it moodier and add the caption Friday." `com.codename1.ai.edit` turns that into edits on a layered document, with a ready editor component and one undo history for manual and AI edits. It's portable Java, so it runs everywhere Codename One runs, desktop and web included, with a cloud model or one on the device.

![The media editor with a warm filter and a caption](/blog/media-1211/media-editor-filters.png)

Wednesday's {{< post-link path="/blog/agentic-photo-and-video-editing" text="article" >}} covers photos, video and letting other agents edit through MCP.

### Build the Linux server on your Mac

`mvn cn1:backend-package -Dcn1.backend.target=musl-arm64` now produces a static Linux server binary straight from a Mac, with no emulation. And virtual threads that wait or sleep no longer hold an OS thread hostage, so a burst of push notifications can't wedge the server. Thursday's {{< post-link path="/blog/build-linux-servers-on-a-mac" text="article" >}} covers both.

### Plaza: a social network that knows where the fold is

Plaza is a complete social network template, app and backend in one project, with four presets: microblog, friends, pin board, and forum. You shape the network from an admin console without code. On a foldable it puts the feed on one side of the hinge and the live activity or the conversation on the other, and moves them as the device folds:

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/plaza-fold.jpg" style="width:100%;max-width:640px;height:auto;display:block;margin:16px auto" aria-label="Plaza on a foldable, the feed and live activity on either side of the hinge"><source src="/blog/media-1211/plaza-fold.mp4" type="video/mp4"><a href="/blog/media-1211/plaza-fold.mp4">Download the Plaza foldable video</a>.</video>
{{< /guide-block >}}

That's the new fold-aware layout support. `FoldLayout` puts a primary and a secondary pane on either side of the hinge, side by side on a book fold and above and below on a table-top fold, and falls back to whatever you choose on a regular phone:

```java {class="cn1-no-try"}
Form mail = new Form("Mail", new FoldLayout(FoldLayout.FALLBACK_PRIMARY_ONLY));
mail.add(FoldLayout.PRIMARY, inbox);
mail.add(FoldLayout.SECONDARY, message);
mail.show();
```

`FoldAvoidingLayout` wraps any layout so nothing lands under the hinge, and a form re-lays itself out or animates when the device folds, with no listener to write. Override `Form.onFoldChanged(FoldState)` when you want to swap content. The simulator has a foldable skin with a hinge slider, so you can test all of it without the hardware.

![Two panes on either side of a vertical hinge](/blog/media-1211/fold-book-open.png)

Create it from the Initializr as the "Social network" template.

### Tells: 3D poker that reads your face

Tells is a Texas Hold'em battle royale in a 3D room. Twelve players start, the blinds climb like a closing storm, and tables merge as players bust. Nine characters with their own personalities fill the empty seats, and friends join a private table with a six letter code.

The poker face trainer is the best part. It watches your face through the front camera, on the device, learns your resting expression, then watches the second and a half after you see your cards. Raise an eyebrow at pocket aces and the bots notice, fold, and your grade drops. Nothing from the camera leaves the phone.

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/tells-phone.jpg" style="width:100%;max-width:360px;height:auto;display:block;margin:16px auto" aria-label="Tells on a phone, a hand of battle royale in a 3D room"><source src="/blog/media-1211/tells-phone.mp4" type="video/mp4"><a href="/blog/media-1211/tells-phone.mp4">Download the Tells phone video</a>.</video>
{{< /guide-block >}}

The table is a `GameView` with physically based materials, shadows and particles for the cigar smoke, voice chat runs over WebRTC between phones, and the server deals online hands so every phone sees only its own cards. The same game turns its table sideways on the desktop:

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/tells-desktop.jpg" style="width:100%;height:auto;display:block;margin:16px auto" aria-label="Tells on the desktop with a wide table"><source src="/blog/media-1211/tells-desktop.mp4" type="video/mp4"><a href="/blog/media-1211/tells-desktop.mp4">Download the Tells desktop video</a>.</video>
{{< /guide-block >}}

It's the "Card game" template in the Initializr.

### DB Studio: see what your ORM really does

Last week's [Code Visualizer](/blog/review-ai-generated-code-visually/) showed you the code your agent wrote. DB Studio does the same for your data. It reads your compiled entities exactly as the build does, plans the schema each of six databases would get, compares it to a live database or your migrations, and reports findings with stable rule IDs: a foreign key with no index, a column name that's a reserved word in Oracle, a timestamp that breaks in 2038.

![DB Studio summary with findings by group and an entity by engine grid](/blog/media-1211/db-studio-summary.png)

```bash
mvn compile cn1:db-check -Ddbstudio.failOn=warning
mvn compile cn1:dbstudio -Ddbstudio.url=jdbc:postgresql://localhost/shop -Ddbstudio.user=shop
```

The first line fails a CI build on a warning. The second opens the studio, with a schema diagram, a field to column mapping view and a read-only SQL console. Your agent drives the same window over MCP: it reads the findings, fixes the entity, recompiles and asks the studio to confirm, while you watch the diagram update.

![An agent's note on the schema diagram narrowing it to one table](/blog/media-1211/db-studio-note.png)

When an agent writes your data layer, you need to see it, and you shouldn't have to read every annotation to do that.

### Agents stop saying "Codename One can't do that"

Here's a pattern I see every week. Someone asks their agent for a toast message and it confidently reports that Codename One doesn't have one. It does. It's called `ToastBar`, and the agent searched for the wrong word in the wrong place.

Every project now ships a capability index in its agent skill: every public type, notable method, Maven goal, skill tool and MCP server, each listed with the names other stacks use for the same thing.

```text
$ grep -ri -E 'toast|snackbar' references/capabilities/
components.md:ToastBar | toast, snackbar, Toast.makeText, status message, notification bar, flash message, alert banner, in-app notification | com.codename1.components.ToastBar | ...
desktop.md:DesktopNotifications | desktop notification, toast notification on desktop | com.codename1.desktop.DesktopNotifications | ...
```

`SharedPreferences` and `UserDefaults` find `Preferences`. It's split into more than a hundred small files, one per package, so a search returns a line and never floods the agent's context. The build fails if the index falls out of date.

### Faster Play Integrity checks

`DeviceIntegrity.requestStandardIntegrityToken()` adds Google's Standard requests next to the classic call. The token provider is warmed up when the app starts, so a check takes a fraction of a second instead of seconds, which makes it practical to attest every sensitive action, a transfer or a high score, instead of once per session. Monday's article shows the client and the server side.

## Start selling today

Your app deserves users who rely on it. Open the [Initializr](https://start.codenameone.com/), generate a project, and before you write a line of the app, ask your agent to write the store listing for the app you're about to build. If it can't make the first three screenshots exciting, you've just saved yourself six months. If it can, put up that launch page tonight.

Tomorrow: {{< post-link path="/blog/mail-chat-and-ai-in-one-api" text="mail, chat and an AI assistant in one API" >}}.
