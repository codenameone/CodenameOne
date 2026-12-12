# three.js -> Codename One

`com.codename1.gpu.scene` is a scene graph with three.js names over the portable
GPU engine (`references/3d-graphics.md`). A three.js scene ports almost line for
line: `Scene`, `PerspectiveCamera`, `Mesh(geometry, material)`,
`MeshStandardMaterial`, `DirectionalLight`, `OrbitControls`, `GLTFLoader`,
`AnimationMixer`, `Raycaster`. The same Java runs on iOS (Metal), Android,
JavaScript and desktop.

> What exists and what does not: `references/three-parity.md`, generated from the
> parity table and checked in CI. Look a class up there before writing a
> workaround -- every `partial` and `unsupported` row says what to do instead.

## The workflow

1. **Translate mechanically first.**
   `java tools/ThreeToCn1.java scene.js com.example.MyScene > common/src/main/java/com/example/MyScene.java`
   It renames classes, turns option objects into initializers, types the locals,
   adds `f` to float literals, moves `animate()` into `setAnimationLoop` and
   drops the renderer, resize and `requestAnimationFrame` boilerplate.
2. **Resolve every `// TODO(three-port)`.** Each names the parity row behind it.
   Exit status 1 means some remain.
3. **Compile** (`./mvnw -pl common compile`) and fix the types the tool guessed
   (`var x = /* TODO(three-port): check type */`).
4. **Show it**: `form.add(BorderLayout.CENTER, MyScene.create())`, then run the
   simulator and look at it (`references/mcp-agent-control.md` for screenshots).

## Idiom table

| three.js | Codename One |
| --- | --- |
| `import * as THREE from 'three'` | `import com.codename1.gpu.scene.*;` |
| `new THREE.Mesh(g, m)` | `new MeshNode(g, m)` (`Mesh` is the engine's vertex buffer) |
| `new THREE.Color(0xff8800)` | the int `0xff8800` -- colors are `0xRRGGBB` ints |
| `color.setHSL(h, s, l)`, `color.lerp(...)` | `new Color().setHSL(h, s, l).getHex()`; materials take the int |
| `new MeshStandardMaterial({ color: 0x44aa88, roughness: 0.3 })` | `new MeshStandardMaterial() {{ color = 0x44aa88; roughness = 0.3f; }}` or set fields after `new` |
| `side: THREE.DoubleSide` | `side = SceneMaterial.DOUBLE_SIDE` |
| `blending: THREE.AdditiveBlending` | `additive = true` |
| `transparent: true, opacity: 0.5` | the same two fields |
| `new THREE.WebGLRenderer()` + `setSize` + `appendChild` | `SceneView view = new SceneView(scene, camera)`; `Form f = new Form("Title", new BorderLayout()); f.add(BorderLayout.CENTER, view); f.show();` -- it resizes itself |
| `material.color.set(0xffcc00)`, `material.color.setHex(...)` | `material.color = 0xffcc00` -- `color` and `emissive` are int fields |
| `renderer.setAnimationLoop(animate)` / `requestAnimationFrame` | `view.setAnimationLoop(time -> { ... })`; **time is seconds**, not milliseconds |
| `new THREE.Clock()`, `clock.getDelta()` | the same |
| `new OrbitControls(camera, renderer.domElement)` | `OrbitControls controls = view.enableOrbitControls()`; the view calls `update()` |
| `new TrackballControls(camera, el)`, `FlyControls`, `DragControls(objects, camera, el)`, `TransformControls(camera, el)` | the same classes; `view.addControls(c)` attaches them and calls `update` each frame. Fly keys go through `keyDown`/`keyUp` or `setMovement`; `scene.add(transform.getHelper())` then `transform.attach(object)` |
| `scene.background = new CubeTextureLoader().load([...])` | `scene.backgroundImage = new CubeTextureLoader().load(px, nx, py, ny, pz, nz).getImage()` |
| `scene.background = texture` (equirect) / `scene.environment = texture` | `scene.backgroundImage = image` / `scene.environmentImage = image`; the environment image is baked into image based lighting once |
| `new FontLoader().load('font.json')` + `TextGeometry(text, { font, size, depth })` | `SceneFont font = FontLoader.parse(ttfBytes)` (a TrueType file, not typeface JSON) and `new TextGeometry(text, font, size, depth)`; `TextGeometry.TextOptions` for bevels |
| `new THREE.Shape()` + `ExtrudeGeometry(shape, { depth, bevelEnabled })` | the same; options are `ExtrudeGeometry.ExtrudeOptions` |
| `GLTFLoader` skinned characters | `SkinnedMesh` and `Skeleton` come out of `GLTFLoader.parse`; skinning runs on the CPU |
| `AxesHelper`, `GridHelper`, `BoxHelper`, `CameraHelper`, `ArrowHelper`, `DirectionalLightHelper`, `Sprite`, `LOD` | the same |
| `window.addEventListener('resize', ...)` | delete it; the aspect follows the view when `aspect` is 0 |
| `scene.background = new THREE.Color(c)` | `scene.background = c` |
| `scene.fog = new THREE.FogExp2(c, d)` | the same; `Fog(near, far)` becomes `FogExp2(c, 1.5f / far)` |
| `mesh.rotation.x += 0.01` | the same (add `f`) |
| `mesh.quaternion.setFromAxisAngle(...)` | `mesh.setQuaternion(Quaternion.fromAxisAngle(angle, x, y, z))`; `rotation` follows it, and `lookAt` then `rotation.y += ...` works as in three.js |
| `obj.clone()` | `copy()` where it exists; Codename One has no `Object.clone()` |
| `new GLTFLoader().load(url, gltf => ...)` | `GLTFLoader.Result gltf = GLTFLoader.parse(bytes)`; read the bytes with Codename One (resources, `Storage`, `ConnectionRequest`) |
| `new TextureLoader().load(url)` | `material.mapImage = Image.createImage(stream)`; uploaded on first draw |
| `new THREE.InstancedMesh(g, m, n)` + `setMatrixAt` | the same |
| `raycaster.setFromCamera(pointer, camera)` | `raycaster.setFromCamera(x, y, camera)`: two floats in NDC (-1..1), computed from the view's pointer coordinates |
| `raycaster.intersectObjects(list)` / `intersectObject(obj, true)` | the same; hits are nearest first, `hit.object` is already a `MeshNode`, `hit.instanceId` names the instance of an `InstancedMesh` |
| `pointerdown` / `click` / drag listeners | `view.addPointerPressedListener` / `addPointerDraggedListener`; keep the work tiny, see threading |
| `pointermove` for hover | override `public void pointerHover(int[] x, int[] y)` (call `super`; `x[0]`, `y[0]` are absolute screen coordinates, subtract `getAbsoluteX()`/`getAbsoluteY()`) in an anonymous `SceneView` subclass (mouse and trackpad); touch screens have no hover, so also listen to drags |
| `obj.userData.foo = v` | `userData` is a `Map<String, Object>`: `put("foo", v)`. For per-frame numbers keep a parallel `float[]` or a subclass field instead of boxing every frame |
| `vertexColors: true` (per point or per vertex color) | not supported. For particles use an `InstancedMesh` of small boxes with `setMatrixAt(i, Matrix4.translation(x, y, z))` and `setColorAt(i, rgb)` per instance (sizes are then in world units, not pixels); or split a `Points` cloud into a few `Points`, one color band each |
| `renderer.toneMapping = THREE.ACESFilmicToneMapping` | `scene.environment = new Environment().setToneMapping(true)` (ACES; the only curve). `scene.environment` starts null |
| `EffectComposer` + `RenderPass` + `UnrealBloomPass(res, strength, radius, threshold)` | `scene.postProcessing = new PostProcess().setBloom(threshold, strength)`; there is no radius and no composer to render -- the view draws the chain |
| `geometry.dispose()`, `material.dispose()` | the same, from any thread; a material frees the textures it uploaded from images. GPU objects are freed with the device too |
| `Math.PI`, `Math.sin` | `(float) Math.PI`, `(float) Math.sin(x)`; `MathUtil.atan2(y, x)` for the inverse functions |
| `MathUtils.degToRad(d)` | `(float) Math.toRadians(d)` |

## JavaScript -> Java pitfalls

- **Integer division truncates.** `(i % 3) / 3` is 0 in Java when `i` is an
  `int`; write `(i % 3) / 3f`.
- **Every number is a `float`.** `0.5` is a `double` in Java and does not
  assign to a `float` field: write `0.5f`. `Math.*` returns `double`; cast.
- **`Math.atan2`, `asin`, `acos`, `atan`, `pow`, `exp` and `log` are not on
  the device**: use `com.codename1.util.MathUtil`, which has all of them. The
  simulator runs on a desktop JDK and would not tell you.
- **Optional arguments are overloads.** The common three.js arities exist
  (`new TorusKnotGeometry(1, 0.3f, 128, 16)`, `new PointLight(0xffffff)`); a
  rare one may not -- pass the default explicitly.
- **No option-object spread, no destructuring.** `const { x, y } = obj` is two
  lines.
- **Arrays of objects are typed**: `List<MeshNode> cubes = new ArrayList<>()`.
- **Closures capture effectively final locals only.** Mutable state the loop
  changes goes in a field, or a one-element array.
- **Threading**: the animation loop runs on the GPU thread; pointer listeners
  run on the EDT. Listeners only store values in fields (pointer position, a
  "clicked" flag); the loop reads them and touches the scene. Never mutate the
  scene graph from the EDT and never add locks.
- **No reflection, no `eval`, no dynamic imports.** Shader strings
  (`ShaderMaterial`, `onBeforeCompile`) have no equivalent: the engine
  generates shaders. Build the look from material fields or the node shaders in
  `com.codename1.gpu.shader` (see `references/3d-graphics.md`).
- **Lights**: the brightest `DirectionalLight` is the only one that casts
  shadows. Up to four more point, spot or directional lights shade each frame
  (brightest first) with three.js falloff (`distance`, `decay`) and cones
  (`angle`, `penumbra`); a fifth is ignored. Custom node shaders ignore point
  and spot lights. `MeshToonMaterial` and `MeshPhysicalMaterial` are node
  shaders, so they shade from the main directional light (plus ambient and the
  environment) only.
- **Post-processing** (`EffectComposer`, `UnrealBloomPass`, ...) maps to
  `scene.postProcessing` (`com.codename1.gpu.PostProcess`): bloom, SSAO, depth
  of field, FXAA, outline, vignette, grain, LUT.

## Example: a lit, orbitable scene

three.js:

```js
const scene = new THREE.Scene();
scene.background = new THREE.Color(0x101018);
const camera = new THREE.PerspectiveCamera(60, innerWidth / innerHeight, 0.1, 100);
camera.position.set(3, 2, 5);
const cubes = [];
for (let i = 0; i < 5; i++) {
  const m = new THREE.Mesh(new THREE.BoxGeometry(0.8, 0.8, 0.8),
      new THREE.MeshStandardMaterial({ color: 0x3388ff, metalness: 0.3, roughness: 0.4 }));
  m.position.x = (i - 2) * 1.2;
  scene.add(m);
  cubes.push(m);
}
scene.add(new THREE.HemisphereLight(0xffffff, 0x334455, 0.6));
const sun = new THREE.DirectionalLight(0xffffff, 1.5);
sun.position.set(4, 6, 3);
scene.add(sun);
const controls = new OrbitControls(camera, renderer.domElement);
renderer.setAnimationLoop((t) => {
  cubes.forEach((c, i) => c.rotation.y = t / 1000 + i);
  renderer.render(scene, camera);
});
```

Codename One:

```java
public static SceneView create() {
    Scene scene = new Scene();
    scene.background = 0x101018;
    PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
    camera.position.set(3, 2, 5);
    List<MeshNode> cubes = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
        MeshStandardMaterial mat = new MeshStandardMaterial();
        mat.color = 0x3388ff;
        mat.metalness = 0.3f;
        mat.roughness = 0.4f;
        MeshNode m = new MeshNode(new BoxGeometry(0.8f, 0.8f, 0.8f), mat);
        m.position.x = (i - 2) * 1.2f;
        scene.add(m);
        cubes.add(m);
    }
    scene.add(new HemisphereLight(0xffffff, 0x334455, 0.6f));
    DirectionalLight sun = new DirectionalLight(0xffffff, 1.5f);
    sun.position.set(4, 6, 3);
    scene.add(sun);
    SceneView view = new SceneView(scene, camera);
    view.enableOrbitControls();
    view.setAnimationLoop(t -> {
        for (int i = 0; i < cubes.size(); i++) {
            cubes.get(i).rotation.y = t + i;
        }
    });
    return view;
}
```

## Example: a glTF model with an animation

```java
byte[] bytes = Util.readInputStream(Display.getInstance().getResourceAsStream(getClass(), "/robot.glb"));
GLTFLoader.Result gltf = GLTFLoader.parse(bytes);
scene.add(gltf.scene);
AnimationMixer mixer = new AnimationMixer(gltf.scene);
AnimationClip walk = AnimationClip.findByName(gltf.animations, "Walk");
mixer.clipAction(walk).play();
Clock clock = new Clock();
view.setAnimationLoop(t -> mixer.update(clock.getDelta()));
```

`crossFadeTo`, `fadeIn`, `fadeOut`, `setLoop(AnimationAction.LOOP_PING_PONG, n)`
and `timeScale` behave as in three.js.

## Example: picking with the raycaster

```java
// The EDT hands each tap to the GPU thread as one immutable pair, so the
// loop never reads a new x with an old y.
final AtomicReference<float[]> tap = new AtomicReference<>();
view.addPointerPressedListener(e -> tap.set(new float[] {
        2f * (e.getX() - view.getAbsoluteX()) / view.getWidth() - 1f,
        1f - 2f * (e.getY() - view.getAbsoluteY()) / view.getHeight()}));
Raycaster raycaster = new Raycaster();
List<MeshNode> pickable = ...;               // what a tap can select
view.setAnimationLoop(t -> {
    float[] p = tap.getAndSet(null);
    if (p != null) {
        raycaster.setFromCamera(p[0], p[1], camera);
        List<Raycaster.Intersection> hits = raycaster.intersectObjects(pickable);
        // Check the type before casting: on iOS a failed cast does not throw.
        if (!hits.isEmpty() && hits.get(0).object.material instanceof MeshStandardMaterial) {
            ((MeshStandardMaterial) hits.get(0).object.material).emissive = 0x442200;
        }
    }
});
```

## When the port looks worse than the original

- Too dark: three.js scenes often rely on `toneMapping` and physically correct
  intensities; raise light intensities or add a `HemisphereLight`.
- Missing glow: add `bloom` to `scene.postProcessing` and give the bright parts
  an `emissive` color.
- Flat surfaces: three.js examples usually use an environment map
  (`scene.environment = texture`); set `scene.environmentImage` to an
  equirectangular `Image`, or use `com.codename1.gpu.EnvironmentMaps`.
- Washed out or clipped highlights: three.js scenes usually set
  `ACESFilmicToneMapping`; turn on `setToneMapping(true)` on
  `scene.environment`.
- Something the table marks `planned`: build the closest `done` alternative and
  say so to the user, rather than writing raw GPU code around the layer.
