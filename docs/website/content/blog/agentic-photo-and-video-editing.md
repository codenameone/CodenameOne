---
title: "Photo and Video Editing Your Users Can Describe in Words"
slug: agentic-photo-and-video-editing
url: /blog/agentic-photo-and-video-editing/
date: '2026-12-16'
author: Shai Almog
description: "com.codename1.ai.edit turns a request like \"crop to a square and make it moodier\" into edits on a layered document, through a ready-made editor component with one undo history for hand and AI edits. It's portable Java, so it runs on phones, desktops and the web, with a cloud model or one on the device, and it edits video too. Plus Tells, a 3D poker battle royale that reads your poker face through the front camera."
feed_html: "<img src=\"https://www.codenameone.com/blog/agentic-photo-and-video-editing.jpg\" alt=\"Photo and video editing described in words\" /> A drop-in photo and video editor with adjustments, filters, text and a prompt bar, driven by any model, on every platform Codename One runs on."
series: ["release-2026-12-11"]
---

![Photo and video editing described in words](/blog/agentic-photo-and-video-editing.jpg)

Your users take photos inside your app. A listing in a marketplace, a profile picture, a receipt, a post in a social feed, a before and after in a renovation app. And every one of those photos is a little worse than it could be: crooked, dark, cluttered, with a background nobody wanted.

Adding an editor used to mean licensing an SDK per platform, wiring its native views into your UI, and accepting whatever it looked like. Adding AI on top meant a different SDK again, usually iOS and Android only.

Now your users type "crop to a square, make it moodier and add the caption Friday," and it happens, on a phone, a desktop or in a browser. And at the end, a game that points the camera the other way: Tells, a 3D poker battle royale that reads your face.

## A complete editor in five lines

`MediaEditor` is a component. Give it an `EditSession` and you have a canvas with undo and redo, plus panels for adjustments, filters, cropping, and text. Give it an `EditAgent` and it adds a prompt bar:

```java {class="cn1-no-try"}
EditSession session = EditSession.forImage(photo);
MediaEditor editor = new MediaEditor(session);
editor.setAgent(EditAgent.create(LlmClient.system()));
Form f = new Form("Edit", new BorderLayout());
f.add(BorderLayout.CENTER, editor);
f.show();
```

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,220px),1fr));gap:16px;margin:24px 0">
<img src="/blog/media-1211/media-editor.png" alt="The media editor with brightness, contrast, saturation and vibrance sliders, tabs and a Describe an edit prompt bar" loading="lazy" style="width:100%;height:auto" />
<img src="/blog/media-1211/media-editor-filters.png" alt="The filters panel with a Golden hour caption, a warm filter and a strip of filter previews" loading="lazy" style="width:100%;height:auto" />
</div>
{{< /guide-block >}}

The user can drag a slider, type a request, then drag another slider. Hand edits and AI edits go into the same history, and each request is a single undo step however many operations the model ran. So "undo" always undoes what the user thinks of as one thing.

The editor is also scriptable from your own UI. `editor.run("filter", "name", "noir")` runs an operation exactly as the panels do, and `editor.runPrompt("make it warmer")` sends text to the agent as if the user typed it. So a "Suggest" button or a voice command plugs straight into the same machinery.

## How a sentence becomes an edit

The model never touches pixels. It picks operations from a fixed list, and the session runs them on a layered document:

{{< mermaid >}}
flowchart LR
    U["Crop to a square,<br/>make it moodier"] --> A[EditAgent]
    A --> M{Model}
    M -->|cloud model| T[Operations as tools]
    M -->|on-device model| S[Operations as a script]
    T --> E[EditSession]
    S --> E
    E --> D[Layered document<br/>one undo step]
    D --> V[MediaEditor shows it]
{{< /mermaid >}}

There are 25 operations: crop, rotate, resize, flip, transform, opacity, layer order, adjustments, 11 filters, effects, text, shapes, background removal, image generation and four for video. Here's the list the model sees, with the description it reads: Cloud models receive them as tools. On-device models usually don't support tools, so they receive the operations as a simple script format and answer with a script, and any line that fails goes back to the model once for a correction. `EditAgent` picks the mode from the client, so the same code works with any model:

| Operation | What it does |
|---|---|
| `list_layers` | Lists the canvas and every layer with its id, kind and bounds |
| `crop` | Crops the canvas to a rectangle |
| `rotate_canvas` | Rotates the whole canvas by 90, 180 or 270 degrees |
| `resize_canvas` | Scales the whole canvas and its content to a new size |
| `transform` | Moves, scales or rotates a layer |
| `flip` | Mirrors a layer, or the whole canvas |
| `set_opacity`, `set_visible` | Fades or hides a layer |
| `reorder`, `duplicate`, `delete` | Manages the layer stack |
| `adjust` | Brightness, contrast, saturation, vibrance, lightness, hue, exposure, gamma and temperature |
| `filter` | One of none, mono, sepia, noir, warm, cool, vivid, fade, vintage, dramatic and invert |
| `add_effect`, `clear_effects` | Adds or removes layer effects |
| `add_text`, `set_text` | Adds or changes a text layer, with size, color, wrap width and a soft shadow |
| `add_shape` | Adds a rectangle or an ellipse |
| `remove_background` | Cuts the people out of an image layer |
| `generate_image` | Draws an image from a description and adds it as a layer |
| `trim_clip`, `split_clip`, `move_clip`, `clip_volume` | Edits the video timeline |
| `undo` | Undoes the last change |

Every adjustment amount runs from -1 to 1 with 0 meaning no change, except exposure in stops and hue in degrees. Setting one leaves the others alone, so "a bit brighter" doesn't wipe out the contrast the user dialed in a minute ago.

```java {class="cn1-no-try"}
EditAgent.create(LlmClient.anthropic(apiKey))
        .edit(session, "Crop to a square, make it moodier and add the caption 'Friday'")
        .ready(result -> Log.p(result.getText()));
```

Swap `LlmClient.anthropic(apiKey)` for `LlmClient.openai(...)`, `LlmClient.gemini(...)`, `LlmClient.system()` for the operating system's own model, or `LlmClient.local(path)` for a model you download. With an on-device model the photo never leaves the phone, which matters a lot when the photo is a passport, a medical document or a child.

The result tells you exactly what happened, which is what you want to log and what you want to show when a request half works:

```java {class="cn1-no-try"}
EditAgent agent = EditAgent.create(LlmClient.anthropic("YOUR_API_KEY"));
agent.edit(session, "Crop to a square, make it moodier and add the caption 'Friday'")
        .ready(r -> {
            Log.p(r.getText());                    // the model's summary
            Log.p(String.valueOf(r.getApplied())); // the operations that ran
            Log.p(String.valueOf(r.getErrors()));  // the ones that failed
        });
// Everything the agent did is one undo step: session.getModel().undo()
```

Because the model only picks from a list, it can't do anything you didn't allow. Add your own operations with `addOperation`, a brand frame or a watermark, and the model can use those too.

## Your own operations

This is where it gets interesting for a real product. An `EditOperation` has a name, a description the model reads, typed parameters and a handler. Here's a watermark built on top of the stock `add_text` operation, so it lands in the same undo group:

```java {class="cn1-no-try"}
EditOperation watermark = new EditOperation("watermark",
        "Stamps the shop's name in the bottom corner of the photo", (s, args) -> {
            Map<String, Object> text = new HashMap<>();
            text.put("text", "Corner Bakery");
            text.put("x", args.getNumber("x", 24));
            text.put("y", s.getDocument().getHeight() - 60);
            text.put("size", 28);
            text.put("color", args.getString("color", "#ffffff"));
            text.put("shadow", true);
            return s.execute("add_text", new EditArguments(text));
        })
        .param("x", EditOperation.NUMBER, "left edge, 24 by default", false)
        .param("color", EditOperation.STRING, "#RRGGBB, white by default", false);
session.addOperation(watermark);
```

From that moment the model sees `watermark` next to `crop` and `filter`. "Make it brighter and stamp it" calls both. Your scripts can call it, `toTools()` exposes it over MCP, and `removeOperation("generate_image")` takes away anything you'd rather the model didn't touch. The list of operations is the policy, and you own it.

From a script or a prompt the handler runs inside the session's undo group, and through `toTools()` it runs on the EDT. A direct `editor.run` or `session.execute` calls it on your own thread with no undo group, so call those from the EDT. The handler returns a short string for the model, such as the ID of the layer it created. `EditArguments` gives you typed getters with defaults, `requireString` and `requireNumber` for mandatory ones, and `getColor` for `#RRGGBB` values.

## Background removal and generated images

Two operations reach for models of their own. `remove_background` runs the on-device `SelfieSegmenter` over an image layer and keeps the people in it. No cloud call, no upload. In the desktop simulator that model is a stand-in that returns a centered ellipse rather than the person, so judge the cut-out on a device:

```java {class="cn1-no-try"}
String photo = editor.imageLayer().getId();
session.runScript("remove_background id=" + photo + " threshold=0.6\n"
        + "add_shape shape=rectangle x=0 y=0 width=480 height=320 color=#1d3557\n"
        + "reorder id=" + photo + " to=top")
        .ready(r -> Log.p("Errors: " + r.getErrors()));
```

The threshold, from 0 to 1, is how sure the segmentation model must be for a pixel to stay. On a platform without segmentation the operation fails with a clear message, and that message lands in `getErrors()` like any other.

Editing stays on the phone. With `LlmClient.system()` driving the agent, cropping, filters, text, layers and background removal never leave the device. `generate_image` is the one operation that paints pixels nobody took, so it goes to whatever `ImageGenerator` you give the session: `openai`, `openAiCompatible` or `replicate`. Leave the generator unset and the session stays fully on-device:

```java {class="cn1-no-try"}
session.setImageGenerator(ImageGenerator.openai("YOUR_API_KEY"));
editor.runPrompt("Put a hot air balloon in the sky on the left");
```

## Scripts, for when you don't need a model

The script format the on-device models use is also yours. A preset filter, a batch job or a one-tap "make it pop" button is a few lines:

```java {class="cn1-no-try"}
session.runScript("adjust contrast=0.2 vibrance=0.3\n"
        + "add_text text=\"Golden hour\" x=24 y=24 size=36 color=#ffffff shadow\n"
        + "filter name=warm");
```

It runs as one undo step, and a failing line is reported while the rest still run.

## Exporting the result

A photo edit ends as an image. `ArtRenderer.toImage` renders the whole document, every layer and effect, at whatever scale you ask for, and from there it's the usual `ImageIO`:

```java {class="cn1-no-try"}
String home = FileSystemStorage.getInstance().getAppHomePath();
Image out = ArtRenderer.toImage(session.getDocument(), 2);
try (OutputStream os = FileSystemStorage.getInstance().openOutputStream(home + "edited.png")) {
    ImageIO.getImageIO().save(out, os, ImageIO.FORMAT_PNG, 1);
}
```

The session itself is the document, so you can also keep it around and reopen the edit later with every layer still editable, rather than baking it into pixels.

## Video, on the same timeline

A video clip is a layer with its source file and timing. Open clips, trim them, put text over them and export:

```java {class="cn1-no-try"}
EditSession session = new EditSession(new ArtDocument(1280, 720));
RasterNode first = VideoClips.open(home + "a.mp4", 0);
session.getModel().add(first);
RasterNode second = VideoClips.open(home + "b.mp4", VideoClips.getEnd(first));
session.getModel().add(second);
session.runScript("trim_clip id=" + first.getId() + " in_ms=500\n"
        + "add_text text=\"Day one\" x=40 y=600 size=48 color=#ffffff shadow");
VideoExporter.export(session.getDocument(), new VideoWriterBuilder().path(home + "out.mp4")
        .width(1280).height(720).frameRate(30).hasAudio(true));
```

`VideoExporter` renders the document frame by frame with every layer and effect on top of the clips, and mixes the clips' audio when the builder has `hasAudio(true)`. When a document holds video, the editor shows a scrubber, and the model can trim, split, move and set the volume of clips like any other operation. "Cut the first second and put the title over the intro" works.

{{< mermaid >}}
flowchart LR
    A[a.mp4] --> C1[Clip layer<br/>start 0, in 500 ms]
    B[b.mp4] --> C2[Clip layer<br/>starts where the first ends]
    C1 --> D[ArtDocument, 1280 by 720]
    C2 --> D
    T[Text layer<br/>Day one] --> D
    D --> E[VideoExporter<br/>frame by frame]
    E --> F[out.mp4<br/>clips' audio mixed]
{{< /mermaid >}}

Exporting a minute of 720p takes a while on a phone, so `VideoExporter.export` has an overload that takes a `Progress` callback, called after each frame with the position written so far and the total duration. The call doesn't return until the file is done, so run it off the EDT and post the progress back to it:

```java {class="cn1-no-try"}
CN.startThread(() -> {
    try {
        VideoExporter.export(session.getDocument(),
                new VideoWriterBuilder().path(home + "out.mp4").width(1280).height(720).frameRate(30)
                        .hasAudio(true),
                (millis, duration) -> CN.callSerially(() -> bar.setProgress((int) (100 * millis / duration))));
    } catch (IOException err) {
        Log.e(err);
    }
}, "export").start();
```

`VideoClips` reads and changes a clip's timing directly when you'd rather not go through a script: `getIn`, `getOut`, `getStart`, `getEnd`, `setRange`, `setStart` and `setVolume`, plus `duration(doc)` for the whole timeline.

## Everywhere, really

This is the part I'm proudest of. Most AI editing features you've seen are iOS-only or Android-only, because they sit on a platform SDK. This one is portable Java on top of APIs Codename One already has everywhere: layered graphics documents, `LlmClient`, on-device segmentation for background removal, and video readers and writers. So the same editor runs in your iPhone app, your Android app, your Mac and Windows desktop builds and your web app, with the same operations and the same results.

## Let other agents in

Two more doors open from here. `EditSession.toTools()` turns the operations into MCP tools, so a desktop agent like Claude can edit what your app is showing:

```java {class="cn1-no-try"}
MCPServer server = new MCPServer();
for (Tool t : session.toTools()) {
    server.addTool(t);
}
```

And if you design with IMG.LY, `ImglyCoDesign` connects to a CoDesign MCP endpoint you host, under your IMG.LY license, lets any tool-capable model drive its design engine, and imports the result into a local session for further edits. It sits on `MCPHttpClient`, a client for any MCP server that speaks Streamable HTTP, which you can use for your own servers too.

```java {class="cn1-no-try"}
EditSession session = EditSession.forImage(photo);
ImglyCoDesign codesign = new ImglyCoDesign("https://design.example.com/mcp", "YOUR_TOKEN");
codesign.setMaxRounds(8);
Image before = codesign.getLastImage();
codesign.edit(LlmClient.anthropic("YOUR_API_KEY"), "An Instagram post for our summer sale, export a PNG")
        .ready(r -> {
            // The run can end without an image; import only one this request produced.
            Image made = codesign.getLastImage();
            if (made != null && made != before) {
                // Keep refining on the device, in the same session the local agent uses.
                codesign.importInto(session);
            }
        });
```

`setMaxRounds` caps how many requests one edit may send, and `getLastImage()` hands you the last preview or export CoDesign returned if you don't want a session at all.

{{< mermaid >}}
flowchart LR
    subgraph Inbound
      CD[Claude Desktop<br/>or any MCP client] -->|MCP| SV[MCPServer]
      SV -->|"session.toTools()"| ES[EditSession]
    end
    subgraph Outbound
      ES2[Your app] --> IC[ImglyCoDesign]
      IC -->|MCPHttpClient| IM[CoDesign MCP endpoint]
      IM -->|rendered image| ES
    end
{{< /mermaid >}}

## The camera as a game controller: Tells

The editor reads what's in a photo. Tells, a new game template, reads what's on your face, live, while you play poker.

Tells is Texas Hold'em for virtual coins in a 3D room, against nine original characters or with friends. Cards arc out of the dealer's hand and turn over, the chips are clay and stack, and Cigar Sal's cigar smokes. The coins are virtual and never cash out. Generate it from the Initializr as the "Card game" template.

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/tells-phone.jpg" style="width:100%;max-width:360px;height:auto;display:block;margin:16px auto" aria-label="Tells on a phone, a hand of battle royale in a 3D room"><source src="/blog/media-1211/tells-phone.mp4" type="video/mp4"><a href="/blog/media-1211/tells-phone.mp4">Download the Tells phone video</a>.</video>
{{< /guide-block >}}

### Five ways to play

| Mode | What happens |
|---|---|
| Cash game | You against five characters, each with a playing style and lines that react to the hand |
| Poker face trainer | The cash game with the front camera watching you |
| Daily table | One deal for everyone from a seed the server publishes each day |
| Royale | Twelve players over several tables, blinds that climb like a storm, tables that merge as players bust, and bots in the empty seats until one final table is left |
| Table with friends | A private table from a six letter code or an invitation, with voice, quick lines, and throwables |

![A cash game in the Back Room](/blog/media-1211/tells-table.png)

### The poker face trainer

This is where it meets the rest of this post. The trainer is a vision pipeline in three parts, and only one of them touches the camera:

{{< mermaid >}}
flowchart LR
    C[Front camera] --> F[CameraFaceFeed]
    F -->|FaceSample about ten a second| A[FaceTellAnalyzer]
    A -->|TellRead| B[Bot at the table]
    A --> G[Grade A+ to F]
{{< /mermaid >}}

- `CameraFaceFeed` runs face detection on the front camera's frames, about ten a second, and reduces each face to a `FaceSample`: how far the brows are raised, the mouth's shape, the eyes, the head's angle.
- `FaceTellAnalyzer` learns your resting face, then watches the second and a half after each moment that matters: looking at new cards and facing a bet. A face that moves the same way every time the cards are good becomes a `TellRead`.
- The grade, from A+ to F, is how little your face gave away.

The `TellRead` goes to the bots. A `Bot` estimates its equity by simulation, weighs it against the pot odds and its `Personality`, then shifts again by what your face leaked. Leak strength and you get fewer calls. Leak weakness and you get bluffed. The lesson is paid in chips.

![The poker face trainer at Grandma's Kitchen](/blog/media-1211/tells-trainer.png)

The trainer asks for consent before the camera opens, falls back to the plain cash game when there's no camera or you decline, and nothing from the camera leaves the phone. The analyzer is pure arithmetic with no camera and no UI, so its tests drive it with made-up faces through `FaceFeed`, the interface the camera implements.

### A 3D table on every screen

The table is a `GameView` from `com.codename1.gaming`. The felt and rail are meshes built in code, the chips are a cylinder mesh, and the smoke, the dust in the light, and the coin bursts are particle emitters. Tells ships no pictures at all: every card face, card back, chip, and seat token is painted at start-up and handed to the GPU as a texture. In a wide desktop window the table turns on its side and the menus become a panel in the room:

![A hand of Tells in a wide desktop window](/blog/media-1211/tells-desktop-table.png)

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/tells-desktop.jpg" style="width:100%;height:auto;display:block;margin:16px auto" aria-label="Tells on the desktop with a wide table"><source src="/blog/media-1211/tells-desktop.mp4" type="video/mp4"><a href="/blog/media-1211/tells-desktop.mp4">Download the Tells desktop video</a>.</video>
{{< /guide-block >}}

Online games are dealt by the server. `RoyaleDirector` runs the royale lobby, the private tables and the clock, `TableEndpoint` carries them over a WebSocket, and every phone gets the table with only its own hole cards in it. Voice is WebRTC between the phones, and the server relays the handshake without reading any of it.

### Making it yours

The cast lives in `play/Cast.java`, one line per character with a name, a playing style, and a color:

```java {class="cn1-no-try"}
new Character("Grandma Bluff", Personality.MANIAC, 0xff4b3a6b, false),
new Character("Lucky Lou", Personality.CALLING_STATION, 0xff1f4d3a, false),
new Character("The Accountant", Personality.ROCK, 0xff2c3442, false),
```

Venues are in `play/Venue.java`, cards in `Paint.face` and `Paint.back`, and the blinds, the starting stack, and the royale's storm are in the `shared` module, so the app and the server change together. Run it with:

```bash
CN1_PROFILE=dev backend/server.sh run
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
```

The [Tells chapter](/developer-guide/#tells-implementors-guide) of the developer guide covers the engine, the server, and the console.

## Try it

The [Agentic Photo and Video Editing chapter](/developer-guide/#agentic-media-editing) of the developer guide covers every operation and argument. Drop a `MediaEditor` on the screen where your users pick a photo, and watch how many of them start typing. Tomorrow: {{< post-link path="/blog/build-linux-servers-on-a-mac" text="building your Linux server on a Mac" >}}.
