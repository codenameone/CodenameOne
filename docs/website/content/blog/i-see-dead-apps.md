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
- **[A launch playbook that works for indie apps.](#the-indie-launch-playbook)** A launch page, the first three screenshots, localization, reviews, referrals, ads you can measure, niche stores, and a release cadence you don't dread.
- **[Free apps aren't free.](#sell-before-you-build)** Your users pay with their time and attention. Without a go-to-market plan you have a hobby, not a product.
- **[Your agent now builds the store listing.](#your-agent-builds-the-store-listing)** Storyboarded screenshots in real device frames, every language, listing copy checked against every field limit, pushed through the build cloud.
- **[And a big week of code.](#more-this-week)** Mail and chat with ready UI, settings in one annotated class, Google Play's new memory rules, card terminals and POS hardware, agentic photo and video editing, a foldable social network, 3D poker that reads your face, DB Studio and more.

## Coming This Week

- **Saturday, December 12:** {{< post-link path="/blog/mail-chat-and-ai-in-one-api" text="Mail, Chat, an AI Assistant and a Whole Social Network for Your App" >}}. IMAP, SMTP, chat and an inbox UI you don't have to draw, plus Plaza, a whole social network template.
- **Sunday, December 13:** {{< post-link path="/blog/settings-screen-from-one-class" text="Your Settings Screen From One Annotated Class" >}}. Persisted, searchable, in the right menu on a Mac, with a hidden screen for testers.
- **Monday, December 14:** {{< post-link path="/blog/google-play-memory-rules" text="Google Play Will Rank Apps by Memory. Here's What Changed in Your Build." >}}. R8 optimization, background bitmap trimming and faster Play Integrity checks.
- **Tuesday, December 15:** {{< post-link path="/blog/card-terminals-and-pos-hardware" text="Take Card Payments and Run a Register From Java" >}}. Tap to Pay, twenty terminal providers, printers, scanners, cash drawers and scales.
- **Wednesday, December 16:** {{< post-link path="/blog/agentic-photo-and-video-editing" text="Photo and Video Editing Your Users Can Describe in Words" >}}. On phones, desktops and the web, plus Tells, the 3D poker game that reads your face.
- **Thursday, December 17:** {{< post-link path="/blog/build-linux-servers-on-a-mac" text="Build a Static Linux Server Binary on Your Mac" >}}. Cross compiling the backend, a big round of runtime work, and DB Studio for seeing what your ORM really does.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><a href="#your-agent-builds-the-store-listing"><img src="/blog/media-1211/store-assets-search-preview.png" alt="The first three Wayline store screenshots at search result size" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Store screenshots.</figcaption></figure>
<figure style="margin:0"><a href="#mail-chat-and-ai-conversations-with-the-ui"><img src="/blog/media-1211/messaging-chat.png" alt="A group chat in ChatView with replies, reactions and read receipts" loading="lazy" style="width:100%;height:auto" /></a><figcaption>ChatView.</figcaption></figure>
<figure style="margin:0"><a href="#settings-in-one-class"><img src="/blog/media-1211/settings-screen.png" alt="A generated settings screen with Display and Sync groups" loading="lazy" style="width:100%;height:auto" /></a><figcaption>Settings.</figcaption></figure>
<figure style="margin:0"><a href="#photo-and-video-editing-your-users-describe"><img src="/blog/media-1211/media-editor.png" alt="The media editor with adjustment sliders and a prompt bar" loading="lazy" style="width:100%;height:auto" /></a><figcaption>The media editor.</figcaption></figure>
</div>
{{< /guide-block >}}

## Sell before you build

Here's how most apps die. A developer gets an idea and opens the IDE that night. Months later the app is done, polished, and tested. Now they need screenshots, so they grab a few from the simulator. They write a description at midnight the day before submission. They post a link on social media, their friends like it, and then nothing happens. Ever.

Nobody knew it existed, and by the time the developer thought about that, they were out of energy and out of time.

Marketing is the part we engineers hate. It feels like begging. It's slow, the feedback is vague, and it doesn't compile. So we postpone it until the end, and the end is the worst possible time to start. You need an audience waiting on launch day, and audiences take months to build.

So before you write a line of code, or a prompt, decide that you're going to sell this app, starting now.

"But my app is free." There's no such thing as a free app. Every install costs the user something they value more than a few dollars: their attention, their storage, a slot on their home screen, the ten minutes it takes to learn your app instead of the one they already use. You're asking for all of that, from strangers, in a store with millions of other apps asking for the same thing. A free app competes harder than a paid one, because the price was never the barrier. If you don't have a plan for how people will find it and why they'll pick it, you don't have a product yet. You have a hobby.

We want your app to make it, and over the past months we've been building the parts of your app that bring users in: [invite a friend with attribution](#turn-users-into-a-channel), [analytics that map every dollar](#stop-buying-ads-blind), and [review prompts](#ask-for-reviews-at-the-right-moment). This week we added [the store listing itself](#your-agent-builds-the-store-listing). More is coming in the weeks ahead.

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

Most people decide from the first three screenshots in a search result, at a size where only a short caption is readable. Build those three screens first, and make them great. As of today [your agent does most of this for you](#your-agent-builds-the-store-listing).

![The first three Wayline store screenshots at search result size](/blog/media-1211/store-assets-search-preview.png)

### Speak their language

An English-only listing ignores most of the planet. Each language has its own keywords and its own search results, so a localized listing competes in a much smaller pond. And screenshots of the app actually running in that language beat English screens with a translated caption.

That used to be the most tedious job on this list. Today's update turns it into a request to your agent:

- **Real captures per language.** `mvn cn1:agent -Dcn1.agent.locale=de` runs the app in German, with storage of its own, so the screenshots show your real German strings and the layouts they produce.
- **Right to left done properly.** Run it with `he` or `ar` and the captions flip, the composition mirrors, and the app itself is captured in its right-to-left layout.
- **Keywords researched per language.** The agent's store guide tells it to adapt the copy rather than translate it: a Spanish user searching for a budget app doesn't type the Spanish word for "budget tracker", and the keyword list per language is its own research.
- **Limits checked in every language.** German and Finnish run about 30% longer than English. `ListingCopy` checks every field of every locale against the store's limit, so the German subtitle that ran over is caught before Apple truncates it.
- **One feature graphic per language** for Google Play, from the same storyboard.

The files land in `cn1-metadata/<store>/<locale>/`, one folder per store and language, and one push hands them all to the build cloud, which applies them with your next production submission. If your app supports Spanish, German or Hebrew, prove it in the screenshots.

### Ask for reviews at the right moment

The worst time to ask for a review is at launch. The best time is right after the user did something that worked: finished a workout, sent the invoice, won the round. Ask a happy user, and route an unhappy one to you before they reach the store.

`AppReview` has been in Codename One for a while, and it does exactly this. Call it at the moment that matters:

```java {class="cn1-no-try"}
void invoiceSent() {
    AppReview.getInstance().requestReview();
}
```

Or let it pick the moment from engagement, and never nag more than once a month:

```java {class="cn1-no-try"}
AppReview.getInstance()
        .setMinimumLaunches(5)
        .setMinimumDaysInstalled(3)
        .setDaysBetweenPrompts(30)
        .setStoreUrl(storeUrl)
        .setSupportEmail("support@example.com");
// once a form is showing
AppReview.getInstance().registerSession();
```

On iOS, Android and the native macOS build it shows the store's own review prompt. On Windows, Linux and the web, where no store supplies one, it shows its own rating sheet:

![The fallback rating sheet asking the user to tap a star](/blog/media-1211/app-review-sheet.png)

Apple accepts only its own prompt (guideline 5.6.1), which is why a Mac App Store build never draws this sheet. That sheet sends a high rating to your store page and a low one to you. Route the unhappy ones to your own backend instead of an email:

```java {class="cn1-no-try"}
AppReview.getInstance().setFeedbackListener(new FeedbackListener() {
    public boolean lowRating(int rating) {
        return false; // true shows your own feedback screen instead
    }

    public void feedback(int rating, String text) {
        myBackend.submitFeedback(rating, text);
    }
});
```

A two-star review in the store hurts you for years. A two-star message in your inbox is a bug report you can fix by Friday.

### Turn users into a channel

Every app needs a reason to share it and an easy way to do it. Word of mouth is the only marketing channel that grows as you grow, and Codename One's invite API tracks it all the way to revenue:

```java {class="cn1-no-try"}
Invite invite = Invites.create(InviteRequest.create()
        .campaign("spring")
        .channel("share_sheet")
        .title("Join me")
        .description("I'm using this and thought of you.")
        .build());
Invites.share(invite, "Come and try this with me");
```

`Invites.create` works offline, so the share sheet never waits for a server. Or drop an `InviteButton` into a form and the whole flow is one component. On the friend's device, one call in `start()` recovers the invite that brought them in, even when the friend had to go through the store first:

```java {class="cn1-no-try"}
Invites.setInviteListener(new InviteListener() {
    public void inviteReceived(InviteAttribution attribution) {
        // attribution.getCampaign(), getCode(), getPayload()
        unlockWelcomeGift();
    }

    public void attributionUnavailable(String reason) {
        // most installs are not invited
    }
});
Invites.checkForInvite();
```

The match is exact on both platforms: Android carries the code through the Play install referrer, and on iOS the build generates an App Clip that hands it over through an app group. Register that group, `group.<your package>.cn1invite` unless you set `ios.invite.appGroup`, in your Apple developer account and provisioning profiles; without it the clip runs and every install reads as organic. If you ship your own clip and set `ios.invite.appClip=false`, your clip must write the code into the same group. Then you close the loop:

```java {class="cn1-no-try"}
Invites.conversion("signup");
Invites.conversion("subscribed", 9.99, "USD");
```

From then on, every analytics event that user sends carries the campaign, the channel and the invite code, including the `purchase` event the framework already reports for you. You know which campaign brought paying users, not just installs.

### Stop buying ads blind

Here's where most indie developers burn their money. They put $500 into ads, watch the download count go up, and have no idea whether any of those installs ever paid, stayed a week, or opened the app twice. The ad network reports clicks and installs because that's what it sells. It can't tell you what a dollar of ads returned, and that's the only number that matters.

{{< mermaid >}}
flowchart LR
    subgraph Blind[Without attribution]
      A1[$500 in ads] --> A2[2,000 installs] --> A3[???]
    end
    subgraph Mapped[With analytics and invites]
      B1[Campaign and channel] --> B2[Install] --> B3[Signup] --> B4[Purchase]
      B4 --> B5[Revenue per campaign]
    end
{{< /mermaid >}}

`Analytics` and invites give you that map. Every event carries the platform and your own dimensions, invited users carry their campaign and channel to the purchase, and you can tag the rest yourself:

```java {class="cn1-no-try"}
Analytics.setDimension("acquired_via", "reddit_ads_march");
```

Now a question like "is a referred user worth more than an ad install?" has an answer, in revenue, per platform. Run that comparison once and you'll know whether the next $500 belongs in ads or in a reward for the users who invite their friends. Nothing is sent until the user consents, and events fan out to Google Analytics, Firebase or our own provider.

### Win where the crowd is thin

Everyone fights for the same Google Play and App Store search terms. Meanwhile there are stores and platforms where the competition is a fraction of that, and where users are hungry for good apps:

- **Huawei AppGallery**, a first-class submission target in the build cloud, next to the App Store and Google Play.
- **The Android markets of China and beyond.** Xiaomi, OPPO, VIVO, Tencent MyApp, Baidu, 360 and others take a signed APK. The build produces one package per store, stamped with a channel id your app reads back with `Display.getInstance().getProperty("DistributionChannel", "")`.
- **Android without Google Play Services.** GrapheneOS, CalyxOS, /e/OS, Huawei and Amazon devices. Codename One apps run there, and push goes through UnifiedPush or Huawei Push Kit instead of Google's. Neither is automatic: UnifiedPush needs the `PushClient` API and your VAPID key in the `android.unifiedPush.vapidKey` build hint, and Push Kit needs `agconnect-services.json` in `native/android`.
- **The desktop and the web.** The same app ships to the Mac App Store, Windows, Linux and the browser. Most mobile competitors never show up there at all.

A smaller crowd means you're on the front page of a category instead of page twelve, and the users who find you there are loyal, because you solved a problem nobody else bothered to.

### Let one platform feed the others

This is where it gets interesting. Users don't live on one platform. Their friends don't either.

{{< mermaid >}}
flowchart LR
    G[GrapheneOS user<br/>finds you in a niche store] -->|invite| I[Friend on iPhone]
    H[Huawei user<br/>finds you on AppGallery] -->|invite| S[Friend on Samsung]
    W[Desktop user<br/>needed the Windows version] -->|invite| A[Colleague on Android]
    I --> R[Ratings and installs<br/>in the big stores]
    S --> R
    A --> R
{{< /mermaid >}}

A privacy-minded GrapheneOS user who finds your app in a niche store, because you're one of the few that works without Google, invites a friend who runs iOS. A Huawei user invites a friend with a Samsung. A team adopts your Windows version, because nobody else made one, and their phones follow. Each of those invites lands as a ranked install, with a rating, in the big store, where you'd never have broken through on ads alone.

And you can see it happen. Set the invite's channel to where the sender came from, and the invited user's events carry it along with their own platform:

```java {class="cn1-no-try"}
String store = Display.getInstance().getProperty("DistributionChannel", "");
Invite invite = Invites.create(InviteRequest.create()
        .campaign("friends")
        .channel(store.length() > 0 ? store : CN.getPlatformName())
        .build());
```

Now your analytics show "invited from AppGallery, installed on iOS, subscribed." That's segmentation working for you: win a niche, own it, and let it carry you into the markets everyone else is fighting over. One codebase is what makes this affordable. Shipping to seven targets is a build target for you, and a full rewrite for everyone else.

### Keep shipping

An app that updates every few weeks looks alive, to users and to the store algorithms. Each update is a new reason to post, a new line of release notes, and a new chance to ask for that review. The trouble is that every release used to cost an afternoon of uploading, clicking, and waiting. With Codename One the store submission is part of the build:

- **Submit from the build console.** Pick a finished build and send it to the App Store, the Mac App Store, Google Play, or Huawei AppGallery, to beta or production, with release notes. The console follows Apple's review state for you.
- **Metadata as code.** The listing for every language, screenshots included, lives in `cn1-metadata/` next to your source. `mvn cn1:metadata-push` sends it to the build cloud and your next production submission applies it, so a listing change is a commit you can review. A TestFlight upload has no store listing and leaves Apple's untouched. A store can also refuse one field, such as a locale the app hasn't enabled, while the build itself goes through, so read the console's warnings after you submit.
- **Or let the agent do it.** Through the build cloud's MCP server, your agent picks the build, submits it to beta, uploads the listing, and asks you before anything goes to production.
- **No Mac needed.** iOS builds and App Store submission run in the cloud, from any machine.

So the release cadence is set by how fast you fix things, not by how much you dread uploading them.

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

The agent fills in a privacy policy, support page and account deletion page from templates if you don't have them, runs the store audit, and only then asks for your go-ahead. `mvn cn1:metadata-push` sends everything to the build cloud, which applies it to App Store Connect and Google Play when you next submit a build for store review. The beta upload to TestFlight doesn't change the Apple listing, and a field the store refuses shows up as a warning in the console, not as a failed submission. You don't need a Mac for any of it, and the agent submits to beta first and production only when you say so.

### The rest of the funnel is already in the box

A listing gets you the download. The tools from the playbook above keep the user and bring the next one: [`AppReview`](#ask-for-reviews-at-the-right-moment) asks happy users for a rating and sends unhappy ones to you, [`Invites`](#turn-users-into-a-channel) turns each user into a tracked channel, and [`Analytics`](#stop-buying-ads-blind) maps every campaign to the revenue it produced. Together that's the whole funnel, from the search result to the friend they invite, and you wire none of it into each platform by hand.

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

![The generated settings screen with Display and Sync groups](/blog/media-1211/settings-screen.png)

Sunday's {{< post-link path="/blog/settings-screen-from-one-class" text="article" >}} shows both the annotation and the builder style.

### Ready for Google Play's memory rules

Starting February 15, 2027, Google Play measures every app's memory on real devices, and the limits depend on how much RAM the device has:

| Device RAM | Foreground | User-perceived service | Background |
| --- | --- | --- | --- |
| 4 GB | 2 GB | 1 GB | 1 GB |
| 6 GB | 2.25 GB | 1.25 GB | 1.25 GB |
| 8 GB | 2.25 GB | 1.5 GB | 1.5 GB |
| 12 GB | 3.25 GB | 1.75 GB | 1.75 GB |
| 16 GB | 4.25 GB | 2 GB | 2 GB |

Bitmaps get their own background budget, and apps with more than 10 MB of DEX code must be optimized, shrunk, and obfuscated. Apps that miss may lose visibility on the store. Codename One apps already shrink and obfuscate by default, and this week R8 optimization is on by default too, while Android builds now release decoded images the moment your app goes to the background. Monday's {{< post-link path="/blog/google-play-memory-rules" text="article" >}} has the details, plus Play Integrity's faster Standard requests.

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

Saturday's {{< post-link path="/blog/mail-chat-and-ai-in-one-api" text="messaging post" >}} takes Plaza apart.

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

Wednesday's {{< post-link path="/blog/agentic-photo-and-video-editing" text="media post" >}} covers Tells in depth.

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

The {{< post-link path="/blog/build-linux-servers-on-a-mac" text="Thursday post" >}} walks through DB Studio in depth.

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
