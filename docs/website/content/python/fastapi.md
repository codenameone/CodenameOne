---
title: "FastAPI on Codename One"
description: "Build a FastAPI application, with its middleware, WebSockets and OpenAPI, into one native server executable."
track: "python"
---

A FastAPI application builds into a single native server executable.
`uvicorn.run(app)` is lowered onto the Codename One backend's HTTP server, so
the same file runs under CPython and uvicorn while you develop it.

## Create a server

```bash
pip install codenameone
cn1 new chat --kind server
cd chat
```

Replace `src/main.py` with a FastAPI application:

```python
from fastapi import FastAPI, WebSocket
import uvicorn

app = FastAPI(title="chat")
messages = []


@app.post("/messages", status_code=201)
def post_message(body: dict):
    messages.append(body.get("text", ""))
    return {"count": len(messages)}


@app.get("/messages")
def list_messages():
    return {"messages": messages}


@app.websocket("/ws/echo")
async def echo(ws: WebSocket):
    await ws.accept()
    while True:
        text = await ws.receive_text()
        await ws.send_text("echo: " + text)


if __name__ == "__main__":
    uvicorn.run(app, host="0.0.0.0", port=8080)
```

Then `cn1 run` serves it on port 8080 and `cn1 build` makes the executable.

## What works

- Path, query, body and header parameters, dependencies, `response_model` and
  OpenAPI generation.
- Middleware as in Starlette: `@app.middleware("http")`, `BaseHTTPMiddleware`
  subclasses, `CORSMiddleware`, `GZipMiddleware`, `TrustedHostMiddleware` and
  pure ASGI middleware.
- WebSocket endpoints on a real asyncio event loop, so a handler can await
  `asyncio.sleep`, tasks and queues while its socket is open; denying a
  connection answers with the status the endpoint or middleware chose.
- Streamed responses, sent chunk by chunk as the generator yields, and
  background tasks.
- SQLAlchemy over SQLite, PostgreSQL, MySQL and MariaDB.

The requests are parsed and the responses written in native code, outside the
global interpreter lock, and your handlers run as compiled code from the first
request, with no JIT to warm up. The measurements in the guide were taken with
Flask; see [Flask on Codename One](/python/flask/).

## Next

- [Python backends](/python/developer-guide/python-interop/#python-backends) in the developer guide
- [Getting started with Python](/python/getting-started/)
