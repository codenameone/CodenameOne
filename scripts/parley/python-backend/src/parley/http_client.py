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

"""``Web.request``: one outbound HTTP call, answering ``Result(status, body)``
whatever the status; ``IOError`` when nothing answered."""


class Result:
    def __init__(self, status, body):
        self.status = status
        self.body = body

    def is_success(self):
        return 200 <= self.status < 300


def request(method, url, headers, body=None, timeout=30):
    """``headers`` is a list of ``"Name: value"`` lines, as the Java server
    passes them; ``body`` is bytes or None."""
    import urllib.error
    import urllib.request
    fields = {}
    for line in headers or []:
        colon = line.index(":")
        fields[line[:colon].strip()] = line[colon + 1:].strip()
    req = urllib.request.Request(url, data=body, method=method, headers=fields)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as answer:
            return Result(answer.status, answer.read().decode("utf-8", "replace"))
    except urllib.error.HTTPError as e:
        return Result(e.code, e.read().decode("utf-8", "replace"))
    except urllib.error.URLError as e:
        raise IOError(str(e))
    except OSError as e:
        raise IOError(str(e))
