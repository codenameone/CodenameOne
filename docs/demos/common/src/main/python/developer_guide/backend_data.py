# Developer guide, Python backend chapters. Transpiled and compiled with the
# demos so the guide's code cannot drift from what builds.

# tag::python-backend-data-engine[]
import os

from sqlalchemy import String, create_engine, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column
from sqlalchemy.pool import QueuePool


class Base(DeclarativeBase):
    pass


class Note(Base):
    __tablename__ = "notes"
    id: Mapped[int] = mapped_column(primary_key=True)
    text: Mapped[str] = mapped_column(String(200))


def url_of(value):
    value = (value or "").strip()
    if value in ("", ":memory:"):
        return "sqlite://"
    return value if "://" in value else "sqlite:///" + value


def make_engine():
    url = url_of(os.environ.get("DATABASE_URL"))
    if url.startswith("sqlite"):
        engine = create_engine(url, poolclass=QueuePool, pool_size=1, max_overflow=0,
                               connect_args={"check_same_thread": False})
    else:
        engine = create_engine(url)
    Base.metadata.create_all(engine)
    return engine
# end::python-backend-data-engine[]


# tag::python-backend-data-session[]
def add_and_list(engine, text):
    with Session(engine) as session:
        session.add(Note(text=text))
        session.commit()
        return [n.text for n in session.scalars(select(Note).order_by(Note.id))]
# end::python-backend-data-session[]


# tag::python-backend-data-request[]
from flask import Flask, g, jsonify, request

app = Flask(__name__)
engine = make_engine()


@app.before_request
def open_session():
    g.db = Session(engine)


@app.teardown_request
def close_session(error):
    db = g.pop("db", None)
    if db is not None:
        if error is not None:
            db.rollback()
        db.close()


@app.post("/notes")
def create_note():
    note = Note(text=request.get_json()["text"])
    g.db.add(note)
    g.db.commit()
    return jsonify({"id": note.id}), 201
# end::python-backend-data-request[]
