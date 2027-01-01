---
title: "Find Out Why Apple Will Reject You, Before Apple Does"
slug: find-out-why-apple-will-reject-you
url: /blog/find-out-why-apple-will-reject-you/
date: '2027-01-02'
author: Shai Almog
description: "Apple rejected 2,093,244 app submissions in 2025. The App Advisor reviews your app on your own machine first: every permission and the line of code behind it, every build hint, and each store rule it passes or breaks. Fix a finding in place, then keep it fixed in CI."
feed_html: "<img src=\"https://www.codenameone.com/blog/find-out-why-apple-will-reject-you.jpg\" alt=\"Know why Apple will reject you\" /> One command shows what a store will object to, the line of code that causes it, and a fix."
series: ["release-2027-01-01"]
---

![Know why Apple will reject you](/blog/find-out-why-apple-will-reject-you.jpg)

Apple reviewed 9,100,620 app submissions in 2025 and [rejected 2,093,244](https://www.apple.com/legal/app-store/transparency/2025/). That's close to one in four.

If you've been one of them, you know how it goes. You told people it ships Thursday. On Wednesday night you get a message quoting guideline 5.1.1, because the text of your camera prompt doesn't say what the camera is for. You fix one sentence, build, upload, and get back in line.

The sentence was missing for months. Your compiler didn't care and neither did your tests.

```bash
mvn cn1:advisor
```

With Gradle it's `./gradlew advisor`. It compiles your project, reviews it the way a store would, and opens this:

![The App Advisor overview with counts of blockers, warnings and passed rules, and a verdict for each platform](/blog/media-0101/app-advisor-overview.png)

Here's the whole thing in three minutes, on a gym app that starts with three blockers:

{{< guide-block >}}
<figure style="margin:24px 0"><video controls preload="none" poster="/blog/media-0101/app-advisor-overview.png" style="width:100%;height:auto;border-radius:10px"><source src="/blog/media-0101/app-advisor.mp4" type="video/mp4"></video><figcaption>Getting a finished gym app ready for the stores.</figcaption></figure>
{{< /guide-block >}}

## Why does my app want your contacts?

You'd be surprised what your own app asks for. A library adds a permission, a feature you removed leaves one behind, and the first person to read the full list is a reviewer.

![The Permissions view with each permission, the text the user reads and the line of code that causes it](/blog/media-0101/app-advisor-permissions.png)

Each permission comes with what it lets the app do, the words your user will read, the line of code that causes it, and how to do without it. The list is accurate because the advisor runs the same code our builders run when they decide on your permissions.

Permissions from a Gradle dependency are known once you've built the Android project locally or passed a merged manifest with `-Dadvisor.manifest`. Until then the advisor tells you it hasn't checked them.

## Fix it right there

A report with forty lines is homework. This one comes with an editor.

![A suggested permission text above the editor with the settings file](/blog/media-0101/app-advisor-fix.png)

Some fixes need nothing from you, such as a misspelled build hint, and *Fix it* repairs those in one press. Others need your words. The advisor can suggest a sentence about the contacts prompt, but you know what your app does with them, so you finish it.

Press *Save and check*. The advisor compiles the change and reviews the app again. (After a change in Kotlin, build the project and check again.) The cross turns into a check mark when the rule passes, and you get confetti. You've earned it.

![A finding that turned into a check mark, with confetti over the editor](/blog/media-0101/app-advisor-fixed.png)

It also covers payments, accounts, AI features, content from users, tracking, secrets in the code, the icon and your store pictures. It reviews iOS, Android, watch, TV, Mac, Windows, Linux and the web.

## When the advisor is right and you are too

Sometimes a finding is true and doesn't matter for your app. Dismiss it and say why. The reason goes into a file in your project:

```text
# <rule> [<path, hint or permission>] -- <reason>
IAP-NO-RESTORE common/src/main/java/com/acme/MockPurchase.java -- Purchases are simulated, nothing is sold.
SUB-NO-MANAGE -- Members cancel on our web page, which the settings screen links to.
```

Those reasons become a draft of your notes to the reviewer, which is the field everyone leaves empty and then regrets.

Answers that exist only in the store consoles are on a list called *Confirm yourself*. The advisor can't see them, so it never marks them as passed.

## No AI, no upload

You could paste your project into a chatbot and ask if Apple will like it. You'd get a confident answer, and tomorrow you'd get another one.

The advisor is a program with rules. The same project gives the same answer every time. It runs on your machine, and it only goes online if you ask it to check the addresses in your listing and your code. That means you can put it in CI and trust a red build:

```yaml
- name: Review the app
  run: ./mvnw -B cn1:advisor -Dadvisor.headless=true -Dadvisor.report=json
- name: Keep the report
  if: always()
  uses: actions/upload-artifact@v7
  with:
    name: app-advisor
    path: '**/target/app-advisor.json'
```

A blocker fails the build. Add `-Dadvisor.failOn=warning` if you like it strict.

{{< mermaid >}}
flowchart LR
    A[Your project] --> B[cn1:advisor]
    B --> C{Blockers?}
    C -->|yes| D[Fix in the editor]
    D --> B
    C -->|no| E[Submit to the store]
    B -.->|same rules| F[CI on every pull request]
{{< /mermaid >}}

AI is still welcome to do the fixing. While the window is open, your agent can read the findings over MCP with `advisor_report`, change the files, and ask for another review. The agent does the typing and the rules decide when it's done.

Will Apple approve you for sure? Nobody can promise that, because a person looks at your app and people have opinions. But you won't lose a week over a missing sentence again.

## Run it today

Update to this week's release and run `mvn cn1:advisor` on the app you plan to submit next. It works the same for Java, Kotlin and Python projects, and reads what the build reads. The [guide chapter](/developer-guide/maven-appendix-goals/#advisor) has all the options.

Then tell me in the comments what it found. I bet there's at least one permission you can't explain.

To let real people try the app before the store does, you can {{< post-link path="/blog/hand-out-a-link-approve-beta-testers-later" text="hand out a beta link" >}}. And to see your own code on your own iPhone without any store at all, **[join the Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** today.

Tomorrow we go underground: {{< post-link path="/blog/your-app-should-work-in-a-basement" text="Your App Should Work in a Basement" >}}.
