# com.codename1.gpu

Public API in `com.codename1.gpu` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Camera |  | com.codename1.gpu.Camera | A perspective or orthographic camera. | 
ColorLuts |  | com.codename1.gpu.ColorLuts | Builds colour lookup strips for PostProcess.setColorLut. | 
com.codename1.gpu |  | com.codename1.gpu | Low level GPU accelerated graphics API for Codename One. | 
com.codename1.gpu.shader |  | com.codename1.gpu.shader | Portable custom shading for com.codename1.gpu. | 
com.codename1.gpu.shaders |  | com.codename1.gpu.shaders | A library of ready made shaders built on com.codename1.gpu.shader, to mix and match into a scene: water, terrain, foliage, surfaces, toon styles, effects, liquids and skies, plus ScenePresets that set the light, sky a... | 
Environment |  | com.codename1.gpu.Environment | The atmosphere every draw is shaded in: fog, the sky and ground colours that light a surface from above and below, and how the result is exposed and tone mapped to the display. | 
EnvironmentMaps |  | com.codename1.gpu.EnvironmentMaps | Bakes the environment map that image based lighting reads (Environment.setEnvironmentMap): what a shiny or rough surface reflects, and the soft light every surface receives from all around it. | 
Foliage |  | com.codename1.gpu.shaders.Foliage | Plants that move in the wind. | 
Fx |  | com.codename1.gpu.shaders.Fx | Effects: energy, magic, damage and sci-fi surfaces. | 
GltfLoader |  | com.codename1.gpu.GltfLoader | Loads a Mesh from a glTF 2.0 model so applications can render real authored geometry rather than only the built in Primitives. | 
GltfScene |  | com.codename1.gpu.GltfScene | The whole of a glTF 2.0 file as plain data: every node of the scene graph, every triangle primitive, the materials, the skins and the animation clips. | 
GpuCapabilities |  | com.codename1.gpu.GpuCapabilities | Immutable description of the capabilities and limits of a GraphicsDevice. | 
GraphicsDevice |  | com.codename1.gpu.GraphicsDevice | The low level command surface of the 3D API, bound to a single RenderView and its GPU context. | 
IndexBuffer |  | com.codename1.gpu.IndexBuffer | Holds the element indices used to assemble primitives from a VertexBuffer. | 
Light |  | com.codename1.gpu.Light | A single directional light plus a global ambient term, consumed by lit materials (Material.Type.LAMBERT and Material.Type.PHONG). | 
Liquid |  | com.codename1.gpu.shaders.Liquid | Glowing and moving liquids, and the light water throws on what lies under it. | 
Material |  | com.codename1.gpu.Material | A declarative description of how a surface should be shaded. | 
Matrix4 |  | com.codename1.gpu.Matrix4 | Portable column-major 4x4 float matrix math used by the 3D API. | 
Mesh |  | com.codename1.gpu.Mesh | Renderable geometry: a VertexBuffer, an optional IndexBuffer and the PrimitiveType that ties the vertices into shapes. | 
Noise |  | com.codename1.gpu.shaders.Noise | Procedural noise built from ShaderNode math, so it runs in either stage on every backend and needs no texture. | 
PostProcess |  | com.codename1.gpu.PostProcess | Full screen effects applied to a rendered frame: bloom, a colour grade, vignette and film grain. | 
Primitives |  | com.codename1.gpu.Primitives | Factory helpers that build common Mesh primitives. | 
PrimitiveType |  | com.codename1.gpu.PrimitiveType | The geometric primitive a Mesh is assembled from. | 
Quaternion |  | com.codename1.gpu.Quaternion | Portable quaternion math used by the 3D, AR and VR APIs. | 
Renderer |  | com.codename1.gpu.Renderer | Application supplied callback that drives the contents of a RenderView. | 
RenderState |  | com.codename1.gpu.RenderState | Fixed function pipeline state attached to a Material: depth testing, alpha blending and face culling. | 
RenderView | 3D, OpenGL, Metal, SceneKit, three.js, GPU rendering, glTF, 3D model viewer | com.codename1.gpu.RenderView | A Codename One component that hosts a hardware accelerated 3D rendering surface and drives an application supplied Renderer. | references/3d-graphics.md
ScenePresets |  | com.codename1.gpu.shaders.ScenePresets | Complete looks: a sun, the sky's light, fog, tone mapping, post effects and a matching Sky dome, tuned to work together. | 
ShaderEmitter |  | com.codename1.gpu.shader.ShaderEmitter | Prints ShaderNode graphs as statements of one shading language. | 
ShaderEvaluator |  | com.codename1.gpu.shader.ShaderEvaluator | Evaluates ShaderNode graphs on the CPU, with the same results the GPU computes from the same graph. | 
ShaderMaterial |  | com.codename1.gpu.shader.ShaderMaterial | Custom shading for a com.codename1.gpu.Material: a set of ShaderNode graphs, each replacing one input of the engine's own shader. | 
ShaderNode |  | com.codename1.gpu.shader.ShaderNode | One value in a portable shader: a constant, a uniform, a built-in input such as the world position, a texture sample, or an operation on other nodes. | 
ShaderType |  | com.codename1.gpu.shader.ShaderType | The value type of a ShaderNode. | 
Shading |  | com.codename1.gpu.shaders.Shading | Small building blocks most surface shaders share: view dependent terms, fades, world space texture coordinates and signed distance shapes. | 
Sky |  | com.codename1.gpu.shaders.Sky | Sky domes: draw an inside-out sphere (Primitives.sphere(r, 24, 32, true)) around the camera with a Material.Type.UNLIT material and setFogged(false). | 
Surface |  | com.codename1.gpu.shaders.Surface | Man made and natural surfaces for Material.Type.PBR. | 
Terrain |  | com.codename1.gpu.shaders.Terrain | Ground. | 
Texture |  | com.codename1.gpu.Texture | A GPU texture. | 
Toon |  | com.codename1.gpu.shaders.Toon | Stylized, non photographic shading. | 
VertexAttribute |  | com.codename1.gpu.VertexAttribute | Describes a single attribute (position, normal, texture coordinate, color) within a VertexFormat. | 
VertexBuffer |  | com.codename1.gpu.VertexBuffer | Holds interleaved vertex data for a Mesh. | 
VertexFormat |  | com.codename1.gpu.VertexFormat | An ordered, interleaved layout of VertexAttributes describing how the floats of a VertexBuffer are grouped into vertices. | 
Water |  | com.codename1.gpu.shaders.Water | Water surfaces. | 
