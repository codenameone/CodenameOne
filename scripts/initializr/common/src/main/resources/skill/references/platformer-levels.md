# Platformer Levels Reference

How to write, generate and prove levels for `com.codename1.gaming.platformer`
(`LevelData`), and the sketch format the Ledge template uses. Engine API:
`platformer.md`.

## Level JSON

```json
{
  "name": "First steps", "tileSize": 16,
  "tiles": ["#..............#", "#.........====.#", "#.....H........#", "#.....H..../####", "################"],
  "spawn": [1, 3], "goal": [14, 2, 1, 1],
  "platforms": [{"path": [[3, 2], [8, 2]], "w": 2, "speed": 0.75, "pause": 30}],
  "abilities": ["move", "ladder", "walljump", "jump", "crouch", "dash"],
  "tuning": {"maxJumps": 2},
  "health": 3,
  "entities": [{"type": "coin", "at": [5, 1]}, {"type": "enemy", "kind": "slime", "brain": "walker", "at": [9, 3]}]
}
```

Positions and sizes are in tiles, speeds in pixels per tick; decimals are read
exactly (no float). Row 0 is the top. Without `health` one hit kills; without
`lives` retries are unlimited.

| Tile | Meaning |
|---|---|
| `.` | empty |
| `#` | solid |
| `=` | one-way ledge (stand on top, jump up through, down+jump drops) |
| `/` `\` (or `r` `f`) | 45 degree slope up / down to the right |
| `a b` / `c d` | 22.5 degree rise / fall, two tiles each |
| `H` | ladder |
| `^` | hazard (spikes) |
| `~` | water |

Entity `type`s: `coin`, `gem`, `heart`, `life`, `key`/`powerup` (`name`), `spring`
(`power`), `checkpoint`, `door` (`key`, `h`), `gate` (`channel`, `w`, `h`,
`inverted`), `lever`/`plate` (`channel`), `crumble` (`w`, `delay`, `respawn`),
`enemy` (`kind`, `brain`, `hp`, `damage`, `speed`, `range`, `stompable`, `opens`).

Limits (`LevelData`): at most 4096 columns, 512 rows, 2048 entities, 256 platforms
-- a published level's replay cost on the server stays bounded.

## Ledge sketches (`levels/src/*.sketch`)

Easiest for people and models: a JSON header, a line `---`, then 16 rows of tiles
with things drawn as letters (each leaves an empty cell):

```
{"name": "Thornwood", "theme": "meadow", "par": 75, "health": 3,
 "abilities": ["move", "ladder", "walljump", "jump", "crouch", "dash"], "tuning": {"maxJumps": 2}}
---
....................
.......ooo......X...
.S........=====.###.
#####..#######^^####
```

```
S spawn     X goal       C checkpoint  o coin     * gem      h heart
1 life      k key        D door (2 tall, needs a key)        s spring
% crumble   L lever      P plate        | gate (channel 1, 3 tall)
e slime     w beetle     B brute        T turret   F frog     V bat
Z boss      J jetpack    G glide
```

Themes: `meadow`, `cavern`, `foundry`, `sky` (drawn 2.5D), `forge`. Exactly one `S`
and one `X`. `LevelSketch.compile(text)` (shared, runs on device and server) and
`tools/sketch.py` produce the same JSON.

## Design rules that make levels fair

- Teach, then test: introduce a hazard where failing is cheap before combining it.
- With `maxJumps: 2`, a gap of up to 5 tiles is a jump; climbs of 3 tiles need a
  double jump. Leave a solid tile to land on after every gap.
- Put a checkpoint (`C`) before each hard section and after every long climb.
- One gem per level, off the main path; coins in arcs that show the jump.
- Par (seconds) ~ 1.3 x the solver route's time.

## Prove it can be finished (always do this)

Never ship or publish a level a solver has not finished:

```bash
python3 tools/sketch.py levels/src/2-4.sketch > levels/2-4.json
mvn -pl shared,backend -Dcodename1.platform=backend test -Dtest=LevelsTest -Dledge.record=2-4
python3 tools/pack-levels.py         # writes LevelPack.java; --check in CI
```

The recorder runs `Solver` (a search over the real simulation) and writes
`levels/demo/2-4.log` only if the route finishes on every test seed. That log is the
level's attract-mode demo, its regression test and its first ghost. If the solver
finds nothing, simplify the level (narrower gaps, a checkpoint, an extra ledge).

The solver is in core: `new Solver(level, seed, searchSeed)`, `setMaxTicks(n)`,
`solve(budgetTicks)` returns an `InputLog` or null (`getClosest()` is the inputs of the run that got furthest).
Games with their own controls give it `setChords(int[])` (the input combinations worth
trying), `setWorlds(Worlds)` (build the world with your `EntityFactory`/`GameRules`)
and `setProgress(Progress)` (what "closer to winning" means, e.g. relics collected).
Run it off the EDT. Levels drawn in Tiled go through `TiledImport` first, then the solver.

Ledge in code: `LevelGenerator.check(sketch, budgetTicks)` returns the route or null;
`LevelGenerator.solvable(request, seed, budget)` builds a proven level from words.

## Generating levels with a model

Ledge's server (`ai/LevelAi`) asks a model for a sketch, runs `LevelGenerator.check`
on the reply, and falls back to `LevelGenerator.solvable` if the model's level fails.
When writing a sketch yourself, follow the format exactly: a JSON header, `---`,
16 rows of equal length, no code fences.
