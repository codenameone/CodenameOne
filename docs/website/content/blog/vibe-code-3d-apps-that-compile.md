---
title: "Vibe Code 3D Apps That Compile: A three.js API in Java"
slug: vibe-code-3d-apps-that-compile
url: /blog/vibe-code-3d-apps-that-compile/
date: '2026-12-22'
author: Shai Almog
description: "AI agents write 3D fast because they have read an enormous amount of three.js. Codename One now has a scene API with the same shape, so an agent reuses what it knows and a compiler checks the result. It renders with Metal on iOS, OpenGL ES on Android and WebGL in the browser, and a parity table tells the agent which three.js names exist before it guesses."
feed_html: "<img src=\"https://www.codenameone.com/blog/vibe-code-3d-apps-that-compile.jpg\" alt=\"Vibe code 3D apps that compile\" /> A three.js shaped scene API in Java. Your agent already knows it, the compiler checks it, and it renders with Metal, OpenGL ES and WebGL from one codebase."
series: ["release-2026-12-18"]
---

![Vibe code 3D apps that compile](/blog/vibe-code-3d-apps-that-compile.jpg)

Ask an agent for a spinning 3D model in a browser and you'll have one in a minute. Ask it for the same thing in a native mobile app and you'll get a confident wall of code against an API it half remembers.

That gap has nothing to do with how hard 3D is. It's about what the model has read. There is more three.js on the public internet than every native 3D API combined, so three.js is the 3D API every model speaks fluently.

We stopped fighting that. Codename One now has a scene layer, `com.codename1.gpu.scene`, shaped like three.js on purpose.

## The same scene, twice

This is three.js:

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

And this is Codename One:

{{< code-langs >}}
```java {class="cn1-no-try"}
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
form.add(BorderLayout.CENTER, view);
```
```kotlin
val scene = Scene()
scene.background = 0x101018
val camera = PerspectiveCamera(60f, 0f, 0.1f, 100f)
camera.position.set(3f, 2f, 5f)
val cubes = ArrayList<MeshNode>()
for (i in 0 until 5) {
    val mat = MeshStandardMaterial()
    mat.color = 0x3388ff
    mat.metalness = 0.3f
    mat.roughness = 0.4f
    val m = MeshNode(BoxGeometry(0.8f, 0.8f, 0.8f), mat)
    m.position.x = (i - 2) * 1.2f
    scene.add(m)
    cubes.add(m)
}
scene.add(HemisphereLight(0xffffff, 0x334455, 0.6f))
val sun = DirectionalLight(0xffffff, 1.5f)
sun.position.set(4f, 6f, 3f)
scene.add(sun)
val view = SceneView(scene, camera)
view.enableOrbitControls()
view.setAnimationLoop { t ->
    for (i in cubes.indices) {
        cubes[i].rotation.y = t + i
    }
}
form.add(BorderLayout.CENTER, view)
```
```python
scene = Scene()
scene.background = 0x101018
camera = PerspectiveCamera(60, 0, 0.1, 100)
camera.position.set(3, 2, 5)
cubes = []
for i in range(5):
    mat = MeshStandardMaterial()
    mat.color = 0x3388ff
    mat.metalness = 0.3
    mat.roughness = 0.4
    m = MeshNode(BoxGeometry(0.8, 0.8, 0.8), mat)
    m.position.x = (i - 2) * 1.2
    scene.add(m)
    cubes.append(m)
scene.add(HemisphereLight(0xffffff, 0x334455, 0.6))
sun = DirectionalLight(0xffffff, 1.5)
sun.position.set(4, 6, 3)
scene.add(sun)
view = SceneView(scene, camera)
view.enableOrbitControls()


def spin(t):
    for i, cube in enumerate(cubes):
        cube.rotation.y = t + i


view.setAnimationLoop(spin)
form.add(BorderLayout.CENTER, view)
```
{{< /code-langs >}}

Same objects, same field names, nearly the same constructors. The camera's aspect is 0 because the view supplies it. `SceneView` is an ordinary component, so the 3D sits in a form next to your buttons and lists, and it sizes itself.

The differences are few and deliberate:

- Numbers are `float`. Python has only the one kind, so that listing loses the `f` suffixes and reads closest to the original.
- A color is a `0xRRGGBB` int, not a `Color` object.
- three.js `Mesh` is `MeshNode` here, because `Mesh` was already the engine's vertex buffer.
- There's no renderer object to create or resize. The animation loop gets time in seconds.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;align-items:start;margin:24px auto;max-width:620px">
<figure style="margin:0"><img src="/blog/media-1218/scene-gallery.png" alt="A 3D scene with a metallic torus knot, glowing instanced cubes, shadows and fog on an iPhone" loading="lazy" style="width:100%;height:auto" /><figcaption>Physically based materials, instancing, shadows, fog and bloom, on Metal.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-1218/scene-tools.png" alt="A 3D scene with a sky background, reflections, an extruded shape, toon shading and a transform gizmo" loading="lazy" style="width:100%;height:auto" /><figcaption>A sky, environment reflections, extrusion, toon shading and a transform gizmo.</figcaption></figure>
</div>
{{< /guide-block >}}

## Why a compiler makes vibe coding better

JavaScript lets an agent be wrong quietly. A misspelled property is a new property. A method from the wrong version of the library is `undefined` at run time, on a branch you may never hit while testing. The agent says "done" and you find out on Thursday.

Here the same mistake is a compile error with a file and a line, and the agent reads it and fixes it before you see anything. That loop (write, compile, read the error, fix) is the thing agents are best at. three.js gave them the knowledge. Java gives them the feedback.

And the result isn't a web page in a wrapper. It draws through Metal on iOS, OpenGL ES on Android and real OpenGL in the desktop simulator, and the same code runs on WebGL in the browser.

## The agent knows what's missing before it guesses

Compatibility layers fail in a predictable way: the model assumes everything exists, uses the one class that doesn't, and burns twenty minutes inventing workarounds.

So the skill every Codename One project hands to its agent includes a parity table. Of 147 three.js names, 108 are done, 25 are partial and 14 are unsupported, each with a note on what to use instead. CI regenerates that table from the source, so it can't drift from the code.

There's also a translator for the mechanical part of a port:

```bash
java .agent-skills/codename-one/tools/ThreeToCn1.java scene.js com.example.MyScene \
    > common/src/main/java/com/example/MyScene.java
```

It renames the classes, turns option objects into field assignments, types the locals, adds the `f` to literals, moves `animate()` into `setAnimationLoop` and drops the renderer and resize boilerplate. Anything that needs a decision is left as a `// TODO(three-port)` comment keyed to its row in the parity table, and the exit status says whether any are left. The agent's job shrinks to resolving those markers, compiling and looking at the result.

{{< mermaid >}}
flowchart LR
    A[three.js source or a prompt] --> B[Agent with the Codename One skill]
    B --> C[ThreeToCn1 first pass]
    C --> D[Parity table resolves each marker]
    D --> E[Compile]
    E -->|errors| B
    E -->|clean| F[Run in the simulator]
    F --> G[Metal, OpenGL ES, WebGL]
{{< /mermaid >}}

## What's in the box

- **Geometry**: box, sphere, plane, cylinder, cone, capsule, torus, torus knot, the polyhedra, lathe, tube, extrude, shapes, 3D text from a TrueType font, and `BufferGeometry` for your own.
- **Materials**: basic, Lambert, Phong, standard and physical PBR, toon, plus line, point and sprite materials.
- **Lights**: ambient, hemisphere, directional, point and spot, with shadows from the main directional light.
- **Models**: glTF and `.glb` with skinning and animation through `AnimationMixer`, and OBJ.
- **Interaction**: orbit, trackball, fly, drag and transform controls, and a `Raycaster` for picking.
- **Scale**: `InstancedMesh`, level of detail, points and sprites.
- **Look**: image based lighting from an equirectangular image, fog, and post processing with bloom, ambient occlusion, depth of field, FXAA, outline, vignette and color grading.

## What's not

Fourteen names are unsupported, and the one you'll miss first is a decision. The GLSL `ShaderMaterial` of three.js doesn't port, because there's no GLSL. One shader language can't run on Metal, OpenGL ES, WebGL and Direct3D, so custom shading goes through the node graph in `com.codename1.gpu.shader`, which compiles to each of them.

The rest are narrower. FBX and Draco compressed models don't load, so export glTF. Only the brightest directional light casts shadows, and a frame takes up to four extra lights. A geometry holds 65,536 vertices. `OrbitControls` rotates and zooms and doesn't pan yet.

One habit to carry over from every other Codename One app: the animation loop runs on the GPU thread, and your listeners run on the UI thread. Have a listener store a value and let the loop read it. The skill tells your agent this.

Point your agent at a three.js demo you like and tell it to port it. Then tell us what it tripped on, because each trip is a row we can fix in that table.

Tomorrow: {{< post-link path="/blog/your-own-support-chat-in-app-and-on-the-web" text="your own support chat, in the app and on the web" >}}.
