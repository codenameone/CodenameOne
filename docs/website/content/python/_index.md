---
title: "Codename One for Python"
description: "Build native iOS, Android, desktop, web and server software from one Python project. pip install codenameone, write Python, ship native binaries with no interpreter inside."
track: "python"
---

Codename One compiles Python ahead of time into native software: iOS and
Android apps, macOS, Windows and Linux executables, web apps, servers and
command-line tools. Nothing interprets Python at run time, and there's no
Java, Maven or Gradle to learn.

```bash
pip install codenameone
cn1 new hello
cd hello
cn1 run
```

A project is an ordinary `pyproject.toml` with your modules in `src`.
Dependencies come from PyPI, and the user interface is Codename One's, called
from Python:

```python
from java.com.codename1.ui import Form, Button, Dialog
from java.com.codename1.ui.layouts import BoxLayout

form = Form("Hello", BoxLayout.y())
button = Button("Say hello")
button.addActionListener(lambda e: Dialog.show("Hello", "Hi from Python", "OK", None))
form.add(button)
form.show()
```

## Where to go next

- [Getting started](/python/getting-started/): install `cn1`, create a project, run it and build it for a device.
- [Developer guide](/python/developer-guide/), also as a [PDF](/files/developer-guide-python.pdf).
- [API reference](/python/api/): every Codename One class with Python signatures, plus the bundled Python packages.
- [Demos](/python/demos/): each one starts with `cn1 new --template <name>`.
