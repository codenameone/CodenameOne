class Box:
    def __init__(self, items):
        self.items = items

    def size(self):
        return len(self.items)


def _leftmost(n):
    while n.left is not None:
        n = n.left
    return n


class _Node:
    def __init__(self, key, value):
        self.key = key
        self.value = value
        self.left = None
        self.right = None


class _Tree:
    def __init__(self):
        self.root = None

    def put(self, key, value):
        if self.root is None:
            self.root = _Node(key, value)
            return
        n = self.root
        while True:
            if key < n.key:
                if n.left is None:
                    n.left = _Node(key, value)
                    return
                n = n.left
            else:
                if n.right is None:
                    n.right = _Node(key, value)
                    return
                n = n.right

    def get(self, key):
        n = self.root
        while n is not None:
            if key == n.key:
                return n.value
            n = n.left if key < n.key else n.right
        return None

    def first(self):
        return None if self.root is None else _leftmost(self.root).value


def run():
    boxes = _Tree()
    flags = _Tree()
    for k in [5, 2, 8, 1]:
        b = boxes.get(k % 3)
        if b is None:
            b = Box([])
            boxes.put(k % 3, b)
        b.items.append(k)
        flags.put(str(k), True)
    result = []

    def each(k):
        v = boxes.get(k)
        if v is not None and v.size() > 1:
            result.append(v.size())

    for k in range(3):
        each(k)
    print(result, boxes.first().size(), flags.get("8"), flags.first())


run()
