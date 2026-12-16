# com.codename1.gpu

Public API in `com.codename1.gpu` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AmbientLight |  | com.codename1.gpu.scene.AmbientLight | Light from every direction, as three.js AmbientLight. | 
AnimationAction |  | com.codename1.gpu.scene.AnimationAction | Playback state of one clip in an AnimationMixer, as three.js AnimationAction. | 
AnimationClip |  | com.codename1.gpu.scene.AnimationClip | A keyframed animation of a set of objects, as three.js AnimationClip. | 
AnimationMixer | AnimationMixer, skeletal animation, play animation clip, crossfade animation, SCNAnimationPlayer, Animator | com.codename1.gpu.scene.AnimationMixer | Plays animation clips on a model, as three.js AnimationMixer. | references/threejs-to-cn1.md
ArrowHelper |  | com.codename1.gpu.scene.ArrowHelper | An arrow, a line with a cone head, as three.js ArrowHelper. | 
AxesHelper |  | com.codename1.gpu.scene.AxesHelper | Three lines from the origin along +X (red), +Y (green) and +Z (blue), as three.js AxesHelper. | 
Bone |  | com.codename1.gpu.scene.Bone | One joint of a skeleton, as three.js Bone: an Object3D whose transform a Skeleton and an AnimationMixer move. | 
Box3 |  | com.codename1.gpu.scene.Box3 | An axis aligned box, as three.js Box3: bounds for framing a camera, placing a model on the floor and cheap overlap tests. | 
BoxGeometry |  | com.codename1.gpu.scene.BoxGeometry | An axis aligned box centred on the origin, as three.js BoxGeometry. | 
BoxHelper |  | com.codename1.gpu.scene.BoxHelper | The world space bounding box of an object as twelve lines, as three.js BoxHelper. | 
BufferGeometry |  | com.codename1.gpu.scene.BufferGeometry | Vertex data on the CPU, shaped like three.js BufferGeometry: positions, normals and texture coordinates as flat float arrays, plus an optional index. | 
Camera |  | com.codename1.gpu.Camera | A perspective or orthographic camera. | 
CameraHelper |  | com.codename1.gpu.scene.CameraHelper | The view volume of a camera as lines, as three.js CameraHelper: the near and far rectangles, the edges joining them and lines from the eye. | 
CapsuleGeometry |  | com.codename1.gpu.scene.CapsuleGeometry | A cylinder with hemispherical ends along Y, as three.js CapsuleGeometry. | 
CatmullRomCurve3 |  | com.codename1.gpu.scene.CatmullRomCurve3 | A smooth curve through every point, as three.js CatmullRomCurve3: the usual way to lay a camera rail or a TubeGeometry through hand placed points. | 
CircleGeometry |  | com.codename1.gpu.scene.CircleGeometry | A flat disc in the XY plane facing +Z, as three.js CircleGeometry. | 
Clock |  | com.codename1.gpu.scene.Clock | Measures time between frames, as three.js Clock. | 
Color |  | com.codename1.gpu.scene.Color | A colour with float channels, as three.js Color. | 
ColorLuts |  | com.codename1.gpu.ColorLuts | Builds colour lookup strips for PostProcess.setColorLut. | 
com.codename1.gpu |  | com.codename1.gpu | Low level GPU accelerated graphics API for Codename One. | 
com.codename1.gpu.scene |  | com.codename1.gpu.scene | A three.js-shaped scene graph over com.codename1.gpu: Scene, Object3D, MeshNode (three.js Mesh), geometries, materials, lights, cameras, SceneView (renderer plus animation loop), OrbitControls, Raycaster and Clock. | 
com.codename1.gpu.shader |  | com.codename1.gpu.shader | Portable custom shading for com.codename1.gpu. | 
com.codename1.gpu.shaders |  | com.codename1.gpu.shaders | A library of ready made shaders built on com.codename1.gpu.shader, to mix and match into a scene: water, terrain, foliage, surfaces, toon styles, effects, liquids and skies, plus ScenePresets that set the light, sky a... | 
ConeGeometry |  | com.codename1.gpu.scene.ConeGeometry | A cone along Y with its tip up, as three.js ConeGeometry. | 
Controls |  | com.codename1.gpu.scene.Controls | Input driven camera or object controls, as three.js Controls. | 
CubeTexture | CubeTexture, cube map, skybox, six face sky, cubemap background | com.codename1.gpu.scene.CubeTexture | Six square images facing +X, -X, +Y, -Y, +Z and -Z, as three.js CubeTexture. | references/threejs-to-cn1.md
CubeTextureLoader | CubeTextureLoader, load skybox, cube map loader | com.codename1.gpu.scene.CubeTextureLoader | Builds a CubeTexture from six images, as three.js CubeTextureLoader. | references/threejs-to-cn1.md
CubicBezierCurve3 |  | com.codename1.gpu.scene.CubicBezierCurve3 | A cubic Bezier curve, as three.js CubicBezierCurve3. | 
Curve |  | com.codename1.gpu.scene.Curve | A 3D curve from t = 0 to 1, as three.js Curve: subclasses define getPoint, and paths, tubes and camera rails build on it. | 
CylinderGeometry |  | com.codename1.gpu.scene.CylinderGeometry | A cylinder, or a truncated cone, along Y centred on the origin, as three.js CylinderGeometry. | 
DirectionalLight |  | com.codename1.gpu.scene.DirectionalLight | Parallel rays like sunlight, as three.js DirectionalLight: it shines from its position toward target (the origin by default). | 
DirectionalLightHelper |  | com.codename1.gpu.scene.DirectionalLightHelper | A square at a directional light and a line to its target, as three.js DirectionalLightHelper. | 
DodecahedronGeometry |  | com.codename1.gpu.scene.DodecahedronGeometry | A twelve sided solid of pentagons, as three.js DodecahedronGeometry. | 
DragControls | DragControls, drag 3D object, move object with finger, pick and drag | com.codename1.gpu.scene.DragControls | Drags objects with the pointer, as three.js DragControls: press on one of objects (or a descendant of one) and it follows the pointer across a plane facing the camera through the point that was hit. | references/threejs-to-cn1.md
EdgesGeometry |  | com.codename1.gpu.scene.EdgesGeometry | The outline edges of a geometry, as three.js EdgesGeometry: an edge is kept where its two triangles meet at more than thresholdAngle degrees, or where it borders only one triangle. | 
Environment |  | com.codename1.gpu.Environment | The atmosphere every draw is shaded in: fog, the sky and ground colours that light a surface from above and below, and how the result is exposed and tone mapped to the display. | 
EnvironmentMaps |  | com.codename1.gpu.EnvironmentMaps | Bakes the environment map that image based lighting reads (Environment.setEnvironmentMap): what a shiny or rough surface reflects, and the soft light every surface receives from all around it. | 
Euler |  | com.codename1.gpu.scene.Euler | Rotation angles in radians applied in X, then Y, then Z order, shaped like three.js Euler with its default 'XYZ' order. | 
ExtrudeGeometry |  | com.codename1.gpu.scene.ExtrudeGeometry | A Shape pushed into a solid along +Z, with rounded bevels, as three.js ExtrudeGeometry. | 
FlyControls | FlyControls, fly camera, flight controls, WASD camera, free camera, first person camera | com.codename1.gpu.scene.FlyControls | Flies a camera like an aircraft, as three.js FlyControls: it moves along its own axes and turns about them, including roll. | references/threejs-to-cn1.md
FogExp2 |  | com.codename1.gpu.scene.FogExp2 | Exponential squared fog, as three.js FogExp2. | 
Foliage |  | com.codename1.gpu.shaders.Foliage | Plants that move in the wind. | 
FontLoader |  | com.codename1.gpu.scene.FontLoader | Reads a font for TextGeometry, as three.js FontLoader. | 
Fx |  | com.codename1.gpu.shaders.Fx | Effects: energy, magic, damage and sci-fi surfaces. | 
GltfLoader |  | com.codename1.gpu.GltfLoader | Loads a Mesh from a glTF 2.0 model so applications can render real authored geometry rather than only the built in Primitives. | 
GLTFLoader | GLTFLoader, glTF, glb, load 3D model, useGLTF, model viewer | com.codename1.gpu.scene.GLTFLoader | Loads a glTF 2.0 model (.glb, or .gltf with embedded buffers) into a tree of Object3Ds, as three.js GLTFLoader. | references/threejs-to-cn1.md
GltfScene |  | com.codename1.gpu.GltfScene | The whole of a glTF 2.0 file as plain data: every node of the scene graph, every triangle primitive, the materials, the skins and the animation clips. | 
GpuCapabilities |  | com.codename1.gpu.GpuCapabilities | Immutable description of the capabilities and limits of a GraphicsDevice. | 
GraphicsDevice |  | com.codename1.gpu.GraphicsDevice | The low level command surface of the 3D API, bound to a single RenderView and its GPU context. | 
GridHelper |  | com.codename1.gpu.scene.GridHelper | A square grid on the XZ plane, as three.js GridHelper, with the two centre lines in their own colour. | 
Group |  | com.codename1.gpu.scene.Group | An empty object that only holds children, as three.js Group. | 
HemisphereLight |  | com.codename1.gpu.scene.HemisphereLight | Sky color from above fading to ground color from below, as three.js HemisphereLight. | 
IcosahedronGeometry |  | com.codename1.gpu.scene.IcosahedronGeometry | A twenty sided solid, as three.js IcosahedronGeometry. | 
IndexBuffer |  | com.codename1.gpu.IndexBuffer | Holds the element indices used to assemble primitives from a VertexBuffer. | 
InstancedMesh | InstancedMesh, GPU instancing, thousands of copies, instanced draw | com.codename1.gpu.scene.InstancedMesh | Many copies of one geometry and material, each with its own transform and color, drawn as one object: forests, crowds, particle meshes. | references/threejs-to-cn1.md
KeyframeTrack |  | com.codename1.gpu.scene.KeyframeTrack | Keyframes of one property of one object, as three.js KeyframeTrack. | 
LatheGeometry |  | com.codename1.gpu.scene.LatheGeometry | A surface of revolution: a profile in the XY plane (x is the radius) swept around Y, as three.js LatheGeometry. | 
Layers |  | com.codename1.gpu.scene.Layers | Which of 32 layers an object is on, as three.js Layers. | 
Light |  | com.codename1.gpu.Light | A single directional light plus a global ambient term, consumed by lit materials (Material.Type.LAMBERT and Material.Type.PHONG). | 
Line |  | com.codename1.gpu.scene.Line | Draws a geometry's vertices as one connected line, as three.js Line. | 
LineBasicMaterial |  | com.codename1.gpu.scene.LineBasicMaterial | The material of a Line or LineSegments, as three.js LineBasicMaterial. | 
LineCurve3 |  | com.codename1.gpu.scene.LineCurve3 | A straight segment, as three.js LineCurve3. | 
LineDashedMaterial |  | com.codename1.gpu.scene.LineDashedMaterial | Dashed lines, as three.js LineDashedMaterial. | 
LineLoop |  | com.codename1.gpu.scene.LineLoop | A line through every vertex that closes back to the first, as three.js LineLoop. | 
LineSegments |  | com.codename1.gpu.scene.LineSegments | Draws a geometry's vertices as separate segments, one per pair, as three.js LineSegments. | 
Liquid |  | com.codename1.gpu.shaders.Liquid | Glowing and moving liquids, and the light water throws on what lies under it. | 
LOD |  | com.codename1.gpu.scene.LOD | Level of detail, as three.js LOD: several versions of one object, of which only the one for the camera's distance is drawn. | 
Material |  | com.codename1.gpu.Material | A declarative description of how a surface should be shaded. | 
Matrix4 |  | com.codename1.gpu.Matrix4 | Portable column-major 4x4 float matrix math used by the 3D API. | 
Mesh |  | com.codename1.gpu.Mesh | Renderable geometry: a VertexBuffer, an optional IndexBuffer and the PrimitiveType that ties the vertices into shapes. | 
MeshBasicMaterial |  | com.codename1.gpu.scene.MeshBasicMaterial | Flat color or texture, unaffected by lights, as three.js MeshBasicMaterial. | 
MeshDepthMaterial |  | com.codename1.gpu.scene.MeshDepthMaterial | Shades by distance from the camera, white at the near plane fading to black at the far plane, as three.js MeshDepthMaterial. | 
MeshLambertMaterial |  | com.codename1.gpu.scene.MeshLambertMaterial | Matte, diffuse-only lighting, as three.js MeshLambertMaterial. | 
MeshMatcapMaterial |  | com.codename1.gpu.scene.MeshMatcapMaterial | Takes its shading from a "material capture" image of a lit sphere, looked up by the view space normal, as three.js MeshMatcapMaterial. | 
MeshNode | THREE.Mesh, Mesh, 3D mesh object, MeshInstance3D, SCNGeometry node | com.codename1.gpu.scene.MeshNode | A geometry drawn with a material: three.js Mesh. | references/threejs-to-cn1.md
MeshNormalMaterial |  | com.codename1.gpu.scene.MeshNormalMaterial | Colours a surface by its view space normal, as three.js MeshNormalMaterial: facing the camera is blue, right red, up green. | 
MeshPhongMaterial |  | com.codename1.gpu.scene.MeshPhongMaterial | Shiny Blinn-Phong lighting, as three.js MeshPhongMaterial. | 
MeshPhysicalMaterial |  | com.codename1.gpu.scene.MeshPhysicalMaterial | MeshStandardMaterial with three.js MeshPhysicalMaterial's extra layers, as far as the engine shades them: | 
MeshStandardMaterial | MeshStandardMaterial, PBR material, metalness roughness, physically based material | com.codename1.gpu.scene.MeshStandardMaterial | Physically based metal/roughness shading, as three.js MeshStandardMaterial; the material most three.js scenes use. | references/threejs-to-cn1.md
MeshToonMaterial |  | com.codename1.gpu.scene.MeshToonMaterial | Cel shading in two tones, as three.js MeshToonMaterial without a gradient map: the lit side at full colour, the rest at 70%, plus ambient light. | 
Noise |  | com.codename1.gpu.shaders.Noise | Procedural noise built from ShaderNode math, so it runs in either stage on every backend and needs no texture. | 
Object3D | Object3D, scene graph, node, SCNNode, Spatial, transform hierarchy, parent child transform | com.codename1.gpu.scene.Object3D | The base of everything in a scene, shaped like three.js Object3D: a position, rotation and scale relative to a parent, and children that inherit its transform. | references/threejs-to-cn1.md
OBJLoader |  | com.codename1.gpu.scene.OBJLoader | Reads Wavefront .obj text into a Group, as three.js OBJLoader: one MeshNode per object, group and material (o, g, usemtl), faces of any size fanned into triangles, negative indices, normals computed when the file has... | 
OctahedronGeometry |  | com.codename1.gpu.scene.OctahedronGeometry | An eight sided solid, as three.js OctahedronGeometry. | 
OrbitControls | OrbitControls, orbit camera, rotate camera with drag, pinch zoom 3D, allowsCameraControl | com.codename1.gpu.scene.OrbitControls | Orbits a camera around a target point, as three.js OrbitControls: drag to rotate, pinch (or dolly) to zoom. | references/threejs-to-cn1.md
OrthographicCamera |  | com.codename1.gpu.scene.OrthographicCamera | A camera without perspective, as three.js OrthographicCamera. | 
Path |  | com.codename1.gpu.scene.Path | A 2D outline of lines and curves, as three.js Path: the holes of a Shape, and the base of Shape itself. | 
PerspectiveCamera |  | com.codename1.gpu.scene.PerspectiveCamera | A camera with perspective, as three.js PerspectiveCamera. | 
Plane |  | com.codename1.gpu.scene.Plane | An infinite plane, as three.js Plane: the points p where normal . | 
PlaneGeometry |  | com.codename1.gpu.scene.PlaneGeometry | A flat rectangle in the XY plane facing +Z, as three.js PlaneGeometry. | 
PointLight |  | com.codename1.gpu.scene.PointLight | Light from a point in every direction, as three.js PointLight. | 
Points |  | com.codename1.gpu.scene.Points | Draws each vertex of a geometry as a point: particles and star fields, as three.js Points. | 
PointsMaterial |  | com.codename1.gpu.scene.PointsMaterial | The material of a Points cloud, as three.js PointsMaterial. | 
PolyhedronGeometry |  | com.codename1.gpu.scene.PolyhedronGeometry | A convex polyhedron projected onto a sphere, optionally subdivided, as three.js PolyhedronGeometry. | 
PostProcess |  | com.codename1.gpu.PostProcess | Full screen effects applied to a rendered frame: bloom, a colour grade, vignette and film grain. | 
Primitives |  | com.codename1.gpu.Primitives | Factory helpers that build common Mesh primitives. | 
PrimitiveType |  | com.codename1.gpu.PrimitiveType | The geometric primitive a Mesh is assembled from. | 
QuadraticBezierCurve3 |  | com.codename1.gpu.scene.QuadraticBezierCurve3 | A quadratic Bezier curve, as three.js QuadraticBezierCurve3. | 
Quaternion |  | com.codename1.gpu.Quaternion | Portable quaternion math used by the 3D, AR and VR APIs. | 
QuaternionKeyframeTrack |  | com.codename1.gpu.scene.QuaternionKeyframeTrack | Keyframes of a quaternion, x, y, z, w per key, as three.js QuaternionKeyframeTrack. | 
Ray |  | com.codename1.gpu.scene.Ray | A half line from an origin, as three.js Ray. | 
Raycaster | Raycaster, picking, ray cast, hit test 3D, click on 3D object, intersect | com.codename1.gpu.scene.Raycaster | Finds which meshes a ray hits: tapping objects in a scene, as three.js Raycaster. | references/threejs-to-cn1.md
Renderer |  | com.codename1.gpu.Renderer | Application supplied callback that drives the contents of a RenderView. | 
RenderState |  | com.codename1.gpu.RenderState | Fixed function pipeline state attached to a Material: depth testing, alpha blending and face culling. | 
RenderView | OpenGL, Metal, SceneKit, GPU rendering, custom shader drawing, low-level 3D | com.codename1.gpu.RenderView | A Codename One component that hosts a hardware accelerated 3D rendering surface and drives an application supplied Renderer. | references/3d-graphics.md
RingGeometry |  | com.codename1.gpu.scene.RingGeometry | A flat annulus in the XY plane facing +Z, as three.js RingGeometry. | 
Scene |  | com.codename1.gpu.scene.Scene | The root of what is drawn, as three.js Scene: add meshes, lights and groups to it and hand it to a SceneView. | 
SceneCamera |  | com.codename1.gpu.scene.SceneCamera | The base of the scene cameras (three.js Camera). | 
SceneFont |  | com.codename1.gpu.scene.SceneFont | Glyph outlines of a font, as three.js Font; made by FontLoader and read by TextGeometry. | 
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
Shape |  | com.codename1.gpu.scene.Shape | A filled 2D outline with optional holes, as three.js Shape: the input of ShapeGeometry and ExtrudeGeometry. | 
ShapeGeometry |  | com.codename1.gpu.scene.ShapeGeometry | A flat, filled Shape on the XY plane facing +Z, as three.js ShapeGeometry. | 
ShapeUtils |  | com.codename1.gpu.scene.ShapeUtils | Polygon helpers, as three.js ShapeUtils: signed area, winding, and triangulation of an outline with holes. | 
Skeleton |  | com.codename1.gpu.scene.Skeleton | The bones of a skinned model and the inverse of each one's rest transform, as three.js Skeleton. | 
SkinnedMesh |  | com.codename1.gpu.scene.SkinnedMesh | A mesh deformed by a Skeleton, as three.js SkinnedMesh. | 
Sky |  | com.codename1.gpu.shaders.Sky | Sky domes: draw an inside-out sphere (Primitives.sphere(r, 24, 32, true)) around the camera with a Material.Type.UNLIT material and setFogged(false). | 
Sphere |  | com.codename1.gpu.scene.Sphere | A sphere, as three.js Sphere: bounds and overlap tests. | 
SphereGeometry |  | com.codename1.gpu.scene.SphereGeometry | A UV sphere centred on the origin, as three.js SphereGeometry. | 
SpotLight |  | com.codename1.gpu.scene.SpotLight | A cone of light from a point toward a target, as three.js SpotLight. | 
Sprite |  | com.codename1.gpu.scene.Sprite | A flat image that always faces the camera, as three.js Sprite: labels, particles drawn one by one, glows. | 
SpriteMaterial |  | com.codename1.gpu.scene.SpriteMaterial | The material of a Sprite, as three.js SpriteMaterial: an unlit colour or image that always faces the camera. | 
Surface |  | com.codename1.gpu.shaders.Surface | Man made and natural surfaces for Material.Type.PBR. | 
Terrain |  | com.codename1.gpu.shaders.Terrain | Ground. | 
TetrahedronGeometry |  | com.codename1.gpu.scene.TetrahedronGeometry | A four sided solid, as three.js TetrahedronGeometry. | 
TextGeometry |  | com.codename1.gpu.scene.TextGeometry | Extruded 3D text, as three.js TextGeometry: the font's outlines through ExtrudeGeometry. | 
Texture |  | com.codename1.gpu.Texture | A GPU texture. | 
Toon |  | com.codename1.gpu.shaders.Toon | Stylized, non photographic shading. | 
TorusGeometry |  | com.codename1.gpu.scene.TorusGeometry | A torus in the XY plane, as three.js TorusGeometry. | 
TorusKnotGeometry |  | com.codename1.gpu.scene.TorusKnotGeometry | A tube wound around a torus p times one way and q times the other, as three.js TorusKnotGeometry. | 
TrackballControls | TrackballControls, trackball, arcball, free rotate camera, rotate over the poles | com.codename1.gpu.scene.TrackballControls | Rotates a camera freely around a target, as three.js TrackballControls: unlike OrbitControls there is no up direction to keep, so the view can roll over the poles. | references/threejs-to-cn1.md
TransformControls | TransformControls, gizmo, translate gizmo, rotate gizmo, scale handles, manipulator, editor handles | com.codename1.gpu.scene.TransformControls | A gizmo that moves, turns or scales an object along one axis at a time, as three.js TransformControls. | references/threejs-to-cn1.md
TubeGeometry |  | com.codename1.gpu.scene.TubeGeometry | A tube swept along a curve, as three.js TubeGeometry. | 
Vector2 |  | com.codename1.gpu.scene.Vector2 | A 2D vector, as three.js Vector2: texture coordinates, pointer positions and shape points. | 
Vector3 |  | com.codename1.gpu.scene.Vector3 | A mutable 3D vector, shaped like three.js Vector3. | 
Vector4 |  | com.codename1.gpu.scene.Vector4 | A 4D vector, as three.js Vector4: homogeneous points and packed values. | 
VectorKeyframeTrack |  | com.codename1.gpu.scene.VectorKeyframeTrack | Keyframes of a position or scale, three floats per key, as three.js VectorKeyframeTrack. | 
VertexAttribute |  | com.codename1.gpu.VertexAttribute | Describes a single attribute (position, normal, texture coordinate, color) within a VertexFormat. | 
VertexBuffer |  | com.codename1.gpu.VertexBuffer | Holds interleaved vertex data for a Mesh. | 
VertexFormat |  | com.codename1.gpu.VertexFormat | An ordered, interleaved layout of VertexAttributes describing how the floats of a VertexBuffer are grouped into vertices. | 
Water |  | com.codename1.gpu.shaders.Water | Water surfaces. | 
WireframeGeometry |  | com.codename1.gpu.scene.WireframeGeometry | Every edge of a geometry's triangles, once each, as line segments: three.js WireframeGeometry. | 
