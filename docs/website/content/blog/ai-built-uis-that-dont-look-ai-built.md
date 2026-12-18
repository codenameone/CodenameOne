---
title: "AI Built UIs That Don't Look AI Built"
slug: ai-built-uis-that-dont-look-ai-built
url: /blog/ai-built-uis-that-dont-look-ai-built/
date: '2026-12-24'
author: Shai Almog
description: "An agent builds a working screen in a minute, and it breaks in dark mode, clips its text and stretches its buttons across a desktop window. Codename One projects now give agents ten checkable UI rules, a lint that reads the compiled classes in a second, and a tool that renders every screen in both modes and both sizes. Plus a prompt injection guard for the AI features you build yourself."
feed_html: "<img src=\"https://www.codenameone.com/blog/ai-built-uis-that-dont-look-ai-built.jpg\" alt=\"AI built UIs that don't look AI built\" /> Ten checkable UI rules for agents, a lint that runs in a second, screenshots of every screen in light and dark, and a prompt injection guard for your own AI features."
series: ["release-2026-12-18"]
---

![AI built UIs that don't look AI built](/blog/ai-built-uis-that-dont-look-ai-built.jpg)

You can spot an AI built screen from across the room. The icons stay black when you switch to dark mode. A sentence is cut off with three dots. One button stretches the full width of a 27-inch monitor. There's a white box around a card that should have blended in.

The screen "works". The agent ran the code, nothing crashed, and it told you it was done. It never looked.

We found this out on ourselves. We polished our own build console, our sample apps and our desktop tools with agents over the past weeks, and the same handful of mistakes kept coming back. So we wrote them down as rules, built a lint that catches them, and shipped both in the skill every Codename One project gives its agent.

## Ugly is checkable

Most ugly screens come from a short list of habits, and each one can be checked by a machine. These are the rules an agent in a Codename One project now reads before it touches your UI:

1. **Start from the native theme.** Add a style only for a role the theme lacks, and give it a dark mode rule when it sets colors. Hundreds of private styles repainting what the theme already does is how an app ends up inconsistent and broken in dark mode.
2. **Icons belong to the component.** Set a material icon on the component so it follows the theme. An icon rendered to an image freezes its color, so it's wrong in dark mode and in pressed and disabled states.
3. **A `Label` is one line.** Anything longer than a few words is a `SpanLabel`.
4. **A `SpanLabel` needs a bounded width.** Put it in the center of a `BorderLayout`, in a vertical box, or last in a row.
5. **Buttons keep their natural width** on wide screens.
6. **No hard coded sizes.** Let the layout size things.
7. **A browser, a video, a map or a list goes in `BorderLayout.CENTER`.**
8. **Scroll one axis.**
9. **No inline colors.** Style in `theme.css`.
10. **Look at every screen**, in both modes and both sizes, before calling the work done.

Rule two in code, the wrong way and the right way:

{{< code-langs >}}
```java {class="cn1-no-try"}
// Frozen: the glyph is baked into an image with today's color
button.setIcon(FontImage.createMaterial(FontImage.MATERIAL_SETTINGS, style));

// Live: follows the theme, dark mode, pressed and disabled states
button.setMaterialIcon(FontImage.MATERIAL_SETTINGS);
```
```kotlin
// Frozen: the glyph is baked into an image with today's color
button.setIcon(FontImage.createMaterial(FontImage.MATERIAL_SETTINGS, style))

// Live: follows the theme, dark mode, pressed and disabled states
button.setMaterialIcon(FontImage.MATERIAL_SETTINGS)
```
```python
# Frozen: the glyph is baked into an image with today's color
button.setIcon(FontImage.createMaterial(FontImage.MATERIAL_SETTINGS, style))

# Live: follows the theme, dark mode, pressed and disabled states
button.setMaterialIcon(FontImage.MATERIAL_SETTINGS)
```
{{< /code-langs >}}

We moved the icon calls in our own templates from the first form to the second. Every one of them was a dark mode bug waiting for a user to find it.

Rule one is the one you can see from across the room. These are our own desktop tools, before and after the same treatment. On the left, a private theme repainting every control. On the right, the native theme with a handful of styles on top:

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,280px),1fr));gap:16px;align-items:start;margin:24px auto">
<figure style="margin:0"><img src="/blog/media-1218/tools-gamebuilder-editor-before.png" alt="The Game Builder editor before, with a fixed navy theme and oversized controls" loading="lazy" style="width:100%;height:auto" /><figcaption>Game Builder, before.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/tools-gamebuilder-editor-after.png" alt="The Game Builder editor after, using the native desktop theme with a larger stage and readable panels" loading="lazy" style="width:100%;height:auto" /><figcaption>Game Builder, after.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/tools-codename-one-settings-basic-before.png" alt="Codename One Settings before, with its own custom theme" loading="lazy" style="width:100%;height:auto" /><figcaption>Codename One Settings, before.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/tools-codename-one-settings-basic-after.png" alt="Codename One Settings after, using the native desktop theme" loading="lazy" style="width:100%;height:auto" /><figcaption>Codename One Settings, after.</figcaption></figure>
</div>
{{< /guide-block >}}

The stage got bigger, the hierarchy became readable and the text stopped clipping, mostly by deleting styles.

## A lint that runs in a second

Rules in a document are suggestions. An agent under pressure to finish skips suggestions. So the rules are a tool:

```bash
mvn -q compile
java .agent-skills/codename-one/tools/UiLint.java common/target/classes
```

`UiLint` reads your compiled classes. It needs no simulator and no display, and it finishes in a second or two, so an agent can run it after every edit. It reports a file, a line and a rule:

| Rule | What it caught |
|---|---|
| `baked-icon` | An icon rendered to an image and set on a component |
| `static-icon` | The static icon helper that freezes a color |
| `long-label` | A sentence in a one line `Label` |
| `span-in-row` | Wrapping text where it has no width to wrap in |
| `undefined-uiid` | A style name the theme never defines |
| `inline-style` | Colors and fonts set in code |
| `explicit-size` | A hard coded preferred size |
| `needs-center` | A browser, video, map or list outside the center |
| `nested-scroll` | A scrolling thing inside a scrolling thing |
| `scrollable-both` | Scrolling on two axes at once |

It exits non-zero on an error, which is the only language an agent reliably respects. A finding that's deliberate goes in `ui-lint-accepted.txt` with its reason, like this one from our own Dash sample:

```text
baked-icon Desk#*  # the legend dot takes the chart series colour, which is data, not theme
```

That file matters as much as the lint. It turns "the agent suppressed a warning" into a reviewable line with a justification.

## Then it has to look

Static checks can't see a layout. For that there's `UiShots`:

```bash
java .agent-skills/codename-one/tools/UiShots.java com.example.myapp.MyApp --cp "$CP"
```

`$CP` is your app's compiled classes plus its dependencies, and the skill has the line that builds it. The tool boots your app and renders its start form and every `Form` subclass it finds at phone size and desktop size, in light and in dark. It writes the images, a contact sheet per size and an `index.html` into `target/ui-shots`, and runs a second lint, `GuiLint`, over the live component tree. That one finds what only shows up at run time: the opaque container that becomes a white box in dark mode, the zero size component that has text in it, the button stretched across a desktop column.

{{< mermaid >}}
flowchart LR
    A[Agent edits a screen] --> B[Compile]
    B --> C[UiLint: bytecode, about a second]
    C -->|errors| A
    C -->|clean| D[UiShots: every form, phone and desktop, light and dark]
    D --> E[GuiLint over the live component tree]
    E -->|findings| A
    E -->|clean| F[Agent reads the contact sheet, then reports]
{{< /mermaid >}}

A careful designer checks all four renders of every screen. An agent never did, unprompted. Now it's one command, and the skill tells the agent that UI work isn't done until it has run.

New Java 17 projects from the [Initializr](https://start.codenameone.com) carry the skill and the tools under `.agent-skills/codename-one`. For a project that already has the skill, `java .agent-skills/codename-one/tools/UpdateSkills.java --dir .agent-skills/codename-one` pulls the current version.

## We fixed the framework too

Some of what the agents kept tripping on was our fault, and no rule fixes a framework bug.

A dark mode CSS rule that only changed a border's color used to lose the border's radius, so a rounded card went square the moment the user switched themes:

```css
Card { background-color: white; border: 1px solid #cccccc; border-radius: 2mm; padding: 4mm; }
@media (prefers-color-scheme: dark) {
    Card { background-color: #102B66; border: 1px solid #4C6EA8; }
}
```

The dark rule now inherits the radius. A `SpanLabel` used to shift after a theme refresh, which made a whole screen jump when an app went dark. A material icon on a translucent or rounded component painted a darker square behind itself. All three are fixed, for agents and for you.

## Guard the AI features you build

Your app probably has a model in it by now, or will soon: a summary, a search, an assistant. The moment user text reaches a model, so does every attempt to hijack it.

We built a guard for the {{< post-link path="/blog/your-own-support-chat-in-app-and-on-the-web" text="support chat" >}}. It's a public API, and it works for any feature:

```java {class="cn1-no-try"}
PromptGuard guard = PromptGuard.defaults();
GuardResult in = guard.check(userText, GuardSource.USER);
if (!in.isAllowed()) {
    return "refused: " + in.describe();
}
String boundary = guard.newBoundary();
String prompt = PromptGuard.framingInstructions(boundary) + "\n\n"
        + guard.frame(in.getText(), GuardSource.USER, boundary);
```

Nothing is trusted except your own system prompt. User text, a retrieved document, a tool's output and the model's own reply each get checked as their own kind of source.

- **On the way in** it catches instruction overrides in 22 languages, role spoofing, invisible characters, mixed scripts and encoded payloads, after undoing look-alike letters, base64, hex, percent encoding, ROT13 and reversed text.
- **In the prompt** it wraps untrusted text in a marker generated per request and tells the model that everything inside is data. A copy of the marker planted inside a document is stripped first.
- **On the way out** `checkOutput` blocks a reply that leaks a canary or repeats a long run of your system prompt. It also removes links to hosts you didn't allow and redacts the common credential formats, so show the user the result's `getText()` and never the raw reply.

For the cases a phrase list can't catch you can add a second, small model as a judge:

```java {class="cn1-no-try"}
PromptGuard guard = PromptGuard.defaults()
        .addRule(GuardRules.classifier(judge));
```

It skips short texts, caches recent verdicts, and if the judge is down the built in rules still run.

No filter catches every injection, and anyone who tells you theirs does is selling something. The guard buys you time and visibility. The real defense is deciding what the model is allowed to do, and keeping anything destructive behind a confirmation from the user.

## That's the week

Python on Friday, a phone that runs your project in seconds, a cloud that left Spring Boot, beta testers, 3D, support chat, and today's tools for making agents do better work. It's a lot for one week, and most of it comes from a single idea: we take on more of the job, so you and your agent have less to get right by hand.

Merry Christmas to those celebrating, and a good break to everyone. We'll be back after the holidays.
