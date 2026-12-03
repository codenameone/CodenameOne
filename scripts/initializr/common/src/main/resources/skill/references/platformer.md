# Platformer Engine Reference (`com.codename1.gaming.platformer`)

A deterministic 2D / 2.5D platformer engine in core: character controller, abilities,
enemies, interactables, a JSON level format, and input recording that replays
bit-for-bit on the server. The Ledge template (`scripts/ledge`) is the full game
built on it; `scripts/platformer-gallery` holds four more games of different genres
(Metroidvania, auto-runner, two-player co-op puzzle, 2.5D with glTF models) and a
Workshop showing each tool live. Levels: `platformer-levels.md`. Art: `platformer-art.md`.

## The two halves

- **Simulation** (`com.codename1.gaming.platformer`): no UI, no float, no clock.
  Positions/speeds are 16.16 fixed point ints (`Fx`), 60 ticks a second, randomness
  only from the world's seeded `Rng`. The same level + seed + input gives the same
  `PlatformWorld.hash()` on every device and on the backend.
- **Presentation** (`...platformer.view`): `PlatformView extends GameView` draws a
  world (parallax, sprite animation, particles, shake, interpolation between ticks,
  optional 2.5D) and feeds it input.

Never put presentation state (floats, `System.currentTimeMillis`, `Math.random`)
into simulation code: it breaks server replay.

## Minimal game

```java
LevelData level = LevelData.parse(json);          // throws IllegalArgumentException
PlatformWorld world = level.createWorld(seed);
PlatformView view = new PlatformView(world, new ProceduralArt(level.getTileSize())); // or your PlatformArt
view.setVisibleRows(11.5);
form.add(BorderLayout.CENTER, view);
view.start();
```

`PlatformView` maps keys, gamepad and its `TouchControls` to `Input` bits via an
`InputMapper` (arrows/WASD, Space jump, Z dash, X fire). Override `onTick(int input)`
for HUD updates and `onEvent(WorldEvent e)` for sounds (`PICKUP`, `DEATH`, `JUMP`, ...).
`addBackground(image, factor, y)` adds a parallax layer; `setDepth(true)` draws 2.5D.

## Input, recording, replay

`Input` bits: `LEFT RIGHT UP DOWN JUMP RUN DASH FIRE ACTIVATE ALT`. One int per tick.

```java
InputLog log = new InputLog();          // record: log.add(bits) every tick
String wire = log.encode();             // run-length text, small
Replay.Result r = Replay.run(level, seed, InputLog.decode(wire, maxTicks));
r.isComplete(); r.getTicks(); r.getDeaths(); r.getHash();
```

Use `PlatformView.setInputSource(...)` to record (Ledge's `LedgeView` does this) or
to drive the hero from a recorded log (attract mode, replays). `addGhost(world,
inputs, alpha)` races a recorded run beside the live one; `getGhostWorlds()` lets a
HUD compute the gap.

**Server verification**: mark nothing yourself -- the simulation classes are
already shared with the backend. On the server, rebuild the world from the level
and the seed you issued and call `Replay.run`; store the replay's ticks/score, never
the client's. Bound the log length and tick count before decoding.

## Actors and abilities

An `Actor` has a `Body` (kinematic box: slopes, one-way ledges, steps, riding moving
platforms) and an ordered list of `Ability` objects processed each tick:

| Name | Class | Notes |
|---|---|---|
| `move` | `MoveAbility` | walk/run, acceleration |
| `jump` | `JumpAbility` | coyote time, buffered press, variable height, multi-jump, drop through `=` with down+jump |
| `crouch` | `CrouchAbility` | |
| `ladder` | `LadderAbility` | `H` tiles |
| `walljump` | `WallJumpAbility` | wall slide + jump |
| `dash` | `DashAbility` | |
| `jetpack`, `glide`, `swim`, `fly`, `look` | ... | power-ups / special |
| `weapon`, `sword` | `WeaponAbility` | projectile or melee |

A level lists the hero's abilities in processing order; `PlatformWorld.enableAbility`
turns one on at run time (a power-up). Custom ability: extend `Ability`, implement
`process(Actor, PlatformWorld)`, keep all state in ints, and include it in
`hashState` so replays detect divergence.

Tuning keys (level `"tuning"`): `walkSpeed runSpeed jumpSpeed maxJumps gravity
maxFall coyoteTicks bufferTicks climbSpeed wallSlide dashSpeed dashTicks
fireCooldown automaticFire shotGravity`.

## Enemies and things

Entities come from the level's `entities` (see `platformer-levels.md`): pickups,
`Spring`, `Checkpoint`, `Door`/keys, `Gate` + `Switch` (lever/plate channels),
`CrumbleBlock`, `MovingPlatform`, and `enemy` with an `AIBrain` (`walker`, `chase`,
`hopper`, `flyer`, `turret`, `boss`). Unknown types go to an `EntityFactory` passed
to `createWorld(seed, factory)`.

`HitPoints` gives hit points and invulnerability frames; `world.setLives(n)` limits
retries. `WorldEvent`s (cleared every step) report jumps, pickups, damage, deaths
(`detail` is the actor kind, e.g. `"hero"`), checkpoints and the finish.

## Making it your game, not Ledge

Nothing genre-specific is hard-wired; a game supplies it:

- **`GameRules`** (`world.setRules(r)`): `onStart`, `onStep` (per tick), `reachesGoal(world,
  actor)` (default: the player touching the goal rectangle) and `onDeath` (return true to
  handle it yourself). An auto-runner ends on distance, a co-op game when *both* heroes are
  home, a Metroidvania keeps its portal sealed until every relic is found.
  `world.endGame()` finishes from code.
- **Counters**: `getCounter/setCounter/addCounter(index, ...)` -- game-defined int slots that
  are hashed and replayed, instead of per-game fields in the engine.
- **`EntityFactory`**: your own entity types from the level JSON, no engine edit.
- **Two players on one screen**: `world.step(int[] inputs)`, `view.setPlayerMappers(
  InputMapper.forPlayer(0), InputMapper.forPlayer(1))`, `view.setFrameAllPlayers(true)`.
- **Camera**: `setVisibleRows`, `setMinVisibleColumns` (portrait phones), `setZoom`;
  The follow mode of `GameCamera` (`view.getCamera()`) has dead zone, look-ahead, bounds and shake.
- **Weapons**: projectile, melee, hitscan, 8-way aim, ammo (`WeaponAbility`, tuning keys).
- **2.5D**: `setDepth(true)`, `setDepthLook(fov, tilt, blockDepth)`, `setDepthTextures(...)`;
  `setModels(PlatformModels)` draws actors as skinned glTF models (`model`, `clip`, `height`
  per actor) instead of billboards. The simulation is identical in 2D and 2.5D.
- **Gamepad**: `Gamepads` reports pads; `InputMapper` maps d-pad, A jump, B dash, X fire,
  Y activate, RB run, LB alt. Hide `TouchControls` while `Gamepads.isAnyConnected()`.

## Importing assets

- **Aseprite sheets**: `SheetImport.read(image, json)` -- tags named after states
  (`idle run jump fall crouch climb wall dash hurt ...`, `SheetImport.stateFor`) become
  `getSheet()` + `getAnimator()`; frame durations are honoured.
- **Tiled maps**: `TiledImport.toLevelJson(tmjText)` -> level JSON. Tile property
  `collision` = `solid`, `oneway`, `slope_up`, `slope_down`, `ladder`, `hazard` or `water`; objects `spawn`, `goal`,
  `coin`, `enemy` (`brain`, `kind`); map properties `name`, `abilities`, `lives`.
- **glTF**: load with `GltfScene`, hand `AnimatedModel`s to `PlatformModels`.
- **No art yet**: `ProceduralArt(tileSize)` draws everything; `setPalette(ground, top, accent)`.

## Rules that keep it working on every port

- Java 5 / CLDC API only in core code; no reflection, no `clone()`.
- Simulation code: ints only, iterate lists by index (no iterator garbage per tick).
- Feed the same `seed` to client and server; Ledge caps seeds at 52 bits because a
  seed travels as a JSON number.
