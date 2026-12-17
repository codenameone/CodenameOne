# has_request_context: false outside a request, true while one is handled.
from flask import Flask, has_request_context, request

app = Flask(__name__)


def where():
    return request.path if has_request_context() else "no request"


@app.route("/here")
def here():
    return where()


print(where())
print(app.test_client().get("/here").get_data(as_text=True))
print(has_request_context())
