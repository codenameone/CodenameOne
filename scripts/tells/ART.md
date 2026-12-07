# Tells art, sound and type

Tells ships no pictures. The felt, the rail, the wall and its neon sign, all
52 card faces, the card backs, the clay chips, the dealer button and every
player's token are painted by the app at start-up, in
`common/src/main/java/com/codenameone/examples/tells/play/Paint.java`, and
handed to the GPU as textures. The chips are a cylinder built in code
(`ChipMesh`); the smoke, the dust in the light and the coin bursts are
particle emitters. The type is the platform's own (`native:Main*`), so every
phone renders it with the font its users already read.

Nothing is downloaded, traced or recorded. The two files that are not
painted at start-up are made by scripts in `tools`:

| What | Made by |
|---|---|
| The app icon, `common/icon.png`: a clay chip with an eye at its centre | `tools/make-icon.py` (Pillow) |
| The sounds, `common/src/main/resources/sfx_*.wav`: a card dealt, a card snapped face up, chips, the pot bell, a tomato | `tools/make-sfx.py` (standard library only) |

## Re-skinning

- **Colours.** The palette is in two places that must agree: the tokens at the
  top of `common/src/main/css/theme.css` (every screen and overlay) and the
  constants at the top of `play/Art.java` (what is painted: the HUD, the cards,
  the table). Each venue's felt, rail, wall and neon are in `play/Venue.java`.
- **Characters.** `play/Cast.java` holds each one's name, playing style,
  colours and what they say. `Paint.token` draws each one's seat token.
- **Cards.** `Paint.face` and `Paint.back`; the shop's card backs are the
  styles `Paint.back` knows by id.
- **Sounds.** Change an envelope in `tools/make-sfx.py` and run it again, or
  replace the `.wav` files in `common/src/main/resources` with recordings,
  keeping their names (`play/Sfx.java` lists them).
- **Icon.** `tools/make-icon.py`, or replace `common/icon.png` with your own
  512 by 512 artwork.
