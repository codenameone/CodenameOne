"""How many notifications the reader has not seen, kept where the home screen's
bell and the live channel can both reach it."""

_count = 0
_changed = None


def count():
    return _count


def set(value):
    global _count
    _count = max(0, value)
    if _changed is not None:
        _changed()


def bump():
    set(_count + 1)


def listen(listener):
    global _changed
    _changed = listener
