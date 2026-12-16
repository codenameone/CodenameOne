# com.codename1.presentation

Public API in `com.codename1.presentation` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Build |  | com.codename1.presentation.Build | One step of a slide's animation: an element appearing, leaving or drawing attention. | 
ChartElement |  | com.codename1.presentation.ChartElement | A chart on a slide: its data -- categories, named series of values, colors -- and its kind. | 
com.codename1.presentation |  | com.codename1.presentation | Presentations: slide decks read, shown, edited and written. | 
DiagramElement |  | com.codename1.presentation.DiagramElement | A diagram on a slide -- a process, a hierarchy, a cycle -- kept as what it means: nodes, the edges between them and how they are arranged. | 
Fill |  | com.codename1.presentation.Fill | How the inside of a shape or a slide's background is painted: nothing, one color, a two-color linear gradient, or a picture stretched over the area. | 
GroupElement |  | com.codename1.presentation.GroupElement | Elements moved, resized and rotated as one. | 
LineStyle |  | com.codename1.presentation.LineStyle | How the outline of a shape, or a line or connector, is drawn. | 
PictureElement |  | com.codename1.presentation.PictureElement | A picture on a slide, optionally cropped and outlined. | 
Presentation | slides, powerpoint, pptx, slideshow deck | com.codename1.presentation.Presentation | A slide presentation: slides of a common size, the theme they were designed with, and the formats it is read from and written to. | 
PresentationListener |  | com.codename1.presentation.PresentationListener | Notified when a PresentationModel's presentation is replaced, by an edit, an undo or a redo. | 
PresentationModel |  | com.codename1.presentation.PresentationModel | The editable, undoable facade of a Presentation, the way DocumentModel is for a word processing document. | 
ShapeElement |  | com.codename1.presentation.ShapeElement | A drawn shape -- rectangle, ellipse, arrow, star, line, connector -- with an optional fill, outline and text. | 
ShapeGeometry |  | com.codename1.presentation.ShapeGeometry | The outlines of the preset shapes, as com.codename1.ui.geom.GeneralPaths. | 
Slide |  | com.codename1.presentation.Slide | One slide: a background, elements in painting order, speaker notes, a transition and the builds that animate its elements. | 
SlideAnimation |  | com.codename1.presentation.SlideAnimation | The timing of a slide's builds and the frames of its transitions, as pure functions of progress. | 
SlideElement |  | com.codename1.presentation.SlideElement | Something placed on a slide: a shape, a picture, a table, a chart, a diagram or a group of them. | 
SlidePdfExport |  | com.codename1.presentation.SlidePdfExport | PDF export: one page per visible slide, at the slide's size in points, drawn by SlideRenderer with a painter over com.codename1.pdf.PdfCanvas. | 
SlideRenderer |  | com.codename1.presentation.SlideRenderer | Paints slides on a Graphics: thumbnails, the editor's canvas and the slide show all draw through this class, and PDF export draws the same elements with the same geometry. | 
SlideShow |  | com.codename1.presentation.SlideShow | Plays a presentation: slide transitions, builds, and charts that animate in as their slide appears. | 
SlideView |  | com.codename1.presentation.SlideView | An editor for a presentation: a strip of slide thumbnails, the slide being edited and its speaker notes. | 
TableElement |  | com.codename1.presentation.TableElement | A table on a slide. | 
TextBoxLayout |  | com.codename1.presentation.TextBoxLayout | The text of a shape laid out in its box: the word processing layout, where its first line starts, and how much it was shrunk to fit. | 
TextFrame |  | com.codename1.presentation.TextFrame | The text inside a shape: word processing blocks, laid out in the shape's box less its insets. | 
Theme |  | com.codename1.presentation.Theme | The colors and fonts a presentation is designed with. | 
Transition |  | com.codename1.presentation.Transition | How a slide comes on screen in a slide show, and when the show moves on from it. | 
