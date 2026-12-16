# A search tree keyed by two unrelated classes that each define compare_to.
# Some of its helpers are typed for Point keys only; Tag keys reach them
# through calls the build does not follow (a bound method handed to each).
# A typed helper may run only after the test on its arguments has passed,
# never ahead of it.
from bag import Bag


class Point:
    def __init__(self, x, y):
        self.x = x
        self.y = y

    def shifted(self, dx):
        return Point(self.x + dx, self.y)

    def compare_to(self, other):
        if self.x != other.x:
            return -1 if self.x < other.x else 1
        if self.y != other.y:
            return -1 if self.y < other.y else 1
        return 0


class Tag:
    def __init__(self, n):
        self.n = n

    def compare_to(self, other):
        if self.n == other.n:
            return 0
        return -1 if self.n < other.n else 1


class Leaf:
    def __init__(self, key, value):
        self.key = key
        self.value = value
        self.lo = None
        self.hi = None


class Pair:
    def __init__(self, key, value):
        self.key = key
        self.value = value


class Tree:
    def __init__(self):
        self.top = None

    def put(self, key, value):
        return self._insert(key, value)

    def remove(self, key):
        hit = self._find(key)
        return None if hit is None else hit.value

    def get(self, key):
        hit = self._find(key)
        if hit is None:
            return None
        return hit.value

    def each(self, fn):
        todo = []
        at = self.top
        while at is not None or len(todo) > 0:
            while at is not None:
                todo.append(at)
                at = at.lo
            at = todo.pop()
            fn(Pair(at.key, at.value))
            at = at.hi

    def _find(self, key):
        at = self.top
        while at is not None:
            c = key.compare_to(at.key)
            if c == 0:
                return at
            at = at.lo if c < 0 else at.hi
        return None

    def _insert(self, key, value):
        parent = None
        at = self.top
        while at is not None:
            parent = at
            c = key.compare_to(at.key)
            if c < 0:
                at = at.lo
            elif c > 0:
                at = at.hi
            else:
                old = at.value
                at.value = value
                return old
        made = Leaf(key, value)
        if parent is None:
            self.top = made
        elif key.compare_to(parent.key) < 0:
            parent.lo = made
        else:
            parent.hi = made
        return None


class Mover:
    def __init__(self, tag, where):
        self.tag = tag
        self.where = where


def spread(grid, visited, p, m):
    if not (-3.0 < p.x < 3.0) or visited.put(p, True):
        return
    cell = grid.get(p)
    if cell is None:
        cell = Bag()
        grid.put(p, cell)
    cell.add(m)
    spread(grid, visited, p.shifted(-2.0), m)
    spread(grid, visited, p.shifted(2.0), m)


def crowded(movers):
    grid = Tree()
    movers.each(lambda m: spread(grid, Tree(), m.where, m))
    out = Bag()

    def keep(e):
        if e.value.count() > 1:
            out.add(e.value)

    grid.each(keep)
    return out


class Tracker:
    def __init__(self):
        self.known = Tree()

    def frame(self, movers):
        moved = Bag()
        now = Tree()

        def note(m):
            self.known.put(m.tag, m.where)
            now.put(m.tag, True)
            moved.add(m)

        movers.each(note)
        gone = Bag()

        def stale(e):
            if not now.get(e.key):
                gone.add(e.key)

        self.known.each(stale)
        gone.each(self.known.remove)
        return crowded(moved)


tags = Bag()
for i in range(4):
    tags.add(Tag(i))
tracker = Tracker()
total = 0
for t in range(3):
    movers = Bag()
    for i in range(tags.count()):
        movers.add(Mover(tags.item(i), Point(t / 10.0, i * 3.0)))
    total += tracker.frame(movers).count()
print(total)
