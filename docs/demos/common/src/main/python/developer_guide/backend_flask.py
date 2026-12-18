# Developer guide, Python backend chapters. Transpiled and compiled with the
# demos so the guide's code cannot drift from what builds.

# tag::python-backend-flask-routes[]
from flask import Flask, abort, jsonify, request

app = Flask(__name__)
notes = {}


@app.get("/notes")
def list_notes():
    return jsonify(sorted(notes.values(), key=lambda n: n["id"]))


@app.post("/notes")
def create_note():
    body = request.get_json()
    if not body or "text" not in body:
        abort(400)
    note = {"id": len(notes) + 1, "text": body["text"]}
    notes[note["id"]] = note
    return jsonify(note), 201


@app.get("/notes/<int:note_id>")
def read_note(note_id):
    note = notes.get(note_id)
    if note is None:
        abort(404)
    return jsonify(note)
# end::python-backend-flask-routes[]


# tag::python-backend-flask-errors[]
@app.errorhandler(404)
def not_found(error):
    return jsonify({"error": "no such note"}), 404


@app.after_request
def never_cached(response):
    response.headers["Cache-Control"] = "no-store"
    return response
# end::python-backend-flask-errors[]


# tag::python-backend-flask-pages[]
from flask import flash, get_flashed_messages, redirect, render_template_string, session, url_for

app.secret_key = "change-me-in-production"

PAGE = """<h1>{{ title|title }}</h1>
<ul>{% for n in notes %}<li>{{ n['text'] }}</li>{% endfor %}</ul>
<p>{{ session.get('user', 'nobody') }}: {{ messages|join(', ') }}</p>"""


@app.get("/page")
def page():
    return render_template_string(PAGE, title="my notes", notes=list(notes.values()),
                                  messages=get_flashed_messages())


@app.post("/login")
def login():
    session["user"] = request.form["user"]
    flash("welcome " + request.form["user"])
    return redirect(url_for("page"))
# end::python-backend-flask-pages[]


# tag::python-backend-flask-stream[]
import time

from flask import Response, stream_with_context


@app.get("/countdown")
def countdown():
    def lines():
        for i in range(3, 0, -1):
            yield "%d\n" % i
            time.sleep(1)
    return Response(stream_with_context(lines()), mimetype="text/plain")
# end::python-backend-flask-stream[]


# tag::python-backend-flask-run[]
if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
# end::python-backend-flask-run[]
