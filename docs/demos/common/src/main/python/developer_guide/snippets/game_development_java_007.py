# Python twin of game-development-java-007 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Math


def snippet(originX, originY, tileW, tileH, N):
    # tag::game-development-java-007[]
    def pick(px, py):
        a = (px - originX) / (tileW / 2.0)   # = c - r
        b = (py - originY) / (tileH / 2.0)   # = c + r
        c = Math.round((a + b) / 2.0)
        r = Math.round((b - a) / 2.0)
        if r < 0 or r >= N or c < 0 or c >= N:
            return None                            # tap missed the board
        return [r, c]
    # end::game-development-java-007[]
