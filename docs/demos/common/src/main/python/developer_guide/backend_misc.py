# Developer guide, Python backend chapters. Transpiled and compiled with the
# demos so the guide's code cannot drift from what builds.

# tag::python-backend-java[]
from java.com.codename1.security import Base32, Otp

secret = bytes(20)
code = str(Otp.totp(secret, 59000, 30, 6, "SHA1"))
text = str(Base32.encode(secret))
# end::python-backend-java[]


# tag::python-backend-chores[]
import time

_chores = []


def every(millis, chore):
    """Runs chore() at most once per millis, checked before a request."""
    _chores.append([millis, chore, time.time() * 1000])


def run_due():
    now = time.time() * 1000
    for entry in _chores:
        if now - entry[2] >= entry[0]:
            entry[2] = now
            entry[1]()
# end::python-backend-chores[]


# tag::python-backend-ticker[]
import threading


def start_ticker(period, tick):
    """A daemon thread that calls tick() every period seconds."""
    def loop():
        while True:
            time.sleep(period)
            tick()
    thread = threading.Thread(target=loop, name="ticker", daemon=True)
    thread.start()
    return thread
# end::python-backend-ticker[]


# tag::python-backend-limit[]
from flask import Flask, Response, request

guarded = Flask(__name__)
_windows = {}


def allow(key, count, seconds):
    now = time.time()
    start, used = _windows.get(key, (0.0, 0))
    if now - start >= seconds:
        start, used = now, 0
    if used >= count:
        return False
    _windows[key] = (start, used + 1)
    return True


@guarded.before_request
def rate_limit():
    if not allow(request.remote_addr, 60, 60):
        return Response("Too many requests; try again later", status=429, content_type="text/plain")
# end::python-backend-limit[]


# tag::python-backend-headers[]
@guarded.after_request
def hardened(response):
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    if request.path.startswith("/api"):
        response.headers["Content-Security-Policy"] = "default-src 'none'; frame-ancestors 'none'"
    return response
# end::python-backend-headers[]


# tag::python-backend-test[]
def test_unknown_path():
    client = guarded.test_client()
    response = client.get("/missing")
    assert response.status_code == 404
# end::python-backend-test[]
