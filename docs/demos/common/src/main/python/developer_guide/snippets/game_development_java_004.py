# Python twin of game-development-java-004 (scripts/developer-guide/guide_languages.rb).


def snippet(dt, flip, showingFace, sprite, face):
    # tag::game-development-java-004[]
    # in the card's per-frame animation; flip runs 0 -> 1 over ~0.4s
    flip += dt * 5
    if flip >= 1:
        # Finish the animation: snap back to full width and stop. Without
        # this, abs(1 - 2 * flip) keeps climbing past 1 and the card grows
        # wider on every later frame instead of settling.
        sprite.setImage(face)
        sprite.setScale(1.0, 1.0)
        return
    sx = abs(1.0 - 2.0 * flip)   # 1 -> 0 -> 1
    if flip >= 0.5 and not showingFace:
        showingFace = True
        sprite.setImage(face)     # swap sides while the card is edge-on
    sprite.setScale(max(0.05, sx), 1.0)
    # end::game-development-java-004[]
