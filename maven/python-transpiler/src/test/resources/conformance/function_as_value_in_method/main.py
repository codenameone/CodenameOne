# MySQL's BLOB holds 64 KB, so a column for megabytes is sized by its length.
from kinds import Speaker, Base, Blob, Text
import kinds


s = Speaker()
_active = [Base(), s]
print(_active[0].say("abc"), _active[0].say("bcd"), _active[-1].say("abc"))
print(s.say("abc"), s.say("bcd"), s.say("cDE"), s.say("xyz"))
print(s.handlers()["loud"]("hi"))


def _make(name):
    return kinds.KINDS[name]()


for name in ("pg", "my"):
    box = {"n": 1, "s": "x", "d": _make(name), "l": [None]}
    d = box["d"]
    print(d.ddl(Blob()), d.ddl(Blob(9)), d.ddl(Text()))
