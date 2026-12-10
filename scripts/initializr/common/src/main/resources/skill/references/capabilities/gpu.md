# com.codename1.gpu

Public API in `com.codename1.gpu` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AmbientLight |  | com.codename1.gpu.scene.AmbientLight | Light from every direction, as three.js AmbientLight. | 
AnimationAction |  | com.codename1.gpu.scene.AnimationAction | Playback state of one clip in an AnimationMixer, as three.js AnimationAction. | 
AnimationClip |  | com.codename1.gpu.scene.AnimationClip | A keyframed animation of a set of objects, as three.js AnimationClip. | 
AnimationMixer | AnimationMixer, skeletal animation, play animation clip, crossfade animation, SCNAnimationPlayer, Animator | com.codename1.gpu.scene.AnimationMixer | Plays animation clips on a model, as three.js AnimationMixer. | references/threejs-to-cn1.md
BoxGeometry |  | com.codename1.gpu.scene.BoxGeometry | An axis aligned box centred on the origin, as three.js BoxGeometry. | 
BufferGeometry |  | com.codename1.gpu.scene.BufferGeometry | Vertex data on the CPU, shaped like three.js BufferGeometry: positions, normals and texture coordinates as flat float arrays, plus an optional index. | 
Camera |  | com.codename1.gpu.Camera | A perspective or orthographic camera. | 
CapsuleGeometry |  | com.codename1.gpu.scene.CapsuleGeometry | A cylinder with hemispherical ends along Y, as three.js CapsuleGeometry. | 
CircleGeometry |  | com.codename1.gpu.scene.CircleGeometry | A flat disc in the XY plane facing +Z, as three.js CircleGeometry. | 
Clock |  | com.codename1.gpu.scene.Clock | Measures time between frames, as three.js Clock. | 
ColorLuts |  | com.codename1.gpu.ColorLuts | Builds colour lookup strips for PostProcess.setColorLut. | 
com.codename1.gpu |  | com.codename1.gpu | Low level GPU accelerated graphics API for Codename One. | 
com.codename1.gpu.scene |  | com.codename1.gpu.scene | A three.js-shaped scene graph over com.codename1.gpu: Scene, Object3D, MeshNode (three.js Mesh), geometries, materials, lights, cameras, SceneView (renderer plus animation loop), OrbitControls, Raycaster and Clock. | 
com.codename1.gpu.shader |  | com.codename1.gpu.shader | Portable custom shading for com.codename1.gpu. | 
com.codename1.gpu.shaders |  | com.codename1.gpu.shaders | A library of ready made shaders built on com.codename1.gpu.shader, to mix and match into a scene: water, terrain, foliage, surfaces, toon styles, effects, liquids and skies, plus ScenePresets that set the light, sky a... | 
ConeGeometry |  | com.codename1.gpu.scene.ConeGeometry | A cone along Y with its tip up, as three.js ConeGeometry. | 
CylinderGeometry |  | com.codename1.gpu.scene.CylinderGeometry | A cylinder, or a truncated cone, along Y centred on the origin, as three.js CylinderGeometry. | 
DirectionalLight |  | com.codename1.gpu.scene.DirectionalLight | Parallel rays like sunlight, as three.js DirectionalLight: it shines from its position toward target (the origin by default). | 
DodecahedronGeometry |  | com.codename1.gpu.scene.DodecahedronGeometry | A twelve sided solid of pentagons, as three.js DodecahedronGeometry. | 
Environment |  | com.codename1.gpu.Environment | The atmosphere every draw is shaded in: fog, the sky and ground colours that light a surface from above and below, and how the result is exposed and tone mapped to the display. | 
EnvironmentMaps |  | com.codename1.gpu.EnvironmentMaps | Bakes the environment map that image based lighting reads (Environment.setEnvironmentMap): what a shiny or rough surface reflects, and the soft light every surface receives from all around it. | 
Euler |  | com.codename1.gpu.scene.Euler | Rotation angles in radians applied in X, then Y, then Z order, shaped like three.js Euler with its default 'XYZ' order. | 
FogExp2 |  | com.codename1.gpu.scene.FogExp2 | Exponential squared fog, as three.js FogExp2. | 
Foliage |  | com.codename1.gpu.shaders.Foliage | Plants that move in the wind. | 
Fx |  | com.codename1.gpu.shaders.Fx | Effects: energy, magic, damage and sci-fi surfaces. | 
GltfLoader |  | com.codename1.gpu.GltfLoader | Loads a Mesh from a glTF 2.0 model so applications can render real authored geometry rather than only the built in Primitives. | 
GLTFLoader | GLTFLoader, glTF, glb, load 3D model, useGLTF, model viewer | com.codename1.gpu.scene.GLTFLoader | Loads a glTF 2.0 model (.glb, or .gltf with embedded buffers) into a tree of Object3Ds, as three.js GLTFLoader. | references/threejs-to-cn1.md
GltfScene |  | com.codename1.gpu.GltfScene | The whole of a glTF 2.0 file as plain data: every node of the scene graph, every triangle primitive, the materials, the skins and the animation clips. | 
GpuCapabilities |  | com.codename1.gpu.GpuCapabilities | Immutable description of the capabilities and limits of a GraphicsDevice. | 
GraphicsDevice |  | com.codename1.gpu.GraphicsDevice | The low level command surface of the 3D API, bound to a single RenderView and its GPU context. | 
Group |  | com.codename1.gpu.scene.Group | An empty object that only holds children, as three.js Group. | 
HemisphereLight |  | com.codename1.gpu.scene.HemisphereLight | Sky color from above fading to ground color from below, as three.js HemisphereLight. | 
IcosahedronGeometry |  | com.codename1.gpu.scene.IcosahedronGeometry | A twenty sided solid, as three.js IcosahedronGeometry. | 
IndexBuffer |  | com.codename1.gpu.IndexBuffer | Holds the element indices used to assemble primitives from a VertexBuffer. | 
InstancedMesh | InstancedMesh, GPU instancing, thousands of copies, instanced draw | com.codename1.gpu.scene.InstancedMesh | Many copies of one geometry and material, each with its own transform and color, drawn as one object: forests, crowds, particle meshes. | references/threejs-to-cn1.md
LatheGeometry |  | com.codename1.gpu.scene.LatheGeometry | A surface of revolution: a profile in the XY plane (x is the radius) swept around Y, as three.js LatheGeometry. | 
Light |  | com.codename1.gpu.Light | A single directional light plus a global ambient term, consumed by lit materials (Material.Type.LAMBERT and Material.Type.PHONG). | 
Line |  | com.codename1.gpu.scene.Line | Draws a geometry's vertices as one connected line, as three.js Line. | 
LineBasicMaterial |  | com.codename1.gpu.scene.LineBasicMaterial | The material of a Line or LineSegments, as three.js LineBasicMaterial. | 
LineSegments |  | com.codename1.gpu.scene.LineSegments | Draws a geometry's vertices as separate segments, one per pair, as three.js LineSegments. | 
Liquid |  | com.codename1.gpu.shaders.Liquid | Glowing and moving liquids, and the light water throws on what lies under it. | 
Material |  | com.codename1.gpu.Material | A declarative description of how a surface should be shaded. | 
Matrix4 |  | com.codename1.gpu.Matrix4 | Portable column-major 4x4 float matrix math used by the 3D API. | 
Mesh |  | com.codename1.gpu.Mesh | Renderable geometry: a VertexBuffer, an optional IndexBuffer and the PrimitiveType that ties the vertices into shapes. | 
MeshBasicMaterial |  | com.codename1.gpu.scene.MeshBasicMaterial | Flat color or texture, unaffected by lights, as three.js MeshBasicMaterial. | 
MeshLambertMaterial |  | com.codename1.gpu.scene.MeshLambertMaterial | Matte, diffuse-only lighting, as three.js MeshLambertMaterial. | 
MeshNode | THREE.Mesh, Mesh, 3D mesh object, MeshInstance3D, SCNGeometry node | com.codename1.gpu.scene.MeshNode | A geometry drawn with a material: three.js Mesh. | references/threejs-to-cn1.md
MeshPhongMaterial |  | com.codename1.gpu.scene.MeshPhongMaterial | Shiny Blinn-Phong lighting, as three.js MeshPhongMaterial. | 
MeshStandardMaterial | MeshStandardMaterial, PBR material, metalness roughness, physically based material | com.codename1.gpu.scene.MeshStandardMaterial | Physically based metal/roughness shading, as three.js MeshStandardMaterial; the material most three.js scenes use. | references/threejs-to-cn1.md
Noise |  | com.codename1.gpu.shaders.Noise | Procedural noise built from ShaderNode math, so it runs in either stage on every backend and needs no texture. | 
Object3D | Object3D, scene graph, node, SCNNode, Spatial, transform hierarchy, parent child transform | com.codename1.gpu.scene.Object3D | The base of everything in a scene, shaped like three.js Object3D: a position, rotation and scale relative to a parent, and children that inherit its transform. | references/threejs-to-cn1.md
OctahedronGeometry |  | com.codename1.gpu.scene.OctahedronGeometry | An eight sided solid, as three.js OctahedronGeometry. | 
OrbitControls | OrbitControls, orbit camera, arcball, trackball, rotate camera with drag, pinch zoom 3D, allowsCameraControl | com.codename1.gpu.scene.OrbitControls | Orbits a camera around a target point, as three.js OrbitControls: drag to rotate, pinch (or dolly) to zoom. | references/threejs-to-cn1.md
OrthographicCamera |  | com.codename1.gpu.scene.OrthographicCamera | A camera without perspective, as three.js OrthographicCamera. | 
PerspectiveCamera |  | com.codename1.gpu.scene.PerspectiveCamera | A camera with perspective, as three.js PerspectiveCamera. | 
PlaneGeometry |  | com.codename1.gpu.scene.PlaneGeometry | A flat rectangle in the XY plane facing +Z, as three.js PlaneGeometry. | 
PointLight |  | com.codename1.gpu.scene.PointLight | Light from a point in every direction, as three.js PointLight. | 
Points |  | com.codename1.gpu.scene.Points | Draws each vertex of a geometry as a point: particles and star fields, as three.js Points. | 
PointsMaterial |  | com.codename1.gpu.scene.PointsMaterial | The material of a Points cloud, as three.js PointsMaterial. | 
PolyhedronGeometry |  | com.codename1.gpu.scene.PolyhedronGeometry | A convex polyhedron projected onto a sphere, optionally subdivided, as three.js PolyhedronGeometry. | 
PostProcess |  | com.codename1.gpu.PostProcess | Full screen effects applied to a rendered frame: bloom, a colour grade, vignette and film grain. | 
Primitives |  | com.codename1.gpu.Primitives | Factory helpers that build common Mesh primitives. | 
PrimitiveType |  | com.codename1.gpu.PrimitiveType | The geometric primitive a Mesh is assembled from. | 
Quaternion |  | com.codename1.gpu.Quaternion | Portable quaternion math used by the 3D, AR and VR APIs. | 
Raycaster | Raycaster, picking, ray cast, hit test 3D, click on 3D object, intersect | com.codename1.gpu.scene.Raycaster | Finds which meshes a ray hits: tapping objects in a scene, as three.js Raycaster. | references/threejs-to-cn1.md
Renderer |  | com.codename1.gpu.Renderer | Application supplied callback that drives the contents of a RenderView. | 
RenderState |  | com.codename1.gpu.RenderState | Fixed function pipeline state attached to a Material: depth testing, alpha blending and face culling. | 
RenderView | OpenGL, Metal, SceneKit, GPU rendering, custom shader drawing, low-level 3D | com.codename1.gpu.RenderView | A Codename One component that hosts a hardware accelerated 3D rendering surface and drives an application supplied Renderer. | references/3d-graphics.md
RingGeometry |  | com.codename1.gpu.scene.RingGeometry | A flat annulus in the XY plane facing +Z, as three.js RingGeometry. | 
Scene |  | com.codename1.gpu.scene.Scene | The root of what is drawn, as three.js Scene: add meshes, lights and groups to it and hand it to a SceneView. | 
SceneCamera |  | com.codename1.gpu.scene.SceneCamera | The base of the scene cameras (three.js Camera). | 
SceneLight |  | com.codename1.gpu.scene.SceneLight | The base of the scene lights (three.js Light): a color and an intensity. | 
SceneMaterial |  | com.codename1.gpu.scene.SceneMaterial | The base of the three.js-shaped materials (three.js Material). | 
ScenePresets |  | com.codename1.gpu.shaders.ScenePresets | Complete looks: a sun, the sky's light, fog, tone mapping, post effects and a matching Sky dome, tuned to work together. | 
SceneRenderer |  | com.codename1.gpu.scene.SceneRenderer | Draws a Scene through a camera onto a GraphicsDevice, as three.js WebGLRenderer.render(scene, camera). | 
SceneView | three.js, THREE, WebGLRenderer, setAnimationLoop, requestAnimationFrame, 3D scene, react-three-fiber, Canvas, SceneKit SCNView, RealityKit, Babylon.js | com.codename1.gpu.scene.SceneView | A component that draws a Scene every frame: the counterpart of a three.js WebGLRenderer canvas plus renderer.setAnimationLoop. | references/threejs-to-cn1.md
ShaderEmitter |  | com.codename1.gpu.shader.ShaderEmitter | Prints ShaderNode graphs as statements of one shading language. | 
ShaderEvaluator |  | com.codename1.gpu.shader.ShaderEvaluator | Evaluates ShaderNode graphs on the CPU, with the same results the GPU computes from the same graph. | 
ShaderMaterial |  | com.codename1.gpu.shader.ShaderMaterial | Custom shading for a com.codename1.gpu.Material: a set of ShaderNode graphs, each replacing one input of the engine's own shader. | 
ShaderNode |  | com.codename1.gpu.shader.ShaderNode | One value in a portable shader: a constant, a uniform, a built-in input such as the world position, a texture sample, or an operation on other nodes. | 
ShaderType |  | com.codename1.gpu.shader.ShaderType | The value type of a ShaderNode. | 
Shading |  | com.codename1.gpu.shaders.Shading | Small building blocks most surface shaders share: view dependent terms, fades, world space texture coordinates and signed distance shapes. | 
Sky |  | com.codename1.gpu.shaders.Sky | Sky domes: draw an inside-out sphere (Primitives.sphere(r, 24, 32, true)) around the camera with a Material.Type.UNLIT material and setFogged(false). | 
SphereGeometry |  | com.codename1.gpu.scene.SphereGeometry | A UV sphere centred on the origin, as three.js SphereGeometry. | 
SpotLight |  | com.codename1.gpu.scene.SpotLight | A cone of light from a point toward a target, as three.js SpotLight. | 
Surface |  | com.codename1.gpu.shaders.Surface | Man made and natural surfaces for Material.Type.PBR. | 
Terrain |  | com.codename1.gpu.shaders.Terrain | Ground. | 
TetrahedronGeometry |  | com.codename1.gpu.scene.TetrahedronGeometry | A four sided solid, as three.js TetrahedronGeometry. | 
Texture |  | com.codename1.gpu.Texture | A GPU texture. | 
Toon |  | com.codename1.gpu.shaders.Toon | Stylized, non photographic shading. | 
TorusGeometry |  | com.codename1.gpu.scene.TorusGeometry | A torus in the XY plane, as three.js TorusGeometry. | 
TorusKnotGeometry |  | com.codename1.gpu.scene.TorusKnotGeometry | A tube wound around a torus p times one way and q times the other, as three.js TorusKnotGeometry. | 
Vector3 |  | com.codename1.gpu.scene.Vector3 | A mutable 3D vector, shaped like three.js Vector3. | 
VertexAttribute |  | com.codename1.gpu.VertexAttribute | Describes a single attribute (position, normal, texture coordinate, color) within a VertexFormat. | 
VertexBuffer |  | com.codename1.gpu.VertexBuffer | Holds interleaved vertex data for a Mesh. | 
VertexFormat |  | com.codename1.gpu.VertexFormat | An ordered, interleaved layout of VertexAttributes describing how the floats of a VertexBuffer are grouped into vertices. | 
Water |  | com.codename1.gpu.shaders.Water | Water surfaces. | 
