---
title: "Flask on Codename One"
description: "Build a Flask application into one native server executable: about 2.7 times CPython's throughput behind gunicorn, in 30% of its memory."
track: "python"
---

A Flask application builds into a single native server executable, with no
interpreter and no JVM on the machine that runs it. The same file still runs
under CPython while you develop it.

## Create a server

```bash
pip install codenameone
cn1 new my-server --kind server
cd my-server
cn1 run      # serve it on http://localhost:8080
cn1 build    # build the native server executable
```

The project is a `pyproject.toml` and a `src/main.py`. The server starts the
way a Flask application always does:

```python
from flask import Flask, jsonify

app = Flask(__name__)


@app.get("/fib/<int:n>")
def fib(n):
    a, b = 0, 1
    for _ in range(n):
        a, b = b, a + b
    return jsonify({"n": n, "fib": str(a)})


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
```

`app.run()` is lowered onto the Codename One backend's HTTP server, so nothing
in the file names Codename One.

## What works

Routing, converters, JSON bodies, `abort`, error handlers and the default error
pages; sessions and `flash`; Jinja templates with `extends`, `block`,
`include`, macros, `call`, `import`, filter blocks, loops, conditions and the
common filters, with autoescaping; multipart uploads and streamed responses.
Session cookies use Flask's own `itsdangerous` format, so a server built here
and one running under CPython read each other's sessions when they share a
secret key.

SQLAlchemy's Core and ORM run over SQLite and, on a server, over the
PostgreSQL, MySQL and MariaDB drivers the backend ships. The engine URL picks
the database, as it does under CPython.

## Measured against CPython and PyPy

A small Flask to-do API (the `flask-todo` sample in the repository), under thirty seconds of load, served by `gunicorn -w 8` on
CPython and PyPy and by the native executable:

| | Requests per second | Memory after load (MB) |
|---|---|---|
| CPython 3.14, gunicorn 8 workers | 9,337 | 254.2 |
| PyPy 3.11, gunicorn 8 workers | 9,324 | 653.2 |
| Codename One, 128 MB budget | 25,619 | 76.4 |

That's about 2.7 times the throughput in 30% of CPython's memory. The deployed
size is one 35.0 MB executable, against 82.2 MB for CPython with Flask and its
dependencies. The method, the unfair numbers that came first and why they were
wrong are in the guide's [Flask comparison](/python/developer-guide/python-interop/#_a_flask_server).

Where to stay on CPython: code that builds source text and runs it with
`exec`, and packages whose C code is the bulk of the package, such as `scipy`
or `torch`.

## Next

- [Python backends](/python/developer-guide/python-interop/#python-backends) in the developer guide
- [FastAPI on Codename One](/python/fastapi/)
- [Getting started with Python](/python/getting-started/)
