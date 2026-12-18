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

"""``ModerationTest``: reports, the admin's dashboard."""
import api
from api import get, ok, post


def test_a_report_is_resolved_by_an_admin(client):
    reporter = api.user("reporter")
    subject = api.user("reported")
    admin = api.admin("moderator")
    assert post(client, "/api/reports", reporter,
                {"username": reporter, "conversationId": "", "reason": "me", "evidence": ""}).status_code == 400
    report = ok(post(client, "/api/reports", reporter,
                     {"username": subject, "conversationId": "", "reason": "Spam", "evidence": "Buy now"}))
    id_ = report["id"]
    assert report["status"] == "OPEN"
    assert get(client, "/api/admin/reports", reporter).status_code == 403
    opened = ok(get(client, "/api/admin/reports?status=OPEN", admin))
    assert any(each["id"] == id_ for each in opened)
    assert post(client, "/api/admin/reports/" + id_ + "/resolve", admin, {"reason": ""}).status_code == 400
    resolved = ok(post(client, "/api/admin/reports/" + id_ + "/resolve", admin, {"reason": "Warned"}))
    assert resolved["status"] == "RESOLVED"
    detail = ok(get(client, "/api/admin/users/" + subject, admin))
    assert api.number(detail, "reportsAgainst") == 1
    assert detail["events"][0]["action"] == "report"


def test_the_dashboard_counts_without_reading(client):
    admin = api.admin("counter")
    assert api.number(ok(get(client, "/api/admin/stats", admin)), "users") > 0
    series = ok(get(client, "/api/admin/stats/series?days=7", admin))
    assert len(series["days"]) == 7
    assert len(series["byHour"]) == 24
