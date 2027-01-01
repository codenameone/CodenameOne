---
title: "Privacy"
date: 2020-09-11
slug: "privacy"
description: "What Codename One keeps about you on the website, in your account, in Codename One Vibe and in the apps you build, why, who else sees it, and how to delete it."
---

## Privacy policy

Last updated: January 1, 2027

This page covers the Codename One website, your Codename One account and the build cloud, [Codename One Vibe](/vibe/), and what apps built with Codename One send to us. Codename One Instant has [a page of its own](/instant-privacy/).

**In short:** we keep what we need to run the service and to help you. We don't sell it and we don't use it for advertising. You can delete your account, and what's in it, yourself.

### The website

You can read the whole website without an account. It has no advertising and no advertising trackers, and we don't use Google Analytics.

We use [Crisp](https://crisp.chat/en/privacy/) for the support chat and to see how the site is used. It stays off until you choose to enable it. Once it's on:

- Crisp can store cookies, and receives your IP address, the pages you visit and what you write in the chat.
- If you arrived through a link of a campaign of ours, we remember which one for the visit. If you then create an account, it's noted there.

We remember your choice for a year. You can change it at any time with "Manage Crisp consent" at the bottom of every page.

Some pages have videos from YouTube or Vimeo, or comments and code samples from GitHub. A few load a script from Google (reCAPTCHA) or from a public library host (jsDelivr). Those services see your IP address when such a page loads their part, and can use cookies of their own.

If you ask the [Initializr](/initializr/) to email you the next steps, we send that one email. We only write again if you confirm it from there.

### Your account

When you create an account we keep your name, email address, company if you give one, and your password in a form that can't be read back. If you sign in with Google, GitHub, Microsoft or Apple, we keep the link to that account and never see its password. We also keep:

- your plan and what was paid, but not your card number, which only the payment company has
- your builds: the app's name, package, target, time and result
- signing certificates, store keys and other secrets you store with us, encrypted
- when you were last active, and for a browser that stays signed in, its IP address and type
- the members of your organization

A cookie keeps you signed in, for up to seven days after you last used the site.

We use this to run your account and your builds, to write to you about them, to answer you, and to see which parts of the service are used. Your email address, name, company, plan and events such as a first build or a failed one are also in Crisp, so that whoever answers you knows what it's about. Crisp can add details that are public about you, such as a job title.

The project you send for a build and the finished files are deleted after three days. Until then you can download the result.

### Codename One Vibe

**While you make something**, it stays in your browser, or on your device in the Vibe app. You need no account for that. We count steps such as "started", "changed" and "published" under a random number, with the kind of app, and never with what you wrote in it. These counts are deleted after 400 days.

**When you publish**, your app, its pictures and what people enter in it are on our server, so that it can work. We also keep how much room it takes, how many people use it and how many visits it has.

**If you ask for a link by email** to go on later, we keep what you made and your address for 30 days. We send the link, one reminder two days later unless you opened it, and nothing else.

**If you use an AI**, you choose which one:

- A model in your browser or on your device gets what you write there, and it goes nowhere else.
- With a key of your own, your requests go straight from your browser or device to the company you chose, such as Anthropic, OpenAI or Google. The key stays with you.
- With Claude, or a coding assistant you connect, the description of your app passes through our server so that both sides can work on it. We delete it 30 days after the last change. What you write to the assistant goes to its maker.

We run no AI on what you make, and we don't train any with it.

**Help in Vibe** is a chat on our own server. We keep it so that the answer finds you.

### People who use an app made with Vibe

The owner of the app decides what it asks you for and what it's used for. We keep it for them, and every such app has a privacy page of its own that lists it. In short:

- Your name and email address sign you in, and what you enter is there for the owner and for whoever the app shows it to.
- The website of the app counts visits without knowing who made them. It has no trackers and no advertising cookies.
- If you pay by card, you do it on a page of Stripe, and the money goes to the owner. We never see your card number.
- You can delete your account in the app, under your name.

If an app breaks the rules, use the Report link on its website. What you write reaches our staff.

Our staff can take an app offline, for example after a report. An unused free app is deleted as described in [our promises](/vibe/promises/).

### Apps built with Codename One

An app you build sends us nothing by default. It contacts us when its developer turns on one of these services, and the developer is responsible for telling the people who use the app:

| Service | What we receive |
|---|---|
| Analytics | Screens and events, a random number for the installation, the device model, system version, screen size, language, country and app version. Deleted after 30 days, 180 days or two years, depending on the plan. |
| Crash protection | The error, where in the code it happened, and a part of the app's system log. In the error itself, email addresses are shortened and long numbers removed on the device. The log is sent as it is, so it holds whatever the app or the system wrote there. A crash in native code is also sent the way the system describes it. It's filed in the developer's own GitHub repository, and we keep the latest report of each error. |
| Sending a log | The log, and a registration of the device: the app, its version, the platform, the IP address and the browser type. |
| Push notifications | The address of the device at Apple, Google or another push service, and the messages sent to it. |
| Purchases | What was bought in the app, from the store's receipt, and the identifier the app gives the buyer. |
| Invitations | The code of an invitation, and random numbers for the installations that sent and opened it. |
| App verification | Proof from Apple or Google that the app and the device are genuine, an identifier of the device that we keep only as a hash, the system and app version, and signs of tampering. |
| Cloud secrets | The name of the secret the app asks for, its build and its package name. |
| Update checks | The app's build, package name and platform. |

An app made by an old version of Codename One can also register itself when it's first opened. The build hint `block_server_registration` turned that off.

### Who else is involved

These companies do part of the work for us, and receive only what that part needs:

| Company | What for |
|---|---|
| Cloudflare | Delivers our sites and protects them, and sees the IP addresses of visitors |
| Linode (Akamai) | Our servers: accounts and builds, and the apps published with Vibe |
| Amazon Web Services | Storage of build files |
| Mailgun | Emails about your account |
| Crisp | Support chat and contact history |
| Paddle and PayPal | Payment for our plans |
| Apple and Google | Payment for a plan you buy in their store |

When you ask us to, we also send things on for you, such as an app to a store or a crash to GitHub. We give nobody else anything about you unless the law requires it.

### Seeing, changing and deleting your data

- **Change it:** your name, company and email address are in your account settings in the [console](https://cloud.codenameone.com/console/).
- **Take it with you:** in Vibe you can download the whole project and everything people entered, on every plan.
- **Delete it:** use "Delete account" in the console, or "Delete my account" under "My apps" in the Vibe app. This deletes your account, your builds, your keys, the apps you published with everything in them, and your history in Crisp. It can't be undone. Build files that are still in storage follow within three days. What belongs to a team you're in stays with the team.

The database of the published apps is copied every night in case something breaks. Each copy replaces the one before. Linode also keeps backups of that server, the oldest about two weeks old, so what you delete is gone from all of them after about two weeks.

You can ask us what we have about you, or ask us to correct or delete it, whether or not you have an account.

### Children

Our services are for people who make apps. We don't knowingly keep anything about children who do so. If you think we do, write to us and we'll delete it.

### Changes and questions

When something here changes, this page changes with it, and so does the date at the top.

Write to us with the chat button on this website, or under Help in [Vibe](https://cloud.codenameone.com/vibe/), which needs neither an account nor Crisp.
