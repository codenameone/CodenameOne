# A dict whose key is the empty string, built every way a program builds one.
REPLIES = {
    "": ["a", "b"],
    "baking": ["c"],
}


def lookup(tag):
    return REPLIES[tag]


tag = ""
print("in", tag in REPLIES, "" in REPLIES)
print("get", REPLIES.get(""), REPLIES.get(tag, "dflt"))
print("item", REPLIES[""], lookup(""))

only = {"": 1}
print("only", only[""], "" in only, only.get(""), len(only))

small = {"x": 1, "": 2, "y": 3}
print("small", small[""], list(small.keys()))

comp = {k: len(k) for k in ["", "ab", "abc"]}
print("comp", comp[""], "" in comp, comp)

built = dict([("", 0), ("z", 1)])
print("dict()", built[""], built.get(""))
kw = dict({"": "e"}, q=1)
print("dict kw", kw[""], kw)

d = {}
print("setdefault", d.setdefault("", []), "" in d)
d[""].append(5)
print("after", d[""], d)
d[""] = "v"
print("assign", d[""], d.pop(""), "" in d)

many = {str(i): i for i in range(20)}
many[""] = -1
print("many", many[""], "" in many, many.get(""))

lit = {"a": 1, "b": 2, "c": 3, "d": 4, "e": 5, "f": 6, "g": 7, "h": 8, "": 9}
print("lit", lit[""], "" in lit)
del lit[""]
print("del", "" in lit, len(lit))
upd = {"k": 1}
upd.update({"": 2})
print("update", upd[""], upd)
print("eq", {"": 1} == dict([("", 1)]))
