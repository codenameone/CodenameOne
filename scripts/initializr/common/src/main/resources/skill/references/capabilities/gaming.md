# com.codename1.gaming

Public API in `com.codename1.gaming` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AABB |  | com.codename1.gaming.physics.box2d.collision.AABB | An axis-aligned bounding box. | 
Abilities |  | com.codename1.gaming.platformer.Abilities | Creates the stock abilities by name, as level files, power-ups and the editor refer to them. | 
Ability |  | com.codename1.gaming.platformer.Ability | One thing a Actor can do -- walk, jump, dash, climb -- as a small, separately tunable unit, in the manner of Corgi Engine's character abilities. | 
Actor |  | com.codename1.gaming.platformer.Actor | A player or an enemy: a Body driven by an ordered list of Abilitys. | 
ActorAnimator |  | com.codename1.gaming.platformer.view.ActorAnimator | Chooses an Actor's animation frame from its MovementState: the presentation half of Corgi Engine's animator parameters. | 
AIBrain |  | com.codename1.gaming.platformer.AIBrain | Enemy behaviour as a small state machine of actions and decisions, after Corgi Engine's AI Brain. | 
AnimatedModel |  | com.codename1.gaming.AnimatedModel | One posed, animated instance of a GltfScene: a character, a creature, a door that swings. | 
AnimatedSprite |  | com.codename1.gaming.AnimatedSprite | A Sprite that cycles through a sequence of frames over time. | 
AssetCatalog |  | com.codename1.gaming.level.AssetCatalog | The registry that turns an GameElement#getAssetId() into something a LevelRealizer can draw. | 
AssetDef |  | com.codename1.gaming.level.AssetDef | The definition of one placeable asset in an AssetPack: the template a placed GameElement references through its GameElement#getAssetId(). | 
AssetPack |  | com.codename1.gaming.level.AssetPack | A themed collection of AssetDefs -- the editor's "Platformer", "Top-Down RPG" or "Board & Card" pack. | 
BlockEntity |  | com.codename1.gaming.platformer.BlockEntity | Base for entities that are made of solid tiles which come and go: doors, gates and crumbling blocks. | 
Body |  | com.codename1.gaming.physics.box2d.dynamics.Body | A rigid body. | 
Body |  | com.codename1.gaming.platformer.Body | A kinematic box that moves through a TileGrid: the platformer's collision controller. | 
BodyDef |  | com.codename1.gaming.physics.box2d.dynamics.BodyDef | A body definition holds all the data needed to construct a rigid body. | 
BodyType |  | com.codename1.gaming.physics.BodyType | The kind of a PhysicsBody. | 
BodyType |  | com.codename1.gaming.physics.box2d.dynamics.BodyType | The body type. | 
BroadPhase |  | com.codename1.gaming.physics.box2d.collision.broadphase.BroadPhase | The broad-phase is used for computing pairs and performing volume queries and ray casts. | 
BroadPhaseStrategy |  | com.codename1.gaming.physics.box2d.collision.broadphase.BroadPhaseStrategy | (interface) | 
ChainAndCircleContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ChainAndCircleContact | (class) | 
ChainAndPolygonContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ChainAndPolygonContact | (class) | 
ChainShape |  | com.codename1.gaming.physics.box2d.collision.shapes.ChainShape | A chain shape is a free form sequence of line segments. | 
Checkpoint |  | com.codename1.gaming.platformer.Checkpoint | A checkpoint: touching it moves the player's respawn point here. | 
ChunkProvider |  | com.codename1.gaming.level.ChunkProvider | Supplies and persists TerrainChunks for a StreamingTerrain. | 
CircleContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.CircleContact | (class) | 
CircleShape |  | com.codename1.gaming.physics.box2d.collision.shapes.CircleShape | A circle shape. | 
CircleStack |  | com.codename1.gaming.physics.box2d.pooling.normal.CircleStack | (class) | 
Collision |  | com.codename1.gaming.physics.box2d.collision.Collision | Functions used for computing contact points, distance queries, and TOI queries. | 
Color3f |  | com.codename1.gaming.physics.box2d.common.Color3f | Similar to javax.vecmath.Color3f holder | 
com.codename1.gaming |  | com.codename1.gaming | Game oriented APIs for Codename One. | 
com.codename1.gaming.level |  | com.codename1.gaming.level | The saved-level / map model behind the Codename One game builder. | 
com.codename1.gaming.physics |  | com.codename1.gaming.physics | 2D rigid body physics for Codename One games. | 
com.codename1.gaming.physics.box2d.callbacks |  | com.codename1.gaming.physics.box2d.callbacks | Listener and callback interfaces for the box2d physics engine (contact, query, ray cast and debug draw callbacks). | 
com.codename1.gaming.physics.box2d.collision |  | com.codename1.gaming.physics.box2d.collision | Collision detection primitives (AABBs, manifolds, distance and time of impact queries) for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.collision.broadphase |  | com.codename1.gaming.physics.box2d.collision.broadphase | Broad phase collision detection (dynamic tree and pair management) for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.collision.shapes |  | com.codename1.gaming.physics.box2d.collision.shapes | Collision shape definitions (circle, polygon, edge and chain) for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.common |  | com.codename1.gaming.physics.box2d.common | Math and utility types (vectors, matrices, transforms and engine settings) shared across the box2d physics engine. | 
com.codename1.gaming.physics.box2d.dynamics |  | com.codename1.gaming.physics.box2d.dynamics | Rigid body dynamics core (world, bodies, fixtures and the constraint solver) for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.dynamics.contacts |  | com.codename1.gaming.physics.box2d.dynamics.contacts | Contact constraints and contact solving for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.dynamics.joints |  | com.codename1.gaming.physics.box2d.dynamics.joints | Joint constraints (revolute, prismatic, distance, weld and others) for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.pooling |  | com.codename1.gaming.physics.box2d.pooling | Object pooling abstractions used to avoid allocations in the box2d physics engine. | 
com.codename1.gaming.physics.box2d.pooling.arrays |  | com.codename1.gaming.physics.box2d.pooling.arrays | Pooled reusable arrays used by the box2d physics engine. | 
com.codename1.gaming.physics.box2d.pooling.normal |  | com.codename1.gaming.physics.box2d.pooling.normal | Default object pool implementations for the box2d physics engine. | 
com.codename1.gaming.physics.box2d.pooling.stacks |  | com.codename1.gaming.physics.box2d.pooling.stacks | Stack based object pools used by the box2d physics engine. | 
com.codename1.gaming.platformer |  | com.codename1.gaming.platformer | A deterministic 2D platformer engine: the character controller, abilities and level model behind the Ledge template, in the spirit of Unity's Corgi Engine. | 
com.codename1.gaming.platformer.view |  | com.codename1.gaming.platformer.view | Draws and plays a com.codename1.gaming.platformer.PlatformWorld: the client half of the platformer engine. | 
ConstantVolumeJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.ConstantVolumeJoint | (class) | 
ConstantVolumeJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.ConstantVolumeJointDef | Definition for a ConstantVolumeJoint, which connects a group a bodies together so they maintain a constant volume within them. | 
Contact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.Contact | The class manages contact between two shapes. | 
ContactCreator |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactCreator | (interface) | 
ContactEdge |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactEdge | A contact edge is used to connect bodies and contacts together in a contact graph where each body is a node and each contact is an edge. | 
ContactFilter |  | com.codename1.gaming.physics.ContactFilter | Decides, step by step, whether two touching bodies in a PhysicsWorld push on each other. | 
ContactFilter |  | com.codename1.gaming.physics.box2d.callbacks.ContactFilter | Implement this class to provide collision filtering. | 
ContactID |  | com.codename1.gaming.physics.box2d.collision.ContactID | Contact ids to facilitate warm starting. | 
ContactImpulse |  | com.codename1.gaming.physics.box2d.callbacks.ContactImpulse | Contact impulses for reporting. | 
ContactListener |  | com.codename1.gaming.physics.ContactListener | Notified when bodies in a PhysicsWorld start and stop touching. | 
ContactListener |  | com.codename1.gaming.physics.box2d.callbacks.ContactListener | Implement this class to get contact information. | 
ContactManager |  | com.codename1.gaming.physics.box2d.dynamics.ContactManager | Delegate of World. | 
ContactPositionConstraint |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactPositionConstraint | (class) | 
ContactRegister |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactRegister | (class) | 
ContactSolver |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactSolver | (class) | 
ContactVelocityConstraint |  | com.codename1.gaming.physics.box2d.dynamics.contacts.ContactVelocityConstraint | (class) | 
CrouchAbility |  | com.codename1.gaming.platformer.CrouchAbility | Crouching and crawling: holding down on the ground shrinks the body to crouchHeight, keeping its feet in place. | 
CrumbleBlock |  | com.codename1.gaming.platformer.CrumbleBlock | A floor that gives way: delayTicks after the player first stands on it, its cells vanish, and they come back respawnTicks later (never, if 0). | 
DashAbility |  | com.codename1.gaming.platformer.DashAbility | A horizontal dash on Input#DASH: dashTicks at dashSpeed in the facing direction with gravity off, then a cooldownTicks wait. | 
DebugDraw |  | com.codename1.gaming.physics.box2d.callbacks.DebugDraw | Implement this abstract class to allow JBox2d to automatically draw your physics for debugging purposes. | 
DefaultWorldPool |  | com.codename1.gaming.physics.box2d.pooling.normal.DefaultWorldPool | Provides object pooling for all objects used in the engine. | 
DestructionListener |  | com.codename1.gaming.physics.box2d.callbacks.DestructionListener | Joints and fixtures are destroyed when their associated body is destroyed. | 
Distance |  | com.codename1.gaming.physics.box2d.collision.Distance | This is non-static for faster pooling. | 
DistanceInput |  | com.codename1.gaming.physics.box2d.collision.DistanceInput | Input for Distance. | 
DistanceJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.DistanceJoint | A distance joint constrains two points on two bodies to remain at a fixed distance from each other. | 
DistanceJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.DistanceJointDef | Distance joint definition. | 
DistanceOutput |  | com.codename1.gaming.physics.box2d.collision.DistanceOutput | Output for Distance. | 
Door |  | com.codename1.gaming.platformer.Door | A locked door: solid until the player touches it holding the key it names, which is used up. | 
DynamicIntStack |  | com.codename1.gaming.physics.box2d.pooling.stacks.DynamicIntStack | (class) | 
DynamicTree |  | com.codename1.gaming.physics.box2d.collision.broadphase.DynamicTree | A dynamic tree arranges data in a binary tree to accelerate queries such as volume queries and ray casts. | 
DynamicTreeNode |  | com.codename1.gaming.physics.box2d.collision.broadphase.DynamicTreeNode | (class) | 
EdgeAndCircleContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.EdgeAndCircleContact | (class) | 
EdgeAndPolygonContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.EdgeAndPolygonContact | (class) | 
EdgeShape |  | com.codename1.gaming.physics.box2d.collision.shapes.EdgeShape | A line segment (edge) shape. | 
EntityFactory |  | com.codename1.gaming.platformer.EntityFactory | Creates a game's own entity types from level JSON, for types LevelData does not know. | 
Feedback |  | com.codename1.gaming.platformer.view.Feedback | "Juice": what the player sees and hears when something happens, chosen per WorldEvent type -- the role of Corgi Engine's MMFeedbacks. | 
Filter |  | com.codename1.gaming.physics.box2d.dynamics.Filter | This holds contact filtering data. | 
Fixture |  | com.codename1.gaming.physics.box2d.dynamics.Fixture | A fixture is used to attach a shape to a body for collision detection. | 
FixtureDef |  | com.codename1.gaming.physics.box2d.dynamics.FixtureDef | A fixture definition is used to create a fixture. | 
FixtureProxy |  | com.codename1.gaming.physics.box2d.dynamics.FixtureProxy | This proxy is used internally to connect fixtures to the broad-phase. | 
FloatArray |  | com.codename1.gaming.physics.box2d.pooling.arrays.FloatArray | Not thread safe float[] pooling. | 
FlyAbility |  | com.codename1.gaming.platformer.FlyAbility | Free flight with no gravity, steered on both axes, for bats, ghosts and drones (and a debug camera hero). | 
FrictionJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.FrictionJoint | (class) | 
FrictionJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.FrictionJointDef | Friction joint definition. | 
Fx |  | com.codename1.gaming.platformer.Fx | 16.16 fixed-point arithmetic for the platformer simulation. | 
GameCamera |  | com.codename1.gaming.GameCamera | The camera a GameView renders through. | 
GameElement |  | com.codename1.gaming.level.GameElement | A single placed thing in a GameLevel -- pure authoring data, deliberately *not* a com.codename1.gaming.Sprite. | 
GameInput |  | com.codename1.gaming.GameInput | Pollable snapshot of keyboard and pointer state for a GameView. | 
GameLevel |  | com.codename1.gaming.level.GameLevel | A saved, mode-aware game level or map: the data the visual editor writes and the runtime loads, deliberately decoupled from how it is drawn. | 
GameLevelImport |  | com.codename1.gaming.platformer.view.GameLevelImport | Turns a GameLevel -- what the game builder and com.codename1.gaming.level author -- into a platformer LevelData. | 
Gamepad |  | com.codename1.gaming.Gamepad | One connected game controller. | 
GamepadListener |  | com.codename1.gaming.GamepadListener | Told about controllers coming and going and about their buttons. | 
Gamepads |  | com.codename1.gaming.Gamepads | The connected game controllers. | 
GameRules |  | com.codename1.gaming.platformer.GameRules | A game's own rules over a PlatformWorld: when it is won, when it is lost, what happens when an actor dies and what is checked every tick. | 
GameSceneView |  | com.codename1.gaming.level.GameSceneView | A turnkey GameView that plays a GameLevel: it wires the whole lifecycle so a generated game scene can be a thin subclass that only adds behavior. | 
GameServices | Game Center, Play Games, leaderboards, achievements | com.codename1.gaming.GameServices | The gaming platform the application runs under: achievements, stats, cloud saves, the signed in player and their presence. | 
GameServicesBackend |  | com.codename1.gaming.GameServicesBackend | The platform side of GameServices: Steam, and later Game Center, Google Play Games or Xbox Live. | 
GameServicesListener |  | com.codename1.gaming.GameServicesListener | Told when the gaming platform's own interface (the Steam overlay) opens over the game or closes. | 
GameView | game loop, game engine, SpriteKit, libGDX, Flame, Unity-like 2D, game canvas | com.codename1.gaming.GameView | A GPU accelerated game surface: a com.codename1.gpu.RenderView that hosts a SpriteRenderer over a Scene and calls your #update(double) once per frame. | references/games.md
GameWorld |  | com.codename1.gaming.level.GameWorld | A large game space made of linked Regions, streamed in and out around the player so the world can exceed memory while transitions stay seamless. | 
Gate |  | com.codename1.gaming.platformer.Gate | A gate wired to a channel: open while the channel is on (or off, when inverted). | 
GearJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.GearJoint | A gear joint is used to connect two joints together. | 
GearJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.GearJointDef | Gear joint definition. | 
GlideAbility |  | com.codename1.gaming.platformer.GlideAbility | Gliding: holding Input#ALT (or jump, when holdJump) while falling caps the fall at glideFall. | 
GripAbility |  | com.codename1.gaming.platformer.GripAbility | Ledge grab: falling past the top corner of a solid tile while holding toward it, the actor catches the edge and hangs (MovementState.GRIPPING). | 
HitPoints |  | com.codename1.gaming.platformer.HitPoints | Hit points, invulnerability frames and knock-back for a Actor. | 
IDynamicStack |  | com.codename1.gaming.physics.box2d.pooling.IDynamicStack | Same functionality of a regular java.util stack. | 
Input |  | com.codename1.gaming.platformer.Input | The buttons an actor reads, as bits of one int per tick. | 
InputLog |  | com.codename1.gaming.platformer.InputLog | A recorded run: one Input value per tick, run-length encoded. | 
InputMapper |  | com.codename1.gaming.platformer.view.InputMapper | Reads the keyboard, a gamepad and the on-screen controls of a com.codename1.gaming.GameInput into the Input bits a PlatformWorld steps with. | 
IntArray |  | com.codename1.gaming.physics.box2d.pooling.arrays.IntArray | Not thread safe int[] pooling | 
IOrderedStack |  | com.codename1.gaming.physics.box2d.pooling.IOrderedStack | This stack assumes that when you push 'n' items back, you're pushing back the last 'n' items popped. | 
Island |  | com.codename1.gaming.physics.box2d.dynamics.Island | This is an internal class. | 
IsoProjection |  | com.codename1.gaming.level.IsoProjection | Maps between board cells (row, column) and screen pixels for the 2:1 isometric "diamond" layout used by board / strategy games. | 
IViewportTransform |  | com.codename1.gaming.physics.box2d.common.IViewportTransform | This is the viewport transform used from drawing. | 
IWorldPool |  | com.codename1.gaming.physics.box2d.pooling.IWorldPool | World pool interface | 
Jacobian |  | com.codename1.gaming.physics.box2d.dynamics.joints.Jacobian | (class) | 
JetpackAbility |  | com.codename1.gaming.platformer.JetpackAbility | A jetpack: holding Input#ALT in the air thrusts upward while fuel lasts; fuel refills on the ground. | 
Joint |  | com.codename1.gaming.physics.box2d.dynamics.joints.Joint | The base joint class. | 
JointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.JointDef | Joint definitions are used to construct joints. | 
JointEdge |  | com.codename1.gaming.physics.box2d.dynamics.joints.JointEdge | A joint edge is used to connect bodies and joints together in a joint graph where each body is a node and each joint is an edge. | 
JointType |  | com.codename1.gaming.physics.box2d.dynamics.joints.JointType | (enum) | 
JumpAbility |  | com.codename1.gaming.platformer.JumpAbility | Jumping, with the forgiveness that makes a platformer feel right: | 
LadderAbility |  | com.codename1.gaming.platformer.LadderAbility | Climbing Tile#LADDER cells. | 
Layer |  | com.codename1.gaming.level.Layer | A named drawing band in a GameLevel: the editor's "Background / Terrain / Items / Actors" rows, and the rendering order behind them. | 
LevelData |  | com.codename1.gaming.platformer.LevelData | A platformer level as data, read from JSON and turned into a PlatformWorld. | 
LevelEntity |  | com.codename1.gaming.platformer.LevelEntity | Something in a level that is not an actor: a coin, a spring, a door, a projectile, a crumbling block. | 
LevelJson |  | com.codename1.gaming.platformer.LevelJson | A small JSON reader and writer for level files, shared by the app and the server. | 
LevelLight |  | com.codename1.gaming.level.LevelLight | A serializable directional light authored in a 3D GameLevel: a direction, a diffuse #getColor() and an #getAmbientColor(). | 
LimitState |  | com.codename1.gaming.physics.box2d.dynamics.joints.LimitState | (enum) | 
LookAbility |  | com.codename1.gaming.platformer.LookAbility | Looking up and down: holding up, or down, while standing still for delayTicks sets a look direction that a camera pans by (see getLook()). | 
Manifold |  | com.codename1.gaming.physics.box2d.collision.Manifold | A manifold for two touching convex shapes. | 
ManifoldPoint |  | com.codename1.gaming.physics.box2d.collision.ManifoldPoint | A manifold point is a contact point belonging to a contact manifold. | 
MassData |  | com.codename1.gaming.physics.box2d.collision.shapes.MassData | This holds the mass data computed for a shape. | 
Mat22 |  | com.codename1.gaming.physics.box2d.common.Mat22 | A 2-by-2 matrix. | 
Mat33 |  | com.codename1.gaming.physics.box2d.common.Mat33 | A 3-by-3 matrix. | 
Material |  | com.codename1.gaming.level.Material | A pluggable surface material used by terrain cells and TerrainFeatures. | 
MaterialRegistry |  | com.codename1.gaming.level.MaterialRegistry | Process-wide registry of pluggable Materials, keyed by id. | 
MathUtils |  | com.codename1.gaming.physics.box2d.common.MathUtils | A few math methods that don't fit very well anywhere else. | 
Model |  | com.codename1.gaming.Model | A 3D mesh placed in the world: a com.codename1.gpu.Mesh plus a com.codename1.gpu.Material and a position / rotation / scale transform. | 
MouseJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.MouseJoint | A mouse joint is used to make a point on a body track a specified world point. | 
MouseJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.MouseJointDef | Mouse joint definition. | 
MoveAbility |  | com.codename1.gaming.platformer.MoveAbility | Horizontal movement: walking, running while Input#RUN is held, crawling while crouched, with separate acceleration on the ground and in the air. | 
MovementState |  | com.codename1.gaming.platformer.MovementState | What a Actor is doing this tick, which a renderer maps to an animation clip (see ActorAnimator) and abilities read to stay out of each other's way. | 
MovingPlatform |  | com.codename1.gaming.platformer.MovingPlatform | A platform that travels back and forth along a path of waypoints and carries whatever stands on it. | 
MutableStack |  | com.codename1.gaming.physics.box2d.pooling.normal.MutableStack | (class) | 
OBBViewportTransform |  | com.codename1.gaming.physics.box2d.common.OBBViewportTransform | Orientated bounding box viewport transform | 
OrderedStack |  | com.codename1.gaming.physics.box2d.pooling.normal.OrderedStack | (class) | 
Pair |  | com.codename1.gaming.physics.box2d.collision.broadphase.Pair | Java note: at the "creation" of each node, a random key is given to that node, and that's what we sort from. | 
PairCallback |  | com.codename1.gaming.physics.box2d.callbacks.PairCallback | (interface) | 
ParticleEmitter |  | com.codename1.gaming.ParticleEmitter | Camera facing particles for 3D effects: explosions, sparks, dust, magic. | 
PhysicsBody |  | com.codename1.gaming.physics.PhysicsBody | A rigid body in a PhysicsWorld, wrapping a shaded Box2D body. | 
PhysicsContact |  | com.codename1.gaming.physics.PhysicsContact | A contact between two bodies, passed to a ContactListener. | 
PhysicsJoint |  | com.codename1.gaming.physics.PhysicsJoint | A constraint that ties two PhysicsBody objects together (or a body to the world) -- a pin, a slider, a weld, a spring, a drag handle. | 
PhysicsLinkable |  | com.codename1.gaming.physics.PhysicsLinkable | Implemented by anything a PhysicsBody can drive -- typically a com.codename1.gaming.Sprite. | 
PhysicsWorld | physics, Box2D, collisions, rigid body | com.codename1.gaming.physics.PhysicsWorld | A 2D rigid body physics world, wrapping a shaded Box2D (JBox2D) simulation in an idiomatic Codename One API. | references/games.md
Pickup |  | com.codename1.gaming.platformer.Pickup | A collectible: a coin or gem that scores, a heart that heals, a key, an extra life, or a power-up that switches an ability on. | 
PlatformArt |  | com.codename1.gaming.platformer.view.PlatformArt | Supplies the images a PlatformView draws. | 
PlatformModels |  | com.codename1.gaming.platformer.view.PlatformModels | 3D models for actors in 2.5D (PlatformView#setDepth(boolean)). | 
PlatformView |  | com.codename1.gaming.platformer.view.PlatformView | Plays a PlatformWorld on screen: steps it at a fixed 60 Hz from the player's input, draws it through a PlatformArt, follows the player with a GameCamera's follow mode and plays each tick's events through Feedback. | 
PlatformWorld |  | com.codename1.gaming.platformer.PlatformWorld | The whole platformer simulation: a TileGrid, its MovingPlatforms, the Actors and LevelEntitys in it, advanced one fixed tick (1/60 s) at a time. | 
PolygonAndCircleContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.PolygonAndCircleContact | (class) | 
PolygonContact |  | com.codename1.gaming.physics.box2d.dynamics.contacts.PolygonContact | (class) | 
PolygonShape |  | com.codename1.gaming.physics.box2d.collision.shapes.PolygonShape | A convex polygon shape. | 
Position |  | com.codename1.gaming.physics.box2d.dynamics.contacts.Position | (class) | 
PrismaticJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.PrismaticJoint | A prismatic joint. | 
PrismaticJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.PrismaticJointDef | Prismatic joint definition. | 
ProceduralArt |  | com.codename1.gaming.platformer.view.ProceduralArt | Art drawn from code: flat tiles with a lit top edge, rounded characters with eyes and stepping feet, coins, keys, doors and springs. | 
Profile |  | com.codename1.gaming.physics.box2d.dynamics.Profile | (class) | 
Projectile |  | com.codename1.gaming.platformer.Projectile | A bullet, arrow or fireball: flies at a fixed velocity, optionally falls, and damages the first actor of another team it touches. | 
PulleyJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.PulleyJoint | The pulley joint is connected to two bodies and two fixed ground points. | 
PulleyJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.PulleyJointDef | Pulley joint definition. | 
PushBlock |  | com.codename1.gaming.platformer.PushBlock | A crate a player pushes one tile at a time by walking into it, the piece puzzle platformers are built from. | 
QueryCallback |  | com.codename1.gaming.physics.box2d.callbacks.QueryCallback | Callback class for AABB queries. | 
RayCastCallback |  | com.codename1.gaming.physics.box2d.callbacks.RayCastCallback | Callback class for ray casts. | 
RayCastInput |  | com.codename1.gaming.physics.box2d.collision.RayCastInput | Ray-cast input data. | 
RayCastOutput |  | com.codename1.gaming.physics.box2d.collision.RayCastOutput | Ray-cast output data. | 
RaycastResult |  | com.codename1.gaming.physics.box2d.common.RaycastResult | (class) | 
Region |  | com.codename1.gaming.level.Region | A loadable area of a large world: its own streaming Terrain, placed GameElements and a world-space origin (#getOriginX(),#getOriginZ() in tile units). | 
RegionProvider |  | com.codename1.gaming.level.RegionProvider | Loads and persists Regions by id for a GameWorld, so a world larger than memory can page whole areas in and out as the player roams. | 
Replay |  | com.codename1.gaming.platformer.Replay | Plays a recorded run against a level and reports what happened, which is how a server verifies a score instead of trusting it. | 
RevoluteJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.RevoluteJoint | A revolute joint constrains two bodies to share a common point while they are free to rotate about the point. | 
RevoluteJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.RevoluteJointDef | Revolute joint definition. | 
Rng |  | com.codename1.gaming.platformer.Rng | SplitMix64, the simulation's only source of randomness. | 
RopeJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.RopeJoint | A rope joint enforces a maximum distance between two points on two bodies. | 
RopeJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.RopeJointDef | Rope joint definition. | 
Rot |  | com.codename1.gaming.physics.box2d.common.Rot | Represents a rotation | 
Scene |  | com.codename1.gaming.Scene | A z-ordered collection of sprites with an optional camera offset. | 
Settings |  | com.codename1.gaming.physics.box2d.common.Settings | Global tuning constants based on MKS units and various integer maximums (vertices per shape, pairs, etc.). | 
Shape |  | com.codename1.gaming.physics.box2d.collision.shapes.Shape | A shape is used for collision detection. | 
ShapeType |  | com.codename1.gaming.physics.box2d.collision.shapes.ShapeType | Types of shapes | 
SheetImport |  | com.codename1.gaming.platformer.view.SheetImport | Imports a character drawn in Aseprite (or any tool that writes its sheet format, such as LibreSprite or TexturePacker's "JSON (Array)") as a SpriteSheet and an ActorAnimator, so hand-drawn art drops into a PlatformArt... | 
Solver |  | com.codename1.gaming.platformer.Solver | Proves a level can be finished by finding a run that finishes it. | 
SolverData |  | com.codename1.gaming.physics.box2d.dynamics.SolverData | (class) | 
SoundEffect |  | com.codename1.gaming.SoundEffect | A short, reusable sound clip loaded into a SoundPool. | 
SoundPool |  | com.codename1.gaming.SoundPool | Plays many short, overlapping sound effects with low latency. | 
Spring |  | com.codename1.gaming.platformer.Spring | A spring pad that launches whoever lands on it upward at power, restoring their air jumps. | 
Sprite | sprite, game object | com.codename1.gaming.Sprite | A drawable image with position, rotation, scale, tint and a normalized anchor. | references/games.md
SpriteRenderer |  | com.codename1.gaming.SpriteRenderer | Draws a Scene of Sprites on the GPU, implementing the com.codename1.gpu com.codename1.gpu.Renderer contract so it can be hosted in a com.codename1.gpu.RenderView (which GameView does for you). | 
SpriteSheet |  | com.codename1.gaming.SpriteSheet | Slices a single texture atlas image into a grid of equally sized frames. | 
StreamingTerrain |  | com.codename1.gaming.level.StreamingTerrain | An unbounded Terrain that pages TerrainChunks in and out through a ChunkProvider, keeping at most #getCacheSize() chunks resident (LRU). | 
Sweep |  | com.codename1.gaming.physics.box2d.common.Sweep | This describes the motion of a body/shape for TOI computation. | 
SwimAbility |  | com.codename1.gaming.platformer.SwimAbility | Swimming in Tile#WATER: weak gravity, a slow sink, and a stroke upward on each jump press. | 
Switch |  | com.codename1.gaming.platformer.Switch | A lever or a pressure plate on a channel. | 
Terrain |  | com.codename1.gaming.level.Terrain | Abstraction over a heightfield + per-cell material + placed TerrainFeatures addressed by world cell coordinates. | 
TerrainChunk |  | com.codename1.gaming.level.TerrainChunk | A #SIZEx#SIZE square block of terrain -- the unit of streaming. | 
TerrainFeature |  | com.codename1.gaming.level.TerrainFeature | A placed, variable-size terrain element such as a wall, ramp or platform. | 
TerrainGrid |  | com.codename1.gaming.level.TerrainGrid | A height grid for a 3D GameLevel: a #getCols() x #getRows() array of vertex heights spaced #getCellSize() world units apart. | 
Tile |  | com.codename1.gaming.platformer.Tile | The collision kinds a TileGrid cell can hold, and the actors a level file writes them with. | 
TiledImport |  | com.codename1.gaming.platformer.TiledImport | Turns a map drawn in the Tiled editor into a level, so levels can be made in the tool most 2D games already use. | 
TileGrid |  | com.codename1.gaming.platformer.TileGrid | The collision map of a level: a grid of Tile kinds. | 
TileLayer |  | com.codename1.gaming.level.TileLayer | An efficient, single-tileset tile grid: a #getCols() x #getRows() array of frame indices into one SpriteSheet (-1 means "empty cell"). | 
TileLayerCollision |  | com.codename1.gaming.platformer.view.TileLayerCollision | Converts between a drawn com.codename1.gaming.level.TileLayer and the collision TileGrid the simulation reads. | 
TimeOfImpact |  | com.codename1.gaming.physics.box2d.collision.TimeOfImpact | Class used for computing the time of impact. | 
TimeStep |  | com.codename1.gaming.physics.box2d.dynamics.TimeStep | This is an internal structure. | 
TouchControls |  | com.codename1.gaming.TouchControls | On-screen controls for touch devices: an optional analog VirtualJoystick plus any number of VirtualButtons. | 
Transform |  | com.codename1.gaming.physics.box2d.common.Transform | A transform contains translation and rotation. | 
TreeCallback |  | com.codename1.gaming.physics.box2d.callbacks.TreeCallback | callback for DynamicTree | 
TreeRayCastCallback |  | com.codename1.gaming.physics.box2d.callbacks.TreeRayCastCallback | callback for DynamicTree | 
Vec2 |  | com.codename1.gaming.physics.box2d.common.Vec2 | A 2D column vector | 
Vec2Array |  | com.codename1.gaming.physics.box2d.pooling.arrays.Vec2Array | not thread safe Vec2[] pool | 
Vec3 |  | com.codename1.gaming.physics.box2d.common.Vec3 | (class) | 
Velocity |  | com.codename1.gaming.physics.box2d.dynamics.contacts.Velocity | (class) | 
VirtualButton |  | com.codename1.gaming.VirtualButton | An on-screen touch button. | 
VirtualJoystick | on-screen joystick, virtual dpad, touch controls | com.codename1.gaming.VirtualJoystick | An on-screen analog stick. | references/games.md
VoiceListener |  | com.codename1.gaming.VoiceListener | Notified when a voice started with SoundPool#play(SoundEffect) finishes playing (best effort). | 
WallJumpAbility |  | com.codename1.gaming.platformer.WallJumpAbility | Wall clinging and wall jumping. | 
WeaponAbility |  | com.codename1.gaming.platformer.WeaponAbility | Firing on Input#FIRE: projectiles (a blaster, a bow) or a melee swing, with a cooldown, optional ammunition and eight-way aiming from the held directions. | 
WeldJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.WeldJoint | A weld joint essentially glues two bodies together. | 
WeldJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.WeldJointDef | Created at 3:38:52 AM Jan 15, 2011 | 
WheelJoint |  | com.codename1.gaming.physics.box2d.dynamics.joints.WheelJoint | A wheel joint. | 
WheelJointDef |  | com.codename1.gaming.physics.box2d.dynamics.joints.WheelJointDef | Wheel joint definition. | 
World |  | com.codename1.gaming.physics.box2d.dynamics.World | The world class manages all physics entities, dynamic simulation, and asynchronous queries. | 
WorldEvent |  | com.codename1.gaming.platformer.WorldEvent | Something that happened in a tick that a view should show or play: a jump, a coin, a hit. | 
WorldManifold |  | com.codename1.gaming.physics.box2d.collision.WorldManifold | This is used to compute the current state of a contact manifold. | 
