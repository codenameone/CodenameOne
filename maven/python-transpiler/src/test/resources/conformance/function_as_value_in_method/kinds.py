# MySQL's BLOB holds 64 KB, so a column for megabytes is sized by its length.
"""A module-level function named only as a value inside a method -- put in
a tuple, handed on, never called by name -- is kept and callable."""


def _shout(t):
    return t.upper() + "!"


def _whisper(t):
    return "(" + t.lower() + ")"


class Text:
    pass


class Blob(Text):
    def __init__(self, n=None):
        self.n = n


def _blob(t):
    return "BLOB" if t.n is None else "BLOB(%d)" % t.n


def _named(word):
    def ddl(t):
        n = getattr(t, "n", None)
        if n is None:
            if word == "T":
                return "T" + type(t).__name__
            raise ValueError("no length on " + word)
        return "%s(%d)" % (word, n)
    return ddl


def _typed(t, table):
    for cls, how in table:
        if isinstance(t, cls):
            return how(t) if callable(how) else how
    return "?"


class Dialect:
    def ddl(self, t):
        return _typed(t, ((Blob, "BYTEA"), (Text, "TEXT")))


class MyDialect(Dialect):
    name = "T"

    def ddl(self, t):
        return _typed(t, ((Blob, _blob), (Text, _named(self.name))))


def _pick(t, table):
    for kind, how in table:
        if kind == t[0]:
            return how(t) if callable(how) else how
    return t


def _quiet(word):
    def how(t):
        return word + t
    return how


class Base:
    def say(self, t):
        return _pick(t, (("a", "A"), ("b", _quiet("q:")), ("c", "C")))


class Speaker(Base):
    def say(self, t):
        return _pick(t, (("a", _shout), ("b", "plain"), ("c", _whisper)))

    def handlers(self):
        return {"loud": _shout}


KINDS = {"pg": Dialect, "my": MyDialect}
