# Platformer Art Reference

How the Ledge template's art is made and how to change it. Engine: `platformer.md`.

## Everything comes from one script

`tools/make-art.py` draws every image and synthesises every sound from shapes and
envelopes (Pillow only). It is the template's stand-in for an asset store: to change
the look, edit a palette, a pose or an envelope and run it again.

```bash
python3 tools/make-art.py            # everything, about a second
python3 tools/make-art.py actors     # one group: tiles, actors, items, backdrops, ui, sfx
```

Output goes to `common/src/main/resources`. `play/LedgeArt.java` is the only class
that knows file names; the engine asks it through `PlatformArt`.

## Conventions the game relies on

- 4 art pixels per world pixel: a 16 px tile is a 64 px cell.
- `tiles_<theme>.png`: an 8 x 4 atlas of 64 px cells. 0-15 solid ground chosen by
  which sides are open (bit 1 top, 2 right, 4 bottom, 8 left), 16-21 the six slopes
  in `Tile` order, 22-25 one-way ledges (middle, left end, right end, both), 26
  ladder, 27 spikes, 28 water surface, 29 water.
- Actor sheets (`hero.png`, `enemy_<kind>.png`): one row of equal frames, facing
  right, feet on the bottom edge, centred. The hero's frame order is
  `HERO_FRAMES` in the script; `PlatformView` flips for left.
- Items (`item_*.png`, `shot_*.png`) are centred on the item's rectangle.
- `bg_<theme>_<n>.png`: parallax backdrops, 0 farthest, tiling horizontally; the
  top-left pixel of layer 0 is also the sky colour the view clears to.

## Common edits

- **Recolour a world**: change its entry in `THEMES`.
- **New world**: a `THEMES` entry plus a branch in `make_backdrops`; use the theme
  name in level headers.
- **New enemy**: a `draw_<kind>` function and a line in `make_actors`, a sketch
  letter in `LevelSketch`, and a brain (`walker`, `chase`, `hopper`, `flyer`,
  `turret`, `boss`).
- **Hand-drawn art**: keep file names and sizes above and drop the files in.
- **Sounds**: `make_sfx` builds each `sfx_*.wav` from oscillators and envelopes;
  the game plays them by name (`Sfx.play("jump")`).

## Character sheets from anywhere

Any tool that exports Aseprite's JSON (Aseprite itself, LibreSprite, TexturePacker's
Aseprite format, or a script like the gallery's) works: one equal-size frame per cell,
untrimmed, tags named after movement states. Check a sheet before shipping it:

```bash
python3 tools/sheet-check.py            # platformer-gallery: every *_hero*.json
```

It fails on frames outside the image, trimmed or rotated frames, unknown tag names,
missing idle/jump/run-or-walk, and frames no tag plays. `tools/make-art.py` in the
gallery redraws every game's art and ends with this check.

## Image-model prompts (if replacing the procedural art)

Ask for a transparent PNG, side view, flat shading with a dark outline, the subject
facing right, standing on the bottom edge, on a canvas that is a multiple of 64 px.
For tiles ask for a seamless 64 px square and cut the 16 edge variants from one
base texture. Run the game and look at a level after every change; the e2e test
(`./run-e2e.sh`) saves screenshots to `target/e2e-shots`.
