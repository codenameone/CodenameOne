class Vector:
    def __init__(self, size=0):
        self._storage = None if size == 0 else [None] * size
        self._first_idx = 0
        self._last_idx = 0

    def append(self, elem):
        if self._storage is None:
            self._storage = [None] * 4
        elif self._last_idx >= len(self._storage):
            new_storage = [None] * (2 * len(self._storage))
            for i in range(len(self._storage)):
                new_storage[i] = self._storage[i]
            self._storage = new_storage
        self._storage[self._last_idx] = elem
        self._last_idx += 1

    def at(self, i):
        return self._storage[i]

    def for_each(self, fn):
        for i in range(self._first_idx, self._last_idx):
            fn(self._storage[i])

    def size(self):
        return self._last_idx - self._first_idx
