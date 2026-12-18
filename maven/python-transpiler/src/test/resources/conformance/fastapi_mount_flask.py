# A Flask application mounted in a FastAPI one, which adds a websocket to it:
# FastAPI's own routes first, everything else served by Flask.
from a2wsgi import WSGIMiddleware
from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.testclient import TestClient
from flask import Flask, Response, jsonify, request

flask_app = Flask(__name__)


@flask_app.route("/api/echo", methods=["POST"])
def echo():
    return jsonify({"got": request.get_json(), "agent": request.headers.get("X-Agent")})


@flask_app.route("/api/items/<int:n>")
def item(n):
    if n > 9:
        return Response("too big", status=404, content_type="text/plain; charset=utf-8")
    return jsonify({"n": n, "q": request.args.get("q")})


app = FastAPI()


@app.get("/health")
def health():
    return {"ok": True}


@app.websocket("/ws")
async def ws(websocket: WebSocket):
    await websocket.accept()
    try:
        while True:
            text = await websocket.receive_text()
            await websocket.send_text("echo " + text)
    except WebSocketDisconnect:
        pass


app.mount("/", WSGIMiddleware(flask_app))

client = TestClient(app)
r = client.get("/health")
print(r.status_code, r.json())
r = client.post("/api/echo", json={"a": 1}, headers={"X-Agent": "tells"})
print(r.status_code, r.headers["content-type"], r.json())
r = client.get("/api/items/3?q=x")
print(r.status_code, r.json())
r = client.get("/api/items/12")
print(r.status_code, r.headers["content-type"], r.text)
r = client.get("/nowhere")
print(r.status_code)
with client.websocket_connect("/ws") as w:
    w.send_text("hi")
    print(w.receive_text())
