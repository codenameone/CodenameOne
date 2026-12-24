---
title: "Python Demos"
description: "The Codename One full-stack templates, written in Python: eleven apps, each with a Python server, to run in the simulator and build for iOS, Android, desktop and the web."
track: "python"
---

The Codename One templates, written in Python: each is full-stack, a Python app and a Flask server, under FastAPI where it has live sockets.
The rules both halves run (a game's simulation, a ledger's invariants) stay in the template's shared Java module,
so the contract between the two is checked by the compiler. Create any of them from the
[Initializr](/initializr/) (choose Python as the language, then a complete app) or from a terminal:

```bash
cn1 new --list-templates
cn1 new mygame --template ledge
```

Each project is a pip project holding an app and its server, started separately: the app's `pyproject.toml`
and sources at the top, the Python server in `server/` with a `pyproject.toml` of its own, and the shared Java
module in `shared/`, which `cn1` compiles into both. Start the server with `cn1 run` in `server/`, then the app
with `cn1 run` in the project directory from a second terminal.

A project made with an older release is a Maven project instead. There `./run.sh` runs the app against the
template's Java server, which `./run-server.sh` starts, and the Python server in `python-backend` is built and
run from a checkout of the Codename One repository, as each template's Python implementor's guide describes
([Plaza's](/python/developer-guide/plaza-implementors-guide/#_running_the_python_edition), for one).
[Testing a Python server](/python/developer-guide/python-backend-testing/) explains the test setup, and
[the Python getting-started guide](/python/getting-started/) covers `cn1 run` and `cn1 build` for each target.

## Ledge: a full-stack platformer {#ledge}

A platform game with accounts, leaderboards, a shop and an admin console, a level editor and replay-verified scores. The app and its server are Python; the deterministic rules both run are the shared Java module.

*Full-stack: Python app + Flask server.*

![Ledge's Python edition running its first level](/python/img/ledge-python-level.png)

[The Java edition of Ledge](/developer-guide/ledge-implementors-guide/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/ledge/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/ledge/python-backend)

## Skirmish: multiplayer strategy {#skirmish}

Online battles, replays and progression. The app and its server are Python, with the card rules in the shared Java module and a moderation console.

*Full-stack: Python app + Flask/FastAPI server.*

![Skirmish live battle screen, from the Java edition](/developer-guide/img/skirmish-battle.png)

[The Java edition of Skirmish](/skirmish/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/skirmish/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/skirmish/python-backend)

## Dash: endless runner game {#dash}

A 3D runner with voice-chat races, real-map city runs and server-verified leaderboards, the app and its server in Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Dash multiplayer city run with voice chat, from the Java edition](/developer-guide/img/dash-party-chat.png)

[The Java edition of Dash](/dash/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/dash/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/dash/python-backend)

## Papercut: twin-stick arena shooter {#papercut}

A cut-paper arena shooter on a notebook page with honest leaderboards, a daily sheet, a shop and an admin console, the app and its server in Python.

*Full-stack: Python app + Flask server.*

![Papercut arena, from the Java edition](/developer-guide/img/papercut-arena.png)

[The Java edition of Papercut](/papercut/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/papercut/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/papercut/python-backend)

## Tells: poker battle royale {#tells}

A Texas Hold’em game with a 3D table, camera-based poker-face trainer, accounts, the wallet and private tables, the app and its server in Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Tells Texas Hold'em table with six players, from the Java edition](/developer-guide/img/tells-table.png)

[The Java edition of Tells](/developer-guide/tells-implementors-guide/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/tells/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/tells/python-backend)

## Parley: private messaging {#parley}

Chats, groups, voice and video calls and an administration console, the app and its server in Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Parley conversations screen, from the Java edition](/developer-guide/img/parley-chats.png)

[The Java edition of Parley](/parley/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/parley/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/parley/python-backend)

## Bastion: virtual banking {#bastion}

Customer accounts, transfers and a staff console over a double-entry ledger, the app and its server in Python. Money and markets are simulated.

*Full-stack: Python app + Flask server.*

![Bastion account balances and dashboard, from the Java edition](/developer-guide/img/bastion-dashboard.png)

[The Java edition of Bastion](/bastion/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/bastion/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/bastion/python-backend)

## Slate: appointment booking {#slate}

Client, provider and owner apps with scheduling, deposits, waitlists and calendars synced both ways, the app and its server in Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Slate booking time slots, from the Java edition](/developer-guide/img/slate-book-slots.png)

[The Java edition of Slate](/slate/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/slate/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/slate/python-backend)

## Fieldline: field service and inspections {#fieldline}

Technician and dispatch apps whose scheduling engine plans the crew around skills, hours, time off and travel. The app and its server are Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Fieldline technician route for today, from the Java edition](/developer-guide/img/fieldline-today.png)

[The Java edition of Fieldline](/fieldline/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/fieldline/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/fieldline/python-backend)

## Lingo: language learning {#lingo}

An AI language tutor with pronunciation scoring, community courses, live classes and verifiable PDF certificates, the app and its server in Python.

*Full-stack: Python app + Flask/FastAPI server.*

![Lingo learner home with the streak, daily goal and next course, from the Java edition](/developer-guide/img/lingo-today.png)

[The Java edition of Lingo](/developer-guide/lingo-users-guide/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/lingo/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/lingo/python-backend)

## Plaza: social network {#plaza}

A social network an admin configures as a microblog, friends feed, pin board or forum. The app is Python, and so is its server: Flask, with the live socket on FastAPI.

*Full-stack: Python app + Flask/FastAPI server.*

![Plaza microblog feed with a level bar, a live notice and a photo post, from the Java edition](/developer-guide/img/plaza-feed-latest.png)

[The Java edition of Plaza](/developer-guide/plaza-users-guide/) · [Python sources](https://github.com/codenameone/CodenameOne/tree/master/scripts/plaza/python) · [Python server](https://github.com/codenameone/CodenameOne/tree/master/scripts/plaza/python-backend)
