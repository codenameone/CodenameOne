class Dialect:
    delimiter = None

    def __init__(self):
        _Dialect(self)


class excel(Dialect):
    delimiter = ","


_dialects = {}


def _dialect_attr(d, name):
    if name == "delimiter":
        return getattr(d, "delimiter", None)
    return None


class _Dialect:
    def __init__(self, dialect=None, **kw):
        if isinstance(dialect, str):
            dialect = get_dialect(dialect)

        v = kw.get("delimiter")
        if v is None and dialect is not None:
            v = _dialect_attr(dialect, "delimiter")
        self.delimiter = ";" if v is None else v


class _Frozen:
    __slots__ = ("delimiter",)

    def __init__(self, d):
        self.delimiter = d.delimiter


def register_dialect(name, dialect=None, **fmtparams):
    _dialects[name] = _Frozen(_Dialect(dialect, **fmtparams))


def get_dialect(name):
    return _dialects[name]


register_dialect("excel", excel)


class _Reader:
    def __init__(self, it, dialect="excel", **fmtparams):
        self.dialect = _Frozen(_Dialect(dialect, **fmtparams))


def reader(f, dialect="excel", **fmtparams):
    return _Reader(f, dialect, **fmtparams)
