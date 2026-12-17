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
"""``CdnPurger``: what a CDN is told when a post or its media changes.
Cloudflare when ``plaza.cdn.cloudflare.zone`` and ``.token`` are both set,
otherwise one that only logs."""
import sys

from plaza import config, http_client

MAX_TAGS = 30


class LoggingCdnPurger:
    def __init__(self):
        self._last = []

    def purge(self, keys):
        self._last = list(keys)
        sys.stdout.write("cdn purge [" + ", ".join(keys) + "]\n")
        sys.stdout.flush()

    def last(self):
        return self._last


class CloudflareCdnPurger:
    def __init__(self, zone, token):
        self.zone = zone
        self.token = token

    def purge(self, keys):
        for start in range(0, len(keys), MAX_TAGS):
            batch = keys[start:start + MAX_TAGS]
            try:
                headers = ["Authorization: Bearer " + self.token, "Content-Type: application/json"]
                sent = http_client.request("POST", "https://api.cloudflare.com/client/v4/zones/" + self.zone
                                           + "/purge_cache", headers, body(batch).encode("utf-8"))
                if not sent.is_success():
                    sys.stderr.write("cdn purge: Cloudflare answered " + str(sent.status) + "\n")
            except Exception as failed:
                sys.stderr.write("cdn purge failed: " + str(failed) + "\n")


def body(keys):
    return '{"tags":[' + ",".join('"' + k + '"' for k in keys) + "]}"


_purger = []


def purger():
    if not _purger:
        zone = config.get("plaza.cdn.cloudflare.zone", "").strip()
        token = config.get("plaza.cdn.cloudflare.token", "").strip()
        if len(zone) > 0 and len(token) > 0:
            _purger.append(CloudflareCdnPurger(zone, token))
        else:
            if len(zone) > 0 or len(token) > 0:
                sys.stderr.write("cdn: set both plaza.cdn.cloudflare.zone and .token; purges are only logged\n")
            _purger.append(LoggingCdnPurger())
    return _purger[0]


def purge(keys):
    purger().purge(keys)
