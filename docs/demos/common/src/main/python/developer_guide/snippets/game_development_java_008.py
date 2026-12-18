# Python twin of game-development-java-008 (scripts/developer-guide/guide_languages.rb).


def snippet(tileH, r, c, cx, cy, piece, shadow, addDynamic):
    # tag::game-development-java-008[]
    # shadow sits flat on the tile, the piece floats above it
    addDynamic(shadow, cx, cy + tileH * 0.10, (r + c) * 4 + 1, 0.5, 0.5)
    addDynamic(piece, cx, cy - tileH * 0.30, (r + c) * 4 + 3, 0.5, 0.62)
    # end::game-development-java-008[]
