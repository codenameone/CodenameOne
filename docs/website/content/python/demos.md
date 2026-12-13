---
title: "Python Demos"
description: "Codename One apps written in Python: start one with cn1 new --template, run it in the simulator and build it for iOS, Android, desktop and the web."
track: "python"
---

Each demo is a complete project. Create one, then run it:

```bash
cn1 new my-clock --template clock
cd my-clock
cn1 run
```

`cn1 new --help` lists every template the installed version offers.

## To-do list

![The to-do demo with three items, one ticked](/python/img/demo-todo.png)

```bash
cn1 new my-todo --template todo
```

A list of check boxes that remembers its items between runs. It shows
Python functions passed where the API takes a listener, and `Preferences`
for small amounts of data.

## Clock

![The clock demo drawing an analog clock face](/python/img/demo-clock.png)

```bash
cn1 new my-clock --template clock
```

An analog clock drawn by a Python class that extends `Component`. Its
`paint` and `calcPreferredSize` override the Java methods, so Codename One
lays it out and paints it like one of its own components.

## Sketch

![The sketch demo with two strokes drawn](/python/img/demo-sketch.png)

```bash
cn1 new my-sketch --template sketch
```

Draw with a finger or the mouse. The pointer listeners on the form are
Python functions, and the strokes are plain Python lists of tuples.

## Ledge: a full-stack game

Ledge is a platform game with accounts, leaderboards, a shop and an admin
console. Its Python edition keeps the server and the REST contract in Java
and writes the whole app in Python, so it is a Maven project rather than a
`cn1 new` one. The sources are in
[`scripts/ledge/python`](https://github.com/codenameone/CodenameOne/tree/master/scripts/ledge/python)
in the Codename One repository.
