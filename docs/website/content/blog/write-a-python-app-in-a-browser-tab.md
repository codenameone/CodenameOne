---
title: "Write a Python App in a Browser Tab"
slug: write-a-python-app-in-a-browser-tab
url: /blog/write-a-python-app-in-a-browser-tab/
date: '2027-01-06'
author: Shai Almog
description: "The Codename One Playground now runs Python. Type on the left and see a phone app on the right, with completion, errors on the right line, sharing by link and a real project to download. Nothing to install, and nothing is sent to a server."
feed_html: "<img src=\"https://www.codenameone.com/blog/write-a-python-app-in-a-browser-tab.jpg\" alt=\"Python apps in a browser tab\" /> Write a mobile app in Python without installing anything, share it as a link, and download the project."
series: ["release-2027-01-01"]
---

![Python apps in a browser tab](/blog/write-a-python-app-in-a-browser-tab.jpg)

You know Python. You've never made a phone app, because you looked into it once and the tutorial began with installing Android Studio, a JDK, an SDK, an NDK and a virtual environment. By page four you were reading about signing keys.

Try this one: **[open the Playground](/playground/?lang=python)**. That's the whole setup.

![A Python bill splitting app in the Playground, with its code on the left and the running app on the right](/blog/media-0101/playground-python.png)

Python on the left, a running phone app on the right. Change a line and the phone changes. Switch to a tablet, turn it sideways, or look at it as a desktop app.

## Split a bill

Here's the app in that picture. All of it:

```python
from java.com.codename1.ui import Button, Container, Form, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout, GridLayout

form = Form("Split the bill", BoxLayout.y())
bill = TextField("86.50", "Bill")
people = 4
total = Label("")
each = Label("")


def show(percent):
    amount = float(bill.getText() or 0) * (1 + percent / 100)
    total.setText(f"With {percent}%: ${amount:.2f}")
    each.setText(f"Each of {people} pays ${amount / people:.2f}")
    form.revalidate()


row = Container(GridLayout(1, 3))
for percent in (10, 15, 20):
    button = Button(f"{percent}%")
    button.setUIID("RaisedButton")
    button.addActionListener(lambda e, p=percent: show(p))
    row.add(button)

form.addAll(Label("Bill"), bill, row, total, each)
show(15)
form.show()
```

**[Open it in the Playground](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEudWkgaW1wb3J0IEJ1dHRvbiwgQ29udGFpbmVyLCBGb3JtLCBMYWJlbCwgVGV4dEZpZWxkCmZyb20gamF2YS5jb20uY29kZW5hbWUxLnVpLmxheW91dHMgaW1wb3J0IEJveExheW91dCwgR3JpZExheW91dAoKZm9ybSA9IEZvcm0oIlNwbGl0IHRoZSBiaWxsIiwgQm94TGF5b3V0LnkoKSkKYmlsbCA9IFRleHRGaWVsZCgiODYuNTAiLCAiQmlsbCIpCnBlb3BsZSA9IDQKdG90YWwgPSBMYWJlbCgiIikKZWFjaCA9IExhYmVsKCIiKQoKCmRlZiBzaG93KHBlcmNlbnQpOgogICAgYW1vdW50ID0gZmxvYXQoYmlsbC5nZXRUZXh0KCkgb3IgMCkgKiAoMSArIHBlcmNlbnQgLyAxMDApCiAgICB0b3RhbC5zZXRUZXh0KGYiV2l0aCB7cGVyY2VudH0lOiAke2Ftb3VudDouMmZ9IikKICAgIGVhY2guc2V0VGV4dChmIkVhY2ggb2Yge3Blb3BsZX0gcGF5cyAke2Ftb3VudCAvIHBlb3BsZTouMmZ9IikKICAgIGZvcm0ucmV2YWxpZGF0ZSgpCgoKcm93ID0gQ29udGFpbmVyKEdyaWRMYXlvdXQoMSwgMykpCmZvciBwZXJjZW50IGluICgxMCwgMTUsIDIwKToKICAgIGJ1dHRvbiA9IEJ1dHRvbihmIntwZXJjZW50fSUiKQogICAgYnV0dG9uLnNldFVJSUQoIlJhaXNlZEJ1dHRvbiIpCiAgICBidXR0b24uYWRkQWN0aW9uTGlzdGVuZXIobGFtYmRhIGUsIHA9cGVyY2VudDogc2hvdyhwKSkKICAgIHJvdy5hZGQoYnV0dG9uKQoKZm9ybS5hZGRBbGwoTGFiZWwoIkJpbGwiKSwgYmlsbCwgcm93LCB0b3RhbCwgZWFjaCkKc2hvdygxNSkKZm9ybS5zaG93KCkK)** and make it yours. Add a field for the number of people. Round up, because nobody has 87 cents. It takes five minutes, and at the end you've written a mobile app.

If you've used Python before, nothing in this code needs explaining. Functions, f-strings, a lambda, a loop. The widgets come from `java.com.codename1`, which is the same API that Java apps use, so the whole framework is available to you.

## When you get it wrong

I misspelled `float`. This is what came back:

![The Playground reporting Line 12: Runtime error: NameError: name 'flot' is not defined](/blog/media-0101/playground-python-error.png)

It's the line in your Python file and Python's own wording. The editor marks the line too. Completion knows the framework, so you can type a dot and look around when you don't remember a name.

There are samples to start from: menus, forms, tabs, REST requests, JSON, bouncing balls. Open one, change it, and see what breaks.

## How is this running in my browser?

There's no Python server behind this page. Your code is compiled and runs on your own computer. The tools that build a Python app for the App Store run inside the tab:

{{< mermaid >}}
flowchart LR
    A[Your Python] --> B[Transpiler]
    B --> C[Java compiler]
    C --> D[JavaScript]
    D --> E[App in the preview]
    A -->|Download| F[Project on your computer]
    F --> G[Native app for the stores]
{{< /mermaid >}}

It's the same transpiler your real build uses. That's why this is more than a toy: what you write here is what you'd write in a project.

## Send it to somebody

Press **Share** and the program goes into the link itself. Send it to a friend and they open your app, with the code next to it. That makes it a great way to ask a question, answer one, or teach a class where nobody can install anything on the school's laptops.

Press **Download** and you get a project that you can run, debug, and build.

All of this works in Java as well, and the Java snippets in our [developer guide](/developer-guide/) run on the page when you press *Try it*. We also gave the Playground and the [Skin Designer](/skindesigner/) the new look that the Initializr got last week.

## Now put it on your phone

A preview is nice. Holding your own app is better, and you don't need an Apple developer account for it.

**[Join the Codename One Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)**. Instant is an iPhone and iPad app with a Python and Java editor in it. Paste the program from this post, press *Run*, and split the next lunch with it. When you prefer your own editor, a Maven project with Java or Python in it goes over Wi-Fi:

```bash
mvn compile cn1:push -Dcn1.push.lan
```

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:560px">
<figure style="margin:0"><img src="/blog/media-1225/device-runtime-ide-phone.png" alt="The Instant editor on a phone" loading="lazy" style="width:100%;height:auto" /><figcaption>The editor on the phone.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1225/device-runtime-pushed.png" alt="A project sent from a computer running on the phone" loading="lazy" style="width:100%;height:auto" /><figcaption>A project sent from a computer.</figcaption></figure>
</div>
{{< /guide-block >}}

It's free and we update it nearly every week. {{< post-link path="/blog/python-on-your-iphone-kotlin-on-your-server" text="Last week's post" >}} shows how it works with Python.

## From a tab to the store

| Step | What you need |
|---|---|
| Try an idea | [The Playground](/playground/?lang=python) |
| Hold it in your hand | [The Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y) |
| Work on it properly | `pip install codenameone`, then [Getting Started with Python](/python/getting-started/) |
| Know what Apple will say | {{< post-link path="/blog/find-out-why-apple-will-reject-you" text="The App Advisor" >}} |
| Hand it out | {{< post-link path="/blog/one-link-for-every-platform" text="One link for every platform" >}} |

When you build for a store, your Python is compiled to native code. There's no interpreter in the app.

You have a script somewhere that only you can run, because it needs a terminal. Give it two buttons and send me the link in the comments. I want to see what you made.

Tomorrow: {{< post-link path="/blog/someone-is-recording-your-traffic" text="Someone Is Recording Your Traffic to Read It Later" >}}.
