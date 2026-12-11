---
title: "Photo and Video Editing Your Users Can Describe in Words"
slug: agentic-photo-and-video-editing
url: /blog/agentic-photo-and-video-editing/
date: '2026-12-16'
author: Shai Almog
description: "com.codename1.ai.edit turns a request like \"crop to a square and make it moodier\" into edits on a layered document, through a ready-made editor component with one undo history for hand and AI edits. It's portable Java, so it runs on phones, desktops and the web, with a cloud model or one on the device, and it edits video too."
feed_html: "<img src=\"https://www.codenameone.com/blog/agentic-photo-and-video-editing.jpg\" alt=\"Photo and video editing described in words\" /> A drop-in photo and video editor with adjustments, filters, text and a prompt bar, driven by any model, on every platform Codename One runs on."
series: ["release-2026-12-11"]
---

![Photo and video editing described in words](/blog/agentic-photo-and-video-editing.jpg)

Your users take photos inside your app. A listing in a marketplace, a profile picture, a receipt, a post in a social feed, a before and after in a renovation app. And every one of those photos is a little worse than it could be: crooked, dark, cluttered, with a background nobody wanted.

Adding an editor used to mean licensing an SDK per platform, wiring its native views into your UI, and accepting whatever it looked like. Adding AI on top meant a different SDK again, usually iOS and Android only.

Now your users type "crop to a square, make it moodier and add the caption Friday," and it happens, on a phone, a desktop or in a browser.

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

There are 25 operations: crop, rotate, resize, flip, transform, opacity, layer order, adjustments, 11 filters, effects, text, shapes, background removal, image generation and four for video. Cloud models receive them as tools. On-device models usually don't support tools, so they receive the operations as a simple script format and answer with a script, and any line that fails goes back to the model once for a correction. `EditAgent` picks the mode from the client, so the same code works with any model:

```java {class="cn1-no-try"}
EditAgent.create(LlmClient.anthropic(apiKey))
        .edit(session, "Crop to a square, make it moodier and add the caption 'Friday'")
        .ready(result -> Log.p(result.getText()));
```

Swap `LlmClient.anthropic(apiKey)` for `LlmClient.openai(...)`, `LlmClient.gemini(...)`, `LlmClient.system()` for the operating system's own model, or `LlmClient.local(path)` for a model you download. With an on-device model the photo never leaves the phone, which matters a lot when the photo is a passport, a medical document or a child.

Because the model only picks from a list, it can't do anything you didn't allow. Add your own operations with `addOperation`, a brand frame or a watermark, and the model can use those too.

## Scripts, for when you don't need a model

The script format the on-device models use is also yours. A preset filter, a batch job or a one-tap "make it pop" button is a few lines:

```java {class="cn1-no-try"}
session.runScript("adjust contrast=0.2 vibrance=0.3\n"
        + "add_text text=\"Golden hour\" x=24 y=24 size=36 color=#ffffff shadow\n"
        + "filter name=warm");
```

It runs as one undo step, and a failing line is reported while the rest still run.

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
        .width(1280).height(720).frameRate(30));
```

`VideoExporter` renders the document frame by frame with every layer and effect on top of the clips, and mixes the clips' audio. When a document holds video, the editor shows a scrubber, and the model can trim, split, move and set the volume of clips like any other operation. "Cut the first second and put the title over the intro" works.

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

## Try it

The [Agentic Photo and Video Editing chapter](/developer-guide/#agentic-media-editing) of the developer guide covers every operation and argument. Drop a `MediaEditor` on the screen where your users pick a photo, and watch how many of them start typing. Tomorrow: {{< post-link path="/blog/build-linux-servers-on-a-mac" text="building your Linux server on a Mac" >}}.
