# com.codename1.art

Public API in `com.codename1.art` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AdjustmentNode |  | com.codename1.art.AdjustmentNode | An adjustment layer: changes the colors of everything painted below it in the same group, as Photoshop's levels, curves or hue/saturation layers do. | 
ArtComment |  | com.codename1.art.ArtComment | A comment on an artwork: a thread root, or a reply to one. | 
ArtDocument |  | com.codename1.art.ArtDocument | An artwork: a canvas size and a tree of nodes. | 
ArtEditor | drawing app, vector editor, image editor, photoshop psd, figma import | com.codename1.art.ArtEditor | A simple vector and raster editor: an ArtView with a tool bar, a layers panel and an inspector. | 
ArtFonts |  | com.codename1.art.ArtFonts | Maps the font families an artwork names to Codename One fonts. | 
ArtFormats |  | com.codename1.art.ArtFormats | Opens a graphics document in whichever format it is: PSD or PSB, SVG, Sketch, .cn1gfx, or Figma REST API JSON. | 
ArtImages |  | com.codename1.art.ArtImages | Encodes rasters as PNG and decodes PNG, JPEG and other image bytes into rasters. | 
ArtListener |  | com.codename1.art.ArtListener | Notified when an ArtModel changes: an edit, an undo, a redo or a new selection. | 
ArtModel |  | com.codename1.art.ArtModel | An editable, undoable ArtDocument with a selection. | 
ArtNode |  | com.codename1.art.ArtNode | One element of an artwork: a group, shape, text, image or adjustment layer. | 
ArtPaint |  | com.codename1.art.ArtPaint | What fills a shape, a stroke or text: a color, a gradient or an image. | 
ArtRenderer |  | com.codename1.art.ArtRenderer | Paints an ArtDocument into pixels. | 
ArtView |  | com.codename1.art.ArtView | Shows an ArtModel's document, with panning, pinch zoom, hit testing and the selection drawn over it. | 
BlendMode |  | com.codename1.art.BlendMode | How a layer's colors combine with what is already painted below it. | 
Colors |  | com.codename1.art.Colors | Parses and formats CSS colors. | 
com.codename1.art |  | com.codename1.art | Layered artwork: vector shapes, text and raster layers that can be loaded, rendered, changed and saved. | 
com.codename1.art.effects |  | com.codename1.art.effects | Effects applied to artwork layers: shadows, glows, blurs, strokes, overlays, bevels, color adjustments and SVG filter graphs. | 
Compositor |  | com.codename1.art.Compositor | Software compositing of ARGB pixel arrays. | 
Effect |  | com.codename1.art.effects.Effect | An effect: a kind and its parameters. | 
EffectContext |  | com.codename1.art.effects.EffectContext | What an effect needs to know about where it is applied. | 
Effects |  | com.codename1.art.effects.Effects | Factories for every effect kind, and the code that applies them. | 
FigmaClient |  | com.codename1.art.FigmaClient | Fetches a file from Figma's REST API and reads it into an ArtDocument. | 
FigmaReader |  | com.codename1.art.FigmaReader | Reads a Figma file from the JSON of Figma's REST API (GET /v1/files/:key) into an ArtDocument. | 
GradientPaint |  | com.codename1.art.GradientPaint | A linear, radial or conic gradient. | 
GroupNode |  | com.codename1.art.GroupNode | A node that holds other nodes, painted first to last. | 
ImagePaint |  | com.codename1.art.ImagePaint | Fills with an image, stretched or tiled. | 
ImportNote |  | com.codename1.art.ImportNote | Something a reader met that it could not represent exactly, such as an SVG animation. | 
Matrix |  | com.codename1.art.Matrix | An immutable 2D affine transform, in SVG's matrix(a b c d e f) order. | 
NativeFormat |  | com.codename1.art.NativeFormat | The .cn1gfx container: a ZIP holding document.json and every raster as a PNG under images/. | 
PathData |  | com.codename1.art.PathData | Parses SVG path data (the d attribute) into a GeneralPath. | 
PsdReader |  | com.codename1.art.PsdReader | Reads Photoshop PSD and PSB files into an ArtDocument. | 
PsdWriter |  | com.codename1.art.PsdWriter | Writes an ArtDocument as a layered Photoshop PSD: RGB, 8 bits per channel, RLE. | 
Raster |  | com.codename1.art.Raster | A rectangle of non-premultiplied 0xAARRGGBB pixels with a position. | 
RasterNode |  | com.codename1.art.RasterNode | A bitmap layer. | 
ShapeNode |  | com.codename1.art.ShapeNode | A vector shape: a path with any number of fills and strokes, painted in order. | 
Shapes |  | com.codename1.art.Shapes | Paths for the basic shapes. | 
SketchReader |  | com.codename1.art.SketchReader | Reads Sketch files (Sketch 43 and later: a ZIP of JSON) into an ArtDocument. | 
SolidPaint |  | com.codename1.art.SolidPaint | A single color. | 
StrokeStyle |  | com.codename1.art.StrokeStyle | How a shape's outline is drawn: paint, width, caps, joins, dashes and alignment. | 
SvgReader |  | com.codename1.art.SvgReader | Reads SVG 1.1 and SVG 2 static documents into an ArtDocument. | 
SvgWriter |  | com.codename1.art.SvgWriter | Writes an ArtDocument as SVG. | 
TextNode |  | com.codename1.art.TextNode | Styled text. | 
TextRun |  | com.codename1.art.TextRun | A stretch of text with one style. | 
