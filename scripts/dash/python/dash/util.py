"""Arithmetic the drawing code shares with the Java edition: Java's integer
division and rounding, and colours as signed 32-bit ints, so a pixel comes out
the same in both editions."""
import math


def idiv(a, b):
    """Integer division rounding toward zero, as Java's ``/`` on ints."""
    q = abs(a) // abs(b)
    return q if (a >= 0) == (b >= 0) else -q


def i32(v):
    """``v`` wrapped to a signed 32-bit int: an ARGB colour with its alpha
    set is negative in Java."""
    v = int(v) & 0xFFFFFFFF
    return v - 0x100000000 if v & 0x80000000 else v


def jround(x):
    """Java's Math.round: half rounds up."""
    return int(math.floor(x + 0.5))


def clamp(f, lo=0.0, hi=1.0):
    return lo if f < lo else hi if f > hi else f


def strHash(s):
    """Java's String.hashCode, so a pick made from it matches the Java edition."""
    h = 0
    for ch in s:
        h = i32(31 * h + ord(ch))
    return h
