# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# Licensed under the GNU General Public License version 2 with the Classpath
# exception, as the rest of the Codename One Python runtime.
"""Clean-room subset of a2wsgi: a WSGI application inside an ASGI one.

``app.mount("/", WSGIMiddleware(flask_app))`` is how a FastAPI application
serves a Flask one beside its own routes -- typically to add websockets,
which Flask has not got, to a Flask server. Here a Flask application is
already a dispatch callable the platform server and FastAPI's ``mount``
call directly, so the wrapper hands its ``dispatch`` through; nothing goes
through WSGI's environ.
"""


class WSGIMiddleware:
    def __init__(self, app, workers=10, send_queue_size=10):
        if not hasattr(app, "dispatch"):
            raise TypeError("WSGIMiddleware needs a Flask application")
        self.app = app

    def dispatch(self, method, path, query, headers, body):
        return self.app.dispatch(method, path, query, headers, body)


__all__ = ["WSGIMiddleware"]
