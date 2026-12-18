# A flask proxy imported inside a function -- under a try, beside a plain
# name -- reads its attributes like one imported at module level, and the
# request answers instead of failing.
from flask import Flask

app = Flask(__name__)


def address():
    try:
        from flask import has_request_context, request
        if has_request_context():
            return request.remote_addr or "?"
    except ImportError:
        pass
    return ""


def remember(name):
    from flask import g
    g.who = name
    return g.who


@app.route("/where", methods=["POST"])
def where():
    from flask import request as rq
    return "%s %s %s %s" % (address(), remember(rq.form.get("n", "")), rq.method, rq.path)


print(address() == "")
c = app.test_client()
r = c.post("/where", data={"n": "ada"})
print(r.status_code, r.get_data(as_text=True))
