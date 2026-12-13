# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""The server as it is served: a FastAPI application with the table socket
on ``/ws/table`` and the Flask application (``tells.app``, every HTTP route)
mounted under it.

Flask has no websockets; mounting it in a FastAPI application that has them
is the usual way to add them to a Flask server, and keeps every HTTP route
exactly as Flask serves it.
"""
from a2wsgi import WSGIMiddleware
from fastapi import FastAPI, WebSocket

from tells.app import create_app
from tells.table import royale_director, table_endpoint

_server = [None]


def create_server():
    """The application, built once per process, with the director's ticker
    running."""
    if _server[0] is not None:
        return _server[0]
    flask_app = create_app()
    server = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)

    @server.websocket("/ws/table")
    async def table(websocket: WebSocket):
        await table_endpoint.table_socket(websocket)

    server.mount("/", WSGIMiddleware(flask_app))
    royale_director.start_ticker()
    _server[0] = server
    return server
