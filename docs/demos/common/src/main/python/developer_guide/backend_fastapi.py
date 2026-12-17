# Developer guide, Python backend chapters. Transpiled and compiled with the
# demos so the guide's code cannot drift from what builds.

# tag::python-backend-fastapi-routes[]
from fastapi import FastAPI, Header, HTTPException

api = FastAPI(title="notes")
saved = []


@api.post("/notes", status_code=201)
def add_note(body: dict):
    saved.append(body.get("text", ""))
    return {"count": len(saved)}


@api.get("/notes/{index}")
def get_note(index: int, x_trace: str = Header(default="")):
    if index < 0 or index >= len(saved):
        raise HTTPException(status_code=404, detail="no such note")
    return {"text": saved[index], "trace": x_trace}
# end::python-backend-fastapi-routes[]


# tag::python-backend-fastapi-middleware[]
@api.middleware("http")
async def timing(request, call_next):
    response = await call_next(request)
    response.headers["x-handled-by"] = "timing"
    return response
# end::python-backend-fastapi-middleware[]


# tag::python-backend-websocket[]
import asyncio

from fastapi import WebSocket, WebSocketDisconnect


@api.websocket("/echo")
async def echo(websocket: WebSocket):
    await websocket.accept()
    while True:
        try:
            text = await websocket.receive_text()
        except WebSocketDisconnect:
            return
        await asyncio.sleep(0.01)
        await websocket.send_text("echo " + text)
# end::python-backend-websocket[]


# tag::python-backend-mount[]
from a2wsgi import WSGIMiddleware
from fastapi import FastAPI, WebSocket
from flask import Flask

flask_app = Flask(__name__)
server = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)


@server.websocket("/ws/table")
async def table(websocket: WebSocket):
    await websocket.accept()
    await websocket.send_text("hello")


server.mount("/", WSGIMiddleware(flask_app))
# end::python-backend-mount[]


# tag::python-backend-fastapi-run[]
if __name__ == "__main__":
    import uvicorn
    uvicorn.run(api, host="0.0.0.0", port=8080)
# end::python-backend-fastapi-run[]
