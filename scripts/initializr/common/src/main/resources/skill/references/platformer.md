# Platformer Engine Reference (`com.codename1.gaming.platformer`)

A deterministic 2D / 2.5D platformer engine in core: character controller, abilities,
enemies, interactables, a JSON level format, and input recording that replays
bit-for-bit on the server. The Ledge template (`scripts/ledge`) is the full game
built on it. Levels: `platformer-levels.md`. Art: `platformer-art.md`.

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

`Health` gives hit points and invulnerability frames; `world.setLives(n)` limits
retries. `WorldEvent`s (cleared every step) report jumps, pickups, damage, deaths
(`detail` is the actor kind, e.g. `"hero"`), checkpoints and the finish.

## Rules that keep it working on every port

- Java 5 / CLDC API only in core code; no reflection, no `clone()`.
- Simulation code: ints only, iterate lists by index (no iterator garbage per tick).
- Feed the same `seed` to client and server; Ledge caps seeds at 52 bits because a
  seed travels as a JSON number.
