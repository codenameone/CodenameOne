class Board:
    def z(self):
        return -0.05

    def k(self):
        return 2.5 * 4.0


def half(x):
    return 0.5


b = Board()
print(b.z(), b.k(), half(3))
