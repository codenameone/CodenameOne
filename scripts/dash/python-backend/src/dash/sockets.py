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
"""The socket connection every live feature shares.

A socket is served by FastAPI (``server.py``) and its handler is ``async``,
but the services send from other threads (an HTTP route raising a flag, a
ticker). So a connection is a queue on its own event loop, drained in order
by one writer task: ``send_text`` and ``close`` are safe from any thread.
"""
import asyncio


class Connection:
    """``WebSocketSession``, as the services see it."""

    def __init__(self, loop):
        self.loop = loop
        self.queue = asyncio.Queue()
        self.open = True
        self.attachment = None

    def is_open(self):
        return self.open

    def send_text(self, text):
        self.loop.call_soon_threadsafe(self.queue.put_nowait, text)

    def close(self, code, reason):
        self.open = False
        self.loop.call_soon_threadsafe(self.queue.put_nowait, (code, reason))

    def finish(self):
        """Nothing more is queued; the writer ends after what is."""
        self.open = False
        self.loop.call_soon_threadsafe(self.queue.put_nowait, None)
