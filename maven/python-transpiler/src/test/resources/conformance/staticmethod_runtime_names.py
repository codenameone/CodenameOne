# A staticmethod named like a list method, used beside list.append: its
# fields stay typed. Methods only the runtime calls by name (print's
# file.write/flush, dict(obj)'s keys, a generator's send) still run.


class Node:
    def __init__(self, v):
        self.v = v
        self.link = None


class Queue:
    @staticmethod
    def append(node, head):
        node.link = None
        if head is None:
            return node
        m = head
        while m.link is not None:
            m = m.link
        m.link = node
        return head

    def __init__(self):
        self.head = None

    def push(self, v):
        self.head = self.append(Node(v), self.head)


class Sink:
    def __init__(self):
        self.parts = []
        self.flushed = 0

    def write(self, s):
        self.parts.append(s)
        return len(s)

    def flush(self):
        self.flushed += 1


class Mapping:
    def keys(self):
        return ["a", "b"]

    def __getitem__(self, k):
        return k.upper()


class Echo:
    def __init__(self):
        self.seen = []

    def send(self, v):
        self.seen.append(v)
        if len(self.seen) > 2:
            raise StopIteration(len(self.seen))
        return v * 10

    def __iter__(self):
        return self

    def __next__(self):
        return self.send(0)


def delegate(e):
    r = yield from e
    return r


def anything(o, a, b):
    return o.append(a, b)


q = Queue()
for i in range(5):
    q.push(i)
out = []
n = q.head
while n is not None:
    out.append(n.v)
    n = n.link
print(out)
print(anything(Queue(), Node(7), None).v)
print(Queue.append(Node(8), Node(9)).link.v)

s = Sink()
print("hello", 3, file=s, flush=True)
print("".join(s.parts).strip(), s.flushed)

print(sorted(dict(Mapping()).items()))

e = Echo()
g = delegate(e)
print(next(g))
print(g.send(5))
try:
    g.send(6)
except StopIteration as x:
    print("done", x.value, e.seen)
