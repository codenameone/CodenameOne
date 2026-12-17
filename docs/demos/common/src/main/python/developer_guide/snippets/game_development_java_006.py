# Python twin of game-development-java-006 (scripts/developer-guide/guide_languages.rb).


def snippet(originX, originY, tileW, tileH):
    # tag::game-development-java-006[]
    def tileCenterX(r, c):
        return originX + (c - r) * (tileW / 2.0)

    def tileCenterY(r, c):
        return originY + (c + r) * (tileH / 2.0)   # tileH = tileW / 2
    # end::game-development-java-006[]
