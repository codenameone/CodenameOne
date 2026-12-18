"""The table's geometry: a poker chip, and the table itself as a racetrack
of felt, a padded rail swept round its edge and the wooden apron below. Lit
by the scene's light, so the rail catches a highlight and throws a shadow on
the felt, which a painted oval never could.

The outline is a superellipse, ``|x/a|^n + |z/b|^n = 1``: with ``n`` near 2.6
it is the rounded-off rectangle of a real card table rather than an ellipse.
``a`` is the half width across the screen, ``b`` the half depth away from the
camera. Every vertex is position, normal, texture coordinate: eight floats."""
import math

from java.com.codename1.gpu import IndexBuffer, Mesh, PrimitiveType, VertexBuffer, VertexFormat

EXPONENT = 2.6
SEGMENTS = 96


def _mesh(v, idx):
    vb = VertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, len(v) // 8)
    vb.setData(v)
    ib = IndexBuffer(len(idx))
    ib.setData(idx)
    return Mesh(vb, ib, PrimitiveType.TRIANGLES)


def chip(segments):
    """A poker chip: a short cylinder of radius 1 and height 1, centred on
    the origin. The caps map the chip face texture (``paint.chip``) as a
    disc; the edge samples the same texture just inside its rim, so the edge
    inserts painted there run around the side of the chip as stripes."""
    ring = segments + 1
    v = []
    # Top cap: centre + ring. Bottom cap: centre + ring. Side: two rings.
    for cap in range(2):
        y = 0.5 if cap == 0 else -0.5
        ny = 1.0 if cap == 0 else -1.0
        v.extend((0.0, y, 0.0, 0.0, ny, 0.0, 0.5, 0.5))
        for i in range(segments + 1):
            a = 2 * math.pi * i / segments
            c = math.cos(a)
            s = math.sin(a)
            v.extend((c, y, s, 0.0, ny, 0.0, 0.5 + 0.5 * c, 0.5 + 0.5 * s))
    for side in range(2):
        y = 0.5 if side == 0 else -0.5
        for i in range(segments + 1):
            a = 2 * math.pi * i / segments
            c = math.cos(a)
            s = math.sin(a)
            v.extend((c, y, s, c, 0.0, s, 0.5 + 0.47 * c, 0.5 + 0.47 * s))
    idx = []
    top = 0
    bottom = 1 + ring
    sideTop = (1 + ring) * 2
    sideBottom = sideTop + ring
    for i in range(segments):
        idx.extend((top, top + 2 + i, top + 1 + i,
                    bottom, bottom + 1 + i, bottom + 2 + i,
                    sideTop + i, sideTop + i + 1, sideBottom + i,
                    sideBottom + i, sideTop + i + 1, sideBottom + i + 1))
    return _mesh(v, idx)


def outline(a, b, t, grow):
    """The point of the outline at angle ``t``, pushed out by ``grow``:
    ``[x, z, nx, nz]``, the normal zero when nothing was grown."""
    c = math.cos(t)
    s = math.sin(t)
    e = 2.0 / EXPONENT
    x = (-1 if c < 0 else 1) * math.pow(abs(c), e) * a
    z = (-1 if s < 0 else 1) * math.pow(abs(s), e) * b
    if grow == 0:
        return [x, z, 0.0, 0.0]
    # The outward normal, from the tangent of neighbouring points.
    p = outline(a, b, t - 0.002, 0)
    q = outline(a, b, t + 0.002, 0)
    tx = q[0] - p[0]
    tz = q[1] - p[1]
    ln = math.sqrt(tx * tx + tz * tz)
    nx = tz / ln
    nz = -tx / ln
    return [x + nx * grow, z + nz * grow, nx, nz]


def felt(a, b):
    """The playing surface: a fan from the centre, its texture spread over
    the outline's bounds."""
    v = [0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.5, 0.5]
    for i in range(SEGMENTS + 1):
        p = outline(a, b, 2 * math.pi * i / SEGMENTS, 0)
        v.extend((p[0], 0.0, p[1], 0.0, 1.0, 0.0, 0.5 + p[0] / (2 * a), 0.5 + p[1] / (2 * b)))
    idx = []
    for i in range(SEGMENTS):
        idx.extend((0, 2 + i, 1 + i))
    return _mesh(v, idx)


def rail(a, b, r):
    """The rail: a round cushion of radius ``r`` swept along the outline,
    sitting just outside the felt and rising a little above it."""
    around = 18
    v = []
    for i in range(SEGMENTS + 1):
        p = outline(a, b, 2 * math.pi * i / SEGMENTS, r * 0.85)
        for j in range(around + 1):
            # From under the inside edge, over the top, to the outside.
            th = math.pi * (1.15 - 1.3 * j / around)
            cx = math.cos(th)
            cy = math.sin(th)
            nx = p[2] * -cx
            nz = p[3] * -cx
            v.extend((p[0] + nx * r, r * 0.55 + cy * r * 0.8, p[1] + nz * r,
                      nx, cy, nz, i / SEGMENTS * 12, j / around))
    idx = []
    row = around + 1
    for i in range(SEGMENTS):
        for j in range(around):
            p0 = i * row + j
            p1 = (i + 1) * row + j
            idx.extend((p0, p1, p0 + 1, p0 + 1, p1, p1 + 1))
    return _mesh(v, idx)


def apron(a, b, grow, top, bottom):
    """The apron: a band of wood from under the rail down toward the floor."""
    v = []
    for i in range(SEGMENTS + 1):
        p = outline(a, b, 2 * math.pi * i / SEGMENTS, grow)
        u = i / SEGMENTS * 8
        v.extend((p[0], top, p[1], p[2], 0.0, p[3], u, 0.0))
        v.extend((p[0] * 0.94, bottom, p[1] * 0.94, p[2], -0.3, p[3], u, 1.0))
    idx = []
    for i in range(SEGMENTS):
        t0 = i * 2
        t1 = (i + 1) * 2
        idx.extend((t0, t1, t0 + 1, t0 + 1, t1, t1 + 1))
    return _mesh(v, idx)
