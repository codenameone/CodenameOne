"""A QR code encoder: byte mode, error correction level M, versions 1 to
10, written out so the app needs no library to show an address."""

_BLOCKS = [
    [10, 1, 16, 0, 0],
    [16, 1, 28, 0, 0],
    [26, 1, 44, 0, 0],
    [18, 2, 32, 0, 0],
    [24, 2, 43, 0, 0],
    [16, 4, 27, 0, 0],
    [18, 4, 31, 0, 0],
    [22, 2, 38, 2, 39],
    [22, 3, 36, 2, 37],
    [26, 4, 43, 1, 44],
]
_ALIGN = [
    [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34],
    [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50],
]
MAX_BYTES = 213
_LEVEL_M = 0
_FINDER = [True, False, True, True, True, False, True]


def capacity(version):
    b = _BLOCKS[version - 1]
    dataBytes = b[1] * b[2] + b[3] * b[4]
    header = 4 + (8 if version < 10 else 16)
    return (dataBytes * 8 - header) // 8


def encode(data, mask=-1):
    """Encodes bytes in the smallest version that holds them; with a mask
    of -1 the mask with the lowest penalty is chosen."""
    version = 1
    while version <= len(_BLOCKS) and capacity(version) < len(data):
        version += 1
    if version > len(_BLOCKS):
        raise ValueError("Too long for a QR code here: " + str(len(data)))
    code = QrCode(version)
    code.drawPatterns(version)
    code.place(_codewords(data, version))
    if mask >= 0:
        code.applyMask(mask)
        code.drawFormat(mask)
        return code
    best = 0
    bestScore = -1
    for candidate in range(8):
        code.applyMask(candidate)
        code.drawFormat(candidate)
        score = code.penalty()
        if bestScore < 0 or score < bestScore:
            bestScore = score
            best = candidate
        code.applyMask(candidate)
    code.applyMask(best)
    code.drawFormat(best)
    return code


def _codewords(data, version):
    b = _BLOCKS[version - 1]
    dataBytes = b[1] * b[2] + b[3] * b[4]
    stream = _dataStream(data, version, dataBytes)
    blocks = b[1] + b[3]
    gen = _generator(b[0])
    blockData = []
    blockCheck = []
    at = 0
    for index in range(blocks):
        length = b[2] if index < b[1] else b[4]
        chunk = stream[at:at + length]
        at += length
        blockData.append(chunk)
        blockCheck.append(_remainder(chunk, gen))
    out = []
    for column in range(max(b[2], b[4])):
        for index in range(blocks):
            if column < len(blockData[index]):
                out.append(blockData[index][column])
    for column in range(b[0]):
        for index in range(blocks):
            out.append(blockCheck[index][column])
    return out


def _dataStream(data, version, dataBytes):
    bits = []

    def add(value, count):
        for shift in range(count - 1, -1, -1):
            bits.append((value >> shift) & 1)

    add(4, 4)
    add(len(data), 8 if version < 10 else 16)
    for one in data:
        add(one & 0xff, 8)
    room = dataBytes * 8 - len(bits)
    add(0, min(4, room))
    add(0, (8 - len(bits) % 8) % 8)
    flip = False
    while len(bits) < dataBytes * 8:
        add(0x11 if flip else 0xec, 8)
        flip = not flip
    out = []
    for start in range(0, dataBytes * 8, 8):
        value = 0
        for one in bits[start:start + 8]:
            value = (value << 1) | one
        out.append(value)
    return out


def multiply(a, b):
    out = 0
    for shift in range(7, -1, -1):
        out = (out << 1) ^ ((out >> 7) * 0x11d)
        out ^= ((b >> shift) & 1) * a
    return out & 0xff


def _generator(degree):
    poly = [0] * degree
    poly[degree - 1] = 1
    root = 1
    for unused in range(degree):
        for j in range(degree):
            poly[j] = multiply(poly[j], root)
            if j + 1 < degree:
                poly[j] ^= poly[j + 1]
        root = multiply(root, 2)
    return poly


def _remainder(data, gen):
    rest = [0] * len(gen)
    for one in data:
        factor = one ^ rest[0]
        rest = rest[1:] + [0]
        for index in range(len(rest)):
            rest[index] ^= multiply(gen[index], factor)
    return rest


def _bch(value, poly, degree):
    rest = value << degree
    for shift in range(rest.bit_length() - 1, degree - 1, -1):
        if (rest >> shift) & 1:
            rest ^= poly << (shift - degree)
    return rest


def _masked(mask, x, y):
    if mask == 0:
        return (x + y) % 2 == 0
    if mask == 1:
        return y % 2 == 0
    if mask == 2:
        return x % 3 == 0
    if mask == 3:
        return (x + y) % 3 == 0
    if mask == 4:
        return (x // 3 + y // 2) % 2 == 0
    if mask == 5:
        return x * y % 2 + x * y % 3 == 0
    if mask == 6:
        return (x * y % 2 + x * y % 3) % 2 == 0
    return ((x + y) % 2 + x * y % 3) % 2 == 0


class QrCode:
    def __init__(self, version):
        self.side = version * 4 + 17
        self.dark = [[False] * self.side for unused in range(self.side)]
        self.fixed = [[False] * self.side for unused in range(self.side)]

    def size(self):
        return self.side

    def isDark(self, x, y):
        return self.dark[y][x]

    def _set(self, x, y, on):
        self.dark[y][x] = on
        self.fixed[y][x] = True

    def drawPatterns(self, version):
        size = self.side
        for index in range(size):
            self._set(6, index, index % 2 == 0)
            self._set(index, 6, index % 2 == 0)
        self._finder(3, 3)
        self._finder(size - 4, 3)
        self._finder(3, size - 4)
        centres = _ALIGN[version - 1]
        last = len(centres) - 1
        for i in range(last + 1):
            for j in range(last + 1):
                onFinder = (i == 0 and j == 0) or (i == 0 and j == last) or (i == last and j == 0)
                if not onFinder:
                    for dy in range(-2, 3):
                        for dx in range(-2, 3):
                            self._set(centres[i] + dx, centres[j] + dy, max(abs(dx), abs(dy)) != 1)
        self.drawFormat(0)
        if version >= 7:
            bits = version << 12 | _bch(version, 0x1f25, 12)
            for index in range(18):
                on = ((bits >> index) & 1) != 0
                a = size - 11 + index % 3
                b = index // 3
                self._set(a, b, on)
                self._set(b, a, on)

    def _finder(self, cx, cy):
        for dy in range(-4, 5):
            for dx in range(-4, 5):
                x = cx + dx
                y = cy + dy
                if 0 <= x < self.side and 0 <= y < self.side:
                    ring = max(abs(dx), abs(dy))
                    self._set(x, y, ring != 2 and ring != 4)

    def drawFormat(self, mask):
        size = self.side
        data = _LEVEL_M << 3 | mask
        bits = (data << 10 | _bch(data, 0x537, 10)) ^ 0x5412

        def bit(index):
            return ((bits >> index) & 1) != 0

        for index in range(6):
            self._set(8, index, bit(index))
        self._set(8, 7, bit(6))
        self._set(8, 8, bit(7))
        self._set(7, 8, bit(8))
        for index in range(9, 15):
            self._set(14 - index, 8, bit(index))
        for index in range(8):
            self._set(size - 1 - index, 8, bit(index))
        for index in range(8, 15):
            self._set(8, size - 15 + index, bit(index))
        self._set(8, size - 8, True)

    def place(self, codewords):
        size = self.side
        total = len(codewords) * 8
        index = 0
        right = size - 1
        while right >= 1:
            if right == 6:
                right = 5
            upward = ((right + 1) & 2) == 0
            for step in range(size):
                y = size - 1 - step if upward else step
                for j in range(2):
                    x = right - j
                    if not self.fixed[y][x] and index < total:
                        self.dark[y][x] = ((codewords[index >> 3] >> (7 - (index & 7))) & 1) != 0
                        index += 1
            right -= 2

    def applyMask(self, mask):
        for y in range(self.side):
            for x in range(self.side):
                if not self.fixed[y][x] and _masked(mask, x, y):
                    self.dark[y][x] = not self.dark[y][x]

    def penalty(self):
        size = self.side
        score = 0
        for line in range(size):
            score += self._runs(line, True) + self._runs(line, False)
            score += self._finderLike(line, True) + self._finderLike(line, False)
        darkCount = 0
        for y in range(size):
            for x in range(size):
                if self.dark[y][x]:
                    darkCount += 1
                if x + 1 < size and y + 1 < size:
                    c = self.dark[y][x]
                    if c == self.dark[y][x + 1] and c == self.dark[y + 1][x] and c == self.dark[y + 1][x + 1]:
                        score += 3
        total = size * size
        deviation = abs(darkCount * 20 - total * 10)
        return score + (deviation // total) * 10

    def _at(self, line, pos, row):
        return self.dark[line][pos] if row else self.dark[pos][line]

    def _runs(self, line, row):
        score = 0
        run = 1
        for pos in range(1, self.side + 1):
            if pos < self.side and self._at(line, pos, row) == self._at(line, pos - 1, row):
                run += 1
            else:
                if run >= 5:
                    score += 3 + run - 5
                run = 1
        return score

    def _module(self, line, pos, row):
        return 0 <= pos < self.side and self._at(line, pos, row)

    def _lightRun(self, line, start, row):
        for pos in range(start, start + 4):
            if self._module(line, pos, row):
                return False
        return True

    def _finderLike(self, line, row):
        score = 0
        start = -4
        while start + 7 <= self.side + 4:
            matches = True
            for index in range(7):
                if self._module(line, start + index, row) != _FINDER[index]:
                    matches = False
                    break
            if matches and (self._lightRun(line, start - 4, row) or self._lightRun(line, start + 7, row)):
                score += 40
            start += 1
        return score
