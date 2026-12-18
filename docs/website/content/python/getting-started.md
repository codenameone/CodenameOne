---
title: "Getting Started with Python"
description: "Install the cn1 command from PyPI, create a Codename One Python project, run it in the simulator and build it for iOS, Android, desktop and the web."
track: "python"
---

You need Python 3.9 or newer, nothing else.

```bash
pip install codenameone
```

Use a virtual environment, `pipx`, or `uv tool install codenameone`. The
first build downloads a JDK and Gradle into `~/.codenameone/python`, checking
each against its vendor's checksum. Nothing is installed system-wide, and
`cn1 doctor` shows what `cn1` uses.

## Create and run a project

```bash
cn1 new hello
cd hello
cn1 run
```

`cn1 run` opens the simulator and reloads `css/theme.css` as you save it.
`cn1 new --kind server` creates a Flask project and `cn1 new --kind cli` an
`argparse` one. `cn1 new --template <demo>` starts from a complete app with its
server, any of the [demos](/python/demos/); `cn1 new --list-templates` names them.

## Build for a device

```bash
cn1 build android
cn1 build ios
cn1 build javascript
```

Cloud builds need a free account; desktop, server and command-line targets
also build locally. The [developer guide](/python/developer-guide/) covers the
project layout, `pyproject.toml` settings, packages from PyPI, calling Java
and every Codename One API.
