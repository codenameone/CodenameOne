# Ledge art, sound and type

Every picture and every sound in Ledge is made by one script,
`tools/make-art.py`, from shapes and synthesis. Nothing is downloaded, traced or
sampled, so the look is this project's own and it can be re-tuned by editing
a palette, a pose or an envelope and running the script again.

| What | Files | Made by |
|---|---|---|
| Five tile sets, auto-tiled by which sides are open | `tiles_<theme>.png` | `make_tiles` |
| Moving platforms | `platform_<theme>.png` | `make_tiles` |
| The hero, 18 poses | `hero.png` | `make_actors` |
| Seven enemies, from slime to the forge golem | `enemy_*.png` | `make_actors` |
| Coins, gems, hearts, keys, springs, doors, gates, levers, plates, crumbling blocks, power-ups, the goal portal, shots | `item_*.png`, `shot_*.png` | `make_items` |
| Three parallax layers per world | `bg_<theme>_<n>.png` | `make_backdrops` |
| App icon and particle spark | `ledge_icon.png`, `fx_spark.png` | `make_ui` |
| Nineteen sound effects | `sfx_*.wav` | `make_sfx` |

The one thing that came from somewhere else is the type: **Lilita One** by Juan
Montoreano, under the SIL Open Font License 1.1, from Google Fonts. Its licence
is beside the font in `common/src/main/css/fonts/OFL.txt`.

## Re-making or re-skinning

```bash
python3 tools/make-art.py            # everything, about a second
python3 tools/make-art.py actors     # one group: tiles, actors, items, backdrops, ui, sfx
```

It needs Pillow and nothing else. The conventions the game reads -- the atlas
layout, the frame order of `hero.png`, which way a sheet faces -- are listed at
the top of the script and in `play/LedgeArt.java`, which is the only class that
knows file names. A new theme is a new entry in `THEMES` plus a backdrop branch;
a new enemy is a `draw_<kind>` function and a line in `make_actors`. The
`platformer-art` skill walks a language model through the same edits.

To drop in hand-drawn art instead, keep the file names and sizes: tiles are 64
art pixels (4 per world pixel), actor frames stand on their bottom edge and face
right.
