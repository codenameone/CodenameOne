# Platformer Gallery

Four games built on one engine, `com.codename1.gaming.platformer`. They
share the simulation, the camera, the renderer and the tools. What changes
between them is their data and a few game-specific classes. Ledge
(`scripts/ledge`) is the fifth game, a full template with a backend.

| Game | Genre | What it shows of the engine |
|---|---|---|
| **Hollowdeep** (`hd_`) | Metroidvania | A connected map of rooms, a custom `Relic` entity through `EntityFactory`, relics in `GameRules` counters, a gate that opens when you shoot its sentry (`opens`), an eight-way gun, swimming and ladders, a camera locked to the current room, and a minimap |
| **Skyline Sprint** (`ss_`) | Auto-runner, portrait | A city generated from a seed (`City`), one-button input, distance kept in a counter, the run ends on the first hit (`endGame`), `setMinVisibleColumns` for a phone held upright |
| **Cliffside** (`cs_`) | 2.5D | `setDepth` turns the same tile level into perspective 3D, `setDepthTextures` puts the game's tile art on the blocks, `PlatformModels` swaps sprites for skinned glTF models (KayKit, CC0), plus springs, crumbling ledges and a key and door |
| **Crate Duo** (`cd_`) | Two-player co-op puzzle | `"players": 2`, a camera that frames both players, `InputMapper.forPlayer` splitting one keyboard or two gamepads, `PushBlock` crates holding `Switch` plates, and a win rule that needs both players at the flag |

Each game plays on a phone (portrait or landscape, with touch controls), a
tablet, a desktop window (keyboard or gamepad) and the web. The layout
adapts live to rotation and window resizing.

## Run

```bash
mvn install -DskipTests
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
# jump straight into one game, or watch its recorded demo:
#   -Dgallery.game=hollowdeep  -Dgallery.demo=true
```

## Levels, demos and proof

- `tools/make-levels.py` draws the hand-built levels as rows of tile
  characters and writes `<prefix>_level.json`. Skyline Sprint has no level
  file because `City` builds one from a seed.
- `<prefix>_demo.txt` is the attract-mode run, an `InputLog` encoding with
  one line per player. The single-player demos were found by the engine's
  `Solver`, which proves the level can be finished. Hollowdeep's search counts
  relics as progress (`Solver.setProgress`). Skyline's may only hold right
  and choose to jump (`setChords`). Crate Duo's two-player run is scripted.
- `TourTest` plays every demo to the end on the simulator and photographs
  it. A level edit that breaks a demo fails the tour.

## Art

- `tools/art_hollowdeep_skyline.py` and `tools/art_duo_cliffside.py` draw
  every sprite, tile and backdrop with Pillow and nothing else.
- `tools/pack-models.py` packs the KayKit glTF characters, keeping only the
  clips the game uses.
- Hero sheets are Aseprite JSON plus a PNG, read by `SheetImport`. Tags name
  movement states (`idle`, `run`, `jump`, ...). Any Aseprite export works the
  same way.
- The sounds are Ledge's (`scripts/ledge/tools/make-art.py`).

Everything here is MIT-0 (see `LICENSE`). The fonts are OFL and the models
are CC0.
