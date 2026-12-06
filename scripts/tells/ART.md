# Tells art, sound and type

Tells ships no pictures. The felt, the rail, the wall and its neon sign, all
52 card faces, the card backs, the clay chips, the dealer button and every
character's portrait are painted by the app at start-up, in
`common/src/main/java/com/codenameone/examples/tells/play/Paint.java`, and
handed to the GPU as textures. The chips are a cylinder built in code
(`ChipMesh`); the smoke, the dust in the light and the coin bursts are
particle emitters. The type is the platform's own (`native:Main*`), so every
phone renders it with the font its users already read.

Everything that came from somewhere else is listed here.

| What | Source | Author | Licence |
|---|---|---|---|
| Chips, deal, splashes, hit, bell, spring, burst (`sfx_*.wav` except the flips) | 100 CC0 SFX | rubberduck (opengameart.org/content/100-cc0-sfx) | CC0 1.0 |
| Card turns (`sfx_flip.wav`, `sfx_flip2.wav`) | 10 Book Page Flips | StarNinjas (opengameart.org/content/10-book-page-flips) | CC0 1.0 |
| The app icon (`common/icon.png`) | this project | this project | as the sample |

CC0 asks for no credit. We give it anyway.

## Re-skinning

- **Colours.** The palette is in two places that must agree: the tokens at the
  top of `common/src/main/css/theme.css` (every screen and sheet) and the
  constants at the top of `play/Art.java` (what is painted: the HUD, the cards,
  the table). Each venue's felt, rail, wall and neon are in `play/Venue.java`.
- **Characters.** `play/Cast.java` holds each one's name, playing style,
  colours, headwear and prop, and what they say. `Paint.portrait` draws them.
- **Cards.** `Paint.face` and `Paint.back`; the shop's card backs are the
  styles `Paint.back` knows by id.
- **Sounds.** Replace the `.wav` files in `common/src/main/resources`, keeping
  their names (`play/Sfx.java` lists them).
