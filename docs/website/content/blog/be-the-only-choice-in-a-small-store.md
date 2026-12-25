---
title: "Be the Only Choice in a Small Store"
slug: be-the-only-choice-in-a-small-store
url: /blog/be-the-only-choice-in-a-small-store/
date: '2026-12-28'
author: Shai Almog
description: "Four installs from a small store can be worth more than four hundred from a big one, if those four people tell their friends. Release one app to the App Store, Google Play, Galaxy Store, AppGallery, Amazon, the Microsoft Store, Steam, winget, Homebrew, Flathub and more from one place, get paid in each, and turn every install into an invite."
feed_html: "<img src=\"https://www.codenameone.com/blog/be-the-only-choice-in-a-small-store.jpg\" alt=\"Be the only choice in a small store\" /> One console, 41 channels: 18 upload automatically and most of the rest get a prepared package. Plus billing in each store and invites that show which user invited which."
series: ["release-2026-12-25"]
---

![Be the only choice in a small store](/blog/be-the-only-choice-in-a-small-store.jpg)

Search Google Play for a habit tracker and you'll compete with hundreds of them, some with marketing budgets larger than your house. Search Flathub for one and you get 29 results, and most of those are to-do lists and calendars.

The best advertising an unknown app can get is to be the only good answer in a place where people are looking. Small stores are full of those places. Developers skip them because each one means another console, another billing SDK, another package format and another form. So we automated that part.

## Four installs

Say your app gets four installs a month on Flathub. It's tempting to call that nothing.

Now picture those four people. They run Linux on the desktop. They went looking for a native app in your category, found one, and it was yours. They have been ignored by nearly every vendor in your space. People like that write the forum post, answer "does anyone know a good app for this?" and tell the person at the next desk. A user you bought with an ad does none of it.

Four people who tell five friends each will still be bringing you users in March. The four hundred who tried you along with nine other apps on the same afternoon won't. And in a small community, the second friend who hears about you has heard about you twice.

## One console, 41 channels

The console's *Submissions > Stores* page lists 41 channels. You connect a store once, with a guided setup. After that, one release can go to every connected store the build fits.

| | Channels |
|---|---|
| **Uploaded for you** (18) | App Store, Google Play, Managed Google Play, Samsung Galaxy Store, Huawei AppGallery, Amazon Appstore, Honor, OPPO, vivo, RuStore, Microsoft Store, winget, Scoop, Homebrew, AppImageHub, Steam, plus two we host: an AltStore source and an apt repository |
| **Pull request opened for you** (2) | Flathub, F-Droid |
| **Kit prepared, you upload** (14) | EU and Japan iOS marketplaces, Aptoide, APKPure, Uptodown, ONE Store, Indus Appstore, Palm Store, Tencent MyApp, Setapp, GOG, Game Jolt, Samsung TV, LG TV, Microsoft Intune |
| **Listed, automatic upload coming** (7) | Xiaomi GetApps, Meta Horizon, Snap Store, Chocolatey, Arch User Repository, itch.io, Epic Games Store |

{{< mermaid >}}
flowchart LR
    A[One codebase] --> B[Cloud build]
    B --> C[Phones: App Store, Play, Galaxy, AppGallery, Amazon]
    B --> D[Windows: Microsoft Store, winget, Scoop]
    B --> E[Mac: Mac App Store, Homebrew]
    B --> F[Linux: Flathub, apt, AppImage]
    B --> G[Games: Steam]
{{< /mermaid >}}

Most stores want you to create the app and finish the first submission by hand. Updates after that are the part that repeats forever, and that's the part we took over. Stores in mainland China also ask for local paperwork, and the console has a checklist for it.

![Setting up App Store Connect and Huawei AppGallery in the console](/blog/media-1225/console-submissions.png)

### The one that isn't obvious: Windows, Mac and Linux

Your phone app is already a desktop app. The same project compiles to a native Windows, macOS and Linux program, with no browser engine inside. That's worth a lot more once there's somewhere to put it. `winget install you.app` and `brew install --cask you/tap/app` are how developers and administrators install software, and hardly any mobile developer shows up there.

## Pick stores by who's lonely in them

Don't connect everything on the first day. Rank stores by how badly their users are served.

- **Samsung Galaxy Store and Huawei AppGallery** come with the phone. New Huawei phones ship without Google Play, so an app that works without Google services has far fewer rivals there.
- **Amazon Appstore** is where Fire tablets get apps. If you make something for children or for the kitchen, that's a tablet audience.
- **Flathub, winget and Homebrew** reach technical people who recommend software for a living.
- **Steam** fits more than games. {{< post-link path="/blog/ship-your-java-game-on-steam" text="Here's how to ship on it" >}}.
- **Indus, ONE Store and Palm Store** are regional. Translate the listing and you may be the only app in your category that bothered.

Search your main keyword in each store before you decide. If the results are abandoned or off topic, that store goes to the top of your list.

## Get paid in every store

A store that isn't Google Play usually has its own billing SDK, and this is where most teams give up. In Codename One you list the stores in `codenameone_settings.properties`, and add the key or the file each store gives you:

```properties
codename1.arg.android.billing.stores=huawei,samsung,rustore
```

The supported names are `amazon`, `huawei`, `samsung`, `onestore` and `rustore`. One APK carries the billing you listed and uses the one that belongs to the store that installed it. Your purchase code stays as it was:

{{< code-langs >}}
```java {class="cn1-no-try"}
Purchase.getInAppPurchase().subscribe("pro_monthly");
```
```python
from java.com.codename1.payment import Purchase

Purchase.getInAppPurchase().subscribe("pro_monthly")
```
{{< /code-langs >}}

Receipts name the store they came from, and the server validates them with it. On the web and the desktop, where there's no store to bill through, the same product can be sold through your own Stripe or Paddle account. Someone who subscribes on an iPhone is a subscriber on their Linux laptop too. {{< post-link path="/blog/subscriptions-and-paywalls-without-a-revenue-cut" text="The commerce post" >}} explains that service, and we don't take a percentage.

## Turn every install into the next one

A small store gives you people who care. Now make it easy for them to talk.

{{< code-langs >}}
```java {class="cn1-no-try"}
Invite invite = Invites.create(InviteRequest.create()
        .campaign("spring")
        .channel("share_sheet")
        .title("Join me")
        .description("I am using this and thought of you.")
        .build());
Invites.share(invite, "Come and try this with me");
```
```python
from java.com.codename1.analytics.invite import InviteRequest, Invites

invite = Invites.create(InviteRequest.create()
                        .campaign("spring")
                        .channel("share_sheet")
                        .title("Join me")
                        .description("I am using this and thought of you.")
                        .build())
Invites.share(invite, "Come and try this with me")
```
{{< /code-langs >}}

The link knows who sent it. When the friend installs on a phone, the app can greet them by context ("Dana shared a list with you") and reward both sides. {{< post-link path="/blog/invite-link-through-app-store" text="Getting an invitation through the App Store and Google Play" >}} was the hard part, and it's done.

Here's what that does to four users. If each install brings half another one, 100 installs become 200 in the end, since the friends invite friends too. At 0.8, 100 becomes 500. An ad budget stops working the day you stop paying. This doesn't, if you ask at the right moment, which is just after the app did something the user was proud of.

{{< mermaid >}}
flowchart LR
    A[Small store, few rivals] --> B[A user who cares]
    B --> C[Invite with a reward]
    C --> D[Friend installs]
    D --> B
    B --> E[Review in that store]
    E --> A
{{< /mermaid >}}

Two things to do with it:

1. **Compare channels.** Analytics has a *Store* segment that shows which store each install came from. Look at who stays and who invites, by store. The store with the fewest installs is often the one with the best users.
2. **Ask for reviews where they count.** Ten good reviews stand out in a small store. Ten in a big one round to zero.

## Keep them all up to date

With more stores you get more versions in the wild, since each store reviews at its own pace. We shipped the other half of that this week. The console holds an update policy for each store, and one line in the app follows it:

{{< code-langs >}}
```java {class="cn1-no-try"}
AppUpdates.enforce();
```
```python
from java.com.codename1.system import AppUpdates

AppUpdates.enforce()
```
{{< /code-langs >}}

Call it from `start()` after your first form is showing. Set a recommended version and older installs get a prompt they can dismiss. Set a minimum version and they have to update before going on, which is what you want the day an old build corrupts data. The button opens the page of the store that user came from. For stores that don't report their page to us, you enter the address in the policy.

You change the policy in the console, so it reaches apps that are already installed. It's served on Basic and up, and `setPolicy` does it from your own server on any plan.

## A plan for January

1. Search your keyword in five small stores. Write down how many good answers you find.
2. Connect the two emptiest.
3. Build for desktop if you haven't. It's the same project.
4. Add the invite after the best moment in your app.
5. In a month, look at the Store segment and connect two more.

Automated submission starts on the Basic plan at $25 a month billed yearly, with five submissions a month. Production releases and invites come with Pro, at $85, with 50 submissions. The [distribution page](/app-distribution/) has the full list of channels.

Tomorrow: {{< post-link path="/blog/build-a-browser-extension" text="Build a Browser Extension That Runs in Safari Too" >}}. There's one more small store to be alone in, and it's inside the browser.
