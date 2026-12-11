# One generic tree holding keys of two unrelated classes that each define
# compare_to. Some typed callers only ever hand the tree a Vec, so its
# helpers are typed for Vec keys; the Sign keys reach them through calls
# the build does not follow. A typed helper may only run once the guard on
# its arguments has passed.


class Vec:
    def __init__(self, x, y):
        self.x = x
        self.y = y

    def compare_to(self, other):
        if self.x != other.x:
            return -1 if self.x < other.x else 1
        if self.y != other.y:
            return -1 if self.y < other.y else 1
        return 0


class Sign:
    def __init__(self, value):
        self.value = value

    def compare_to(self, other):
        if self.value == other.value:
            return 0
        return -1 if self.value < other.value else 1


class Node:
    def __init__(self, key, value):
        self.key = key
        self.value = value
        self.left = None
        self.right = None


class Tree:
    def __init__(self):
        self.root = None

    def put(self, key, value):
        n = self._insert(key)
        n.value = value

    def put_vec(self, v):
        self._insert(Vec(v.x, v.y))

    def _insert(self, key):
        if self.root is None:
            self.root = Node(key, None)
            return self.root
        n = self.root
        while True:
            c = key.compare_to(n.key)
            if c == 0:
                return n
            nxt = n.left if c < 0 else n.right
            if nxt is None:
                made = Node(key, None)
                if c < 0:
                    n.left = made
                else:
                    n.right = made
                return made
            n = nxt

    def _find(self, key):
        n = self.root
        while n is not None:
            c = key.compare_to(n.key)
            if c == 0:
                return n
            n = n.left if c < 0 else n.right
        return None

    def contains_vec(self, v):
        return self._find(Vec(v.x, v.y)) is not None

    def get(self, key):
        node = self._find(key)
        if node is None:
            return None
        return node.value

    def for_each(self, fn):
        stack = [self.root] if self.root is not None else []
        while stack:
            n = stack.pop()
            fn(n)
            if n.left is not None:
                stack.append(n.left)
            if n.right is not None:
                stack.append(n.right)


def lookups(tree, other):
    found = []
    tree.for_each(lambda n: found.append(other.get(n.key)))
    return found


vecs = Tree()
signs = Tree()
for i in range(20):
    vecs.put(Vec(float(i % 7), float(i % 3)), i)
    vecs.put_vec(Vec(float(i), 9.0))
    signs.put(Sign(i * 37 % 11), i)
print(vecs.get(Vec(3.0, 0.0)), vecs.get(Vec(9.0, 1.0)), vecs.contains_vec(Vec(4.0, 9.0)))
print(sorted(lookups(signs, signs)))
print(len(lookups(vecs, vecs)))
