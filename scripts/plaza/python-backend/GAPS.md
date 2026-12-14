# Transpiler / runtime gaps found by the Plaza server

## A dict with an empty-string key cannot be looked up

Found building the server with `scripts/python-backend/build.sh` (native and
`--jvm` alike). `plaza/feed/demo_content.py` seeds the demo content with
`REPLIES[""]` (the fallback replies for a post with no tag), and the server
dies at start-up. The same code passes under CPython on SQLite, PostgreSQL
and MySQL.

Minimal repro (`src/main.py` of an app built with `build.sh --jvm`):

```python
from flask import Flask

REPLIES = {
    "": ["a", "b"],
    "baking": ["c"],
}

app = Flask(__name__)

if __name__ == "__main__":
    tag = ""
    print("in:", tag in REPLIES)
    print("get:", REPLIES.get(""))
    print("item:", REPLIES[""])
    app.run(port=18199)
```

CPython prints `in: True`, `get: ['a', 'b']`, `item: ['a', 'b']`. The built
server prints:

```
in: False
get: None
Traceback (most recent call last):
  File "main.py", line 14
KeyError: ''
```

The Plaza server's own trace (full):

```
Traceback (most recent call last):
  File "main.py", line 33
  File "server.py", line 34
  File "server.py", line 38
  File "app.py", line 41
  File "app.py", line 59
  File "app.py", line 88
  File "demo_content.py", line 34
  File "demo_content.py", line 45
  File "demo_content.py", line 130
KeyError: ''
```

Not worked around: `maven/python-transpiler` and `maven/python-runtime`
are where it belongs. Until it is fixed the Python server cannot start with
the test profile, so the Python edition's e2e against it has not run.
