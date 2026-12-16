# Stores into an int list held in a field, the unboxed path and the ones off
# it: an int wider than 32 bits, a negative index.
class P:
    def __init__(self):
        self.count = 0
        self.v = None

    def run(self):
        self.count = 0
        self.v = [0] * 6
        self.permute(6)
        return self.count

    def permute(self, n):
        self.count += 1
        if n != 0:
            n1 = n - 1
            self.permute(n1)
            for i in range(n1, -1, -1):
                self.swap(n1, i)
                self.permute(n1)
                self.swap(n1, i)

    def swap(self, i, j):
        tmp = self.v[i]
        self.v[i] = self.v[j]
        self.v[j] = tmp


p = P()
print(p.run())
p.v = [2 ** 40, 7, 9]
p.swap(0, 1)
p.swap(2, -1)
print(p.v)
