"""Meshes built in code: lofted limbs for the runners, capsules, rounded
boxes, coins, rings and gems. Every vertex is position, normal and texture
coordinate; triangles are wound to face along their normals."""
import math

from java.com.codename1.gpu import IndexBuffer, Mesh, PrimitiveType, VertexBuffer, VertexFormat


class Meshes:
    def __init__(self):
        self._v = []
        self._ix = []

    def done(self):
        return self._build()

    def loft(self, cx, cz, ys, hw, hd, fz=None):
        """An eight-sided tube through the rings ``ys`` with half widths
        ``hw``, half depths ``hd`` and forward offsets ``fz``, capped where
        an end ring has a size."""
        sides = 8
        n = len(ys)
        if fz is None:
            fz = [0.0] * n
        k = 1.0 / math.cos(math.pi / sides)
        px = [0.0] * (n * sides)
        pz = [0.0] * (n * sides)
        for i in range(n):
            for j in range(sides):
                a = math.pi / sides + 2 * math.pi * j / sides
                px[i * sides + j] = cx + hw[i] * k * math.cos(a)
                pz[i * sides + j] = cz + fz[i] + hd[i] * k * math.sin(a)
        for i in range(n - 1):
            midZ = cz + (fz[i] + fz[i + 1]) / 2.0
            for j in range(sides):
                a = i * sides + j
                b = i * sides + (j + 1) % sides
                c = b + sides
                d = a + sides
                ux = px[c] - px[a]
                uy = ys[i + 1] - ys[i]
                uz = pz[c] - pz[a]
                wx = px[d] - px[b]
                wy = uy
                wz = pz[d] - pz[b]
                nx = uy * wz - uz * wy
                ny = uz * wx - ux * wz
                nz = ux * wy - uy * wx
                ox = (px[a] + px[b] + px[c] + px[d]) / 4.0 - cx
                oz = (pz[a] + pz[b] + pz[c] + pz[d]) / 4.0 - midZ
                if nx * ox + nz * oz < 0.0:
                    nx, ny, nz = -nx, -ny, -nz
                v0 = self._vert(px[a], ys[i], pz[a], nx, ny, nz, 0.0, 0.0)
                v1 = self._vert(px[b], ys[i], pz[b], nx, ny, nz, 1.0, 0.0)
                v2 = self._vert(px[c], ys[i + 1], pz[c], nx, ny, nz, 1.0, 1.0)
                v3 = self._vert(px[d], ys[i + 1], pz[d], nx, ny, nz, 0.0, 1.0)
                self._tri(v0, v1, v2)
                self._tri(v0, v2, v3)
        for e in range(2):
            i = 0 if e == 0 else n - 1
            if hw[i] <= 0.0 or hd[i] <= 0.0:
                continue
            ny = 1.0 if (ys[n - 1] > ys[0]) == (e == 1) else -1.0
            c0 = self._vert(cx, ys[i], cz + fz[i], 0.0, ny, 0.0, 0.5, 0.5)
            for j in range(sides):
                a = self._vert(px[i * sides + j], ys[i], pz[i * sides + j], 0.0, ny, 0.0, 0.0, 0.0)
                jb = i * sides + (j + 1) % sides
                b = self._vert(px[jb], ys[i], pz[jb], 0.0, ny, 0.0, 1.0, 0.0)
                self._tri(c0, a, b)
        return self

    def _lathe(self, r, y, nr, ny, n, segs, phi0, phi1):
        base = len(self._v) // 8
        for i in range(n):
            for j in range(segs + 1):
                ph = phi0 + (phi1 - phi0) * j / segs
                s = math.sin(ph)
                c = math.cos(ph)
                self._vert(r[i] * s, y[i], r[i] * c, nr[i] * s, ny[i], nr[i] * c, j / segs, i / (n - 1))
        self._grid(base, n, segs + 1)

    def _grid(self, base, rows, cols):
        for rr in range(rows - 1):
            for cc in range(cols - 1):
                a = base + rr * cols + cc
                b = a + cols
                self._tri(a, b, a + 1)
                self._tri(b, b + 1, a + 1)

    def _vert(self, x, y, z, nx, ny, nz, u, t):
        length = math.sqrt(nx * nx + ny * ny + nz * nz)
        if length > 0.0:
            nx /= length
            ny /= length
            nz /= length
        self._v.extend((x, y, z, nx, ny, nz, u, t))
        return len(self._v) // 8 - 1

    def _tri(self, a, b, c):
        v = self._v
        pa = a * 8
        pb = b * 8
        pc = c * 8
        ux = v[pb] - v[pa]
        uy = v[pb + 1] - v[pa + 1]
        uz = v[pb + 2] - v[pa + 2]
        wx = v[pc] - v[pa]
        wy = v[pc + 1] - v[pa + 1]
        wz = v[pc + 2] - v[pa + 2]
        fx = uy * wz - uz * wy
        fy = uz * wx - ux * wz
        fz = ux * wy - uy * wx
        if fx * fx + fy * fy + fz * fz < 1e-14:
            return
        nx = v[pa + 3] + v[pb + 3] + v[pc + 3]
        ny = v[pa + 4] + v[pb + 4] + v[pc + 4]
        nz = v[pa + 5] + v[pb + 5] + v[pc + 5]
        if fx * nx + fy * ny + fz * nz >= 0:
            self._ix.extend((a, b, c))
        else:
            self._ix.extend((a, c, b))

    def _build(self):
        count = len(self._v) // 8
        if count > 65536:
            raise RuntimeError("mesh exceeds the 16 bit index range")
        vb = VertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, count)
        vb.setData(self._v)
        ib = IndexBuffer(len(self._ix))
        ib.setData(self._ix)
        return Mesh(vb, ib, PrimitiveType.TRIANGLES)


def builder():
    return Meshes()


def capsule(radius, length, rings, segs):
    n = (rings + 1) * 2
    r, y, nr, ny = [], [], [], []
    for half in range(2):
        cy = length / 2.0 if half == 0 else -length / 2.0
        for k in range(rings + 1):
            t = math.pi / 2 * (half + k / rings)
            s = math.sin(t)
            c = math.cos(t)
            r.append(radius * s)
            y.append(cy + radius * c)
            nr.append(s)
            ny.append(c)
    m = Meshes()
    m._lathe(r, y, nr, ny, n, segs, 0.0, math.pi * 2)
    return m._build()


def roundedBox(w, h, d, radius, segs):
    rad = max(min(radius, min(w, min(h, d)) / 2.0 - 0.001), 0.001)
    a = w / 2.0 - rad
    b = h / 2.0 - rad
    c = d / 2.0 - rad
    m = Meshes()
    rows = 2 * (segs + 1)
    cols = 4 * (segs + 1) + 1
    for row in range(rows):
        hy = row // (segs + 1)
        k = row % (segs + 1)
        th = math.pi / 2 * (hy + k / segs)
        st = math.sin(th)
        ct = math.cos(th)
        sy = 1.0 if hy == 0 else -1.0
        for col in range(cols):
            q = 0 if col == cols - 1 else col // (segs + 1)
            j = 0 if col == cols - 1 else col % (segs + 1)
            ph = math.pi / 2 * (q + j / segs)
            sx = 1.0 if q < 2 else -1.0
            sz = 1.0 if q == 0 or q == 3 else -1.0
            nx = st * math.sin(ph)
            nz = st * math.cos(ph)
            px = sx * a + nx * rad
            py = sy * b + ct * rad
            pz = sz * c + nz * rad
            m._vert(px, py, pz, nx, ct, nz, px / w + 0.5, 0.5 - py / h)
    m._grid(0, rows, cols)
    for s in range(2):
        sy = 1.0 if s == 0 else -1.0
        py = sy * (b + rad)
        p0 = m._vert(-a, py, -c, 0.0, sy, 0.0, 0.5 - a / w, 0.5 - c / d)
        p1 = m._vert(a, py, -c, 0.0, sy, 0.0, 0.5 + a / w, 0.5 - c / d)
        p2 = m._vert(a, py, c, 0.0, sy, 0.0, 0.5 + a / w, 0.5 + c / d)
        p3 = m._vert(-a, py, c, 0.0, sy, 0.0, 0.5 - a / w, 0.5 + c / d)
        m._tri(p0, p1, p2)
        m._tri(p0, p2, p3)
    return m._build()


def coin(radius, thick, segs):
    h = thick / 2.0
    bev = min(h * 0.9, radius * 0.12)
    tr = [0.0, radius * 0.66, radius * 0.72, radius * 0.76, 0.0, 0.0, 0.0, 0.0, radius]
    ty = [h * 0.45, h * 0.45, h, h, 0.0, 0.0, 0.0, 0.0, 0.0]
    tnr = [0.0, 0.0, -0.55, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0]
    tny = [1.0, 1.0, 0.83, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0]
    for k in range(4):
        t = math.pi / 2 * k / 3.0
        s = math.sin(t)
        c = math.cos(t)
        tr[4 + k] = radius - bev + bev * s
        ty[4 + k] = h - bev + bev * c
        tnr[4 + k] = s
        tny[4 + k] = c
    # The front half as drawn, then the same profile mirrored for the back.
    r = tr + tr[::-1]
    y = ty + [-v for v in ty[::-1]]
    nr = tnr + tnr[::-1]
    ny = tny + [-v for v in tny[::-1]]
    m = Meshes()
    m._lathe(r, y, nr, ny, len(r), segs, 0.0, math.pi * 2)
    return m._build()


def torus(radius, tube, rings, segs):
    n = rings + 1
    r, y, nr, ny = [], [], [], []
    for k in range(n):
        a = math.pi * 2 * k / rings
        c = math.cos(a)
        s = math.sin(a)
        r.append(radius + tube * c)
        y.append(tube * s)
        nr.append(c)
        ny.append(s)
    m = Meshes()
    m._lathe(r, y, nr, ny, n, segs, 0.0, math.pi * 2)
    return m._build()


def band(radius, height, arc, segs):
    h = height / 2.0
    r = [radius - height * 0.18, radius, radius - height * 0.18]
    y = [h, 0.0, -h]
    nr = [0.7, 1.0, 0.7]
    ny = [0.7, 0.0, -0.7]
    half = math.radians(arc) / 2
    m = Meshes()
    m._lathe(r, y, nr, ny, 3, segs, math.pi - half, math.pi + half)
    return m._build()


def gem(radius, height):
    m = Meshes()
    ring = ((radius, 0.0), (0.0, radius), (-radius, 0.0), (0.0, -radius))
    for half in range(2):
        tip = height / 2.0 if half == 0 else -height / 2.0
        for i in range(4):
            p = ring[i]
            q = ring[(i + 1) % 4]
            ux, uy, uz = p[0], -tip, p[1]
            wx, wy, wz = q[0], -tip, q[1]
            nx = uy * wz - uz * wy
            ny = uz * wx - ux * wz
            nz = ux * wy - uy * wx
            if nx * (p[0] + q[0]) + ny * tip + nz * (p[1] + q[1]) < 0:
                nx, ny, nz = -nx, -ny, -nz
            t0 = m._vert(0.0, tip, 0.0, nx, ny, nz, 0.5, float(half))
            t1 = m._vert(p[0], 0.0, p[1], nx, ny, nz, 0.0, 0.5)
            t2 = m._vert(q[0], 0.0, q[1], nx, ny, nz, 1.0, 0.5)
            m._tri(t0, t1, t2)
    return m._build()
