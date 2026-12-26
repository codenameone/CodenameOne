# com.codename1.wordprocessing

Public API in `com.codename1.wordprocessing` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Block |  | com.codename1.wordprocessing.Block | One top-level unit of a Document's body: a Paragraph, a Table or a Picture. | 
BlockFilter |  | com.codename1.wordprocessing.BlockFilter | Rewrites a block before a DocumentModel takes it in. | 
BlockXml |  | com.codename1.wordprocessing.BlockXml | The .cn1doc XML of a list of blocks, for formats that hold document text inside their own files. | 
Bookmarks |  | com.codename1.wordprocessing.Bookmarks | Named bookmarks and the cross-references that point at them. | 
com.codename1.wordprocessing |  | com.codename1.wordprocessing | Word-processing documents. | 
Comment |  | com.codename1.wordprocessing.Comment | A review comment anchored to a range of the document: from an offset in one paragraph to an offset in the same or a later one. | 
ContentControl |  | com.codename1.wordprocessing.ContentControl | A content control: a region of a form-like document that holds one kind of value, such as free text, a check box, a choice from a list or a date, labelled with a tag and a title. | 
DesignSystem |  | com.codename1.wordprocessing.DesignSystem | A set of typographic rules the design wizard (DocumentDesigner) applies to a document: a heading and a body font, each with fallbacks, a base size and a modular scale ratio, the line length to aim for and a small pale... | 
DocTheme |  | com.codename1.wordprocessing.DocTheme | A document theme: a named palette, a heading and a body font, and the style set, paragraph spacing and shape effects the Design tab picks. | 
Document |  | com.codename1.wordprocessing.Document | An immutable word-processing document: a list of Blocks (paragraphs, tables and pictures), the page they are laid out on and a title. | 
DocumentCompare |  | com.codename1.wordprocessing.DocumentCompare | Compares two versions of a document and answers the newer one with every difference marked as a tracked change, the way a word processor's Compare does: accepting all of them gives the revised document, rejecting all... | 
DocumentDesigner |  | com.codename1.wordprocessing.DocumentDesigner | The design wizard: reads what each block of a document is -- title, heading, body, list, quote, caption, figure, table -- including paragraphs that only look like headings, and restyles the document by a DesignSystem'... | 
DocumentEditor | word processor, docx editor, rich document editor | com.codename1.wordprocessing.DocumentEditor | A DocumentView with its embedded components alive: each component box on screen holds a real Codename One component, made by the factory EmbeddedComponents has for its type, that the user can tap, drag and type into. | 
DocumentLayout |  | com.codename1.wordprocessing.DocumentLayout | A document broken into pages: every line, table, picture and footnote placed, in points. | 
DocumentListener |  | com.codename1.wordprocessing.DocumentListener | Notified when a DocumentModel's document is replaced, by an edit, an undo or a redo. | 
DocumentModel |  | com.codename1.wordprocessing.DocumentModel | The editable state behind a document view: the current immutable Document, its listeners and its undo history. | 
DocumentOutline |  | com.codename1.wordprocessing.DocumentOutline | How an outline view shows a document: each paragraph indented by its outline level, with the levels below a chosen one hidden, collapsed headings hiding what they head, and body text optionally cut to its first line o... | 
DocumentReconciler |  | com.codename1.wordprocessing.DocumentReconciler | Brings a DocumentModel in line with a freshly parsed copy of the same document while keeping the identity of every block that survived. | 
DocumentReferences |  | com.codename1.wordprocessing.DocumentReferences | The reference apparatus of a long document: captions numbered by SEQ fields, citations (CITATION fields naming a Source) and the bibliography built from them, index entries (XE fields) and the index, and authorities (... | 
DocumentView |  | com.codename1.wordprocessing.DocumentView | Shows a document as pages and edits it, the way DataGrid shows and edits a Sheet. | 
DrawingGraphic |  | com.codename1.wordprocessing.DrawingGraphic | The editable source of a composite drawing: a SmartArt diagram, a chart or an ink drawing. | 
DrawingShape |  | com.codename1.wordprocessing.DrawingShape | What a floating drawing draws: a preset outline from ShapeGeometry, its fill and outline, and an optional frame of text. | 
EffectsMeasurer |  | com.codename1.wordprocessing.EffectsMeasurer | Applies a run's character effects to another measurer: capitals and small capitals, character spacing, horizontal scale and hidden text. | 
EmbeddedComponent |  | com.codename1.wordprocessing.EmbeddedComponent | A live Codename One component placed in a document's text, such as a chart, a map, a button or a form. | 
EmbeddedComponents |  | com.codename1.wordprocessing.EmbeddedComponents | The registry that turns an EmbeddedComponent -- a type name and a state string in a document -- into a live Codename One component, and back. | 
Equation |  | com.codename1.wordprocessing.Equation | An equation inside a paragraph's text: a math tree kept as its canonical linear text (MathLinear), drawn either built up ("professional") or as that linear text, and either inline with the text or as a display equatio... | 
Field |  | com.codename1.wordprocessing.Field | A field: an instruction such as PAGE, DATE \@ "d MMMM yyyy" or =SUM(ABOVE) with the result it last produced. | 
HeaderFooters |  | com.codename1.wordprocessing.HeaderFooters | The headers and footers of one section: the default pair, and optionally a first-page pair and an even-page pair. | 
Inline |  | com.codename1.wordprocessing.Inline | Content that sits inside a paragraph's text and takes one character there, RichText.OBJECT: a Field, a Note reference, a Picture placed in the line, or an EmbeddedComponent. | 
LayoutItem |  | com.codename1.wordprocessing.LayoutItem | One thing drawn on a laid out page: a piece of text, a filled or stroked rectangle, a line, a picture or the box of an embedded component. | 
LayoutPage |  | com.codename1.wordprocessing.LayoutPage | One page of a DocumentLayout: its size and everything drawn on it, in painting order. | 
LayoutPainter |  | com.codename1.wordprocessing.LayoutPainter | Paints laid out items on a Graphics, the way DocumentView paints its pages. | 
LineBreaking |  | com.codename1.wordprocessing.LineBreaking | The rules the layout breaks lines by beyond spaces: East Asian line breaking (kinsoku) and the hyphenation of words. | 
MailMerge |  | com.codename1.wordprocessing.MailMerge | Fields and mail merge over a document: updating fields, and merging a data source -- comma separated text or the cells of a sheet, header row first -- into the MERGEFIELD, ADDRESSBLOCK and GREETINGLINE fields of a tem... | 
MarkupIssue |  | com.codename1.wordprocessing.MarkupIssue | Something in a document that a markup format cannot hold, found by MarkupProfile.check. | 
MarkupProfile |  | com.codename1.wordprocessing.MarkupProfile | What a markup format keeps of a document, so an editor can offer only that. | 
MathLinear |  | com.codename1.wordprocessing.MathLinear | The linear format of an equation, a subset of UnicodeMath that also accepts the common LaTeX spellings: x^2, a_i, (a+b)/c, sqrt(x), \sqrt3{x}, \frac{a}{b}, \sum_(i=1)^n i, \int_0^1 f, \matrix(a&b@c&d), \hat x, "normal... | 
MathNode |  | com.codename1.wordprocessing.MathNode | One node of an equation's math tree, as Equation parses it from its linear text and the DOCX and ODT readers build it: a row, a plain run, a fraction, a root, a script, an n-ary operator with limits, a delimited group... | 
Measurer |  | com.codename1.wordprocessing.Measurer | Measures text for DocumentLayout, in points. | 
Note |  | com.codename1.wordprocessing.Note | A footnote or endnote, placed in the text where its reference mark goes. | 
NoteNumbering |  | com.codename1.wordprocessing.NoteNumbering | How footnotes or endnotes are numbered: the format of the mark, where counting restarts, the number counting starts at and where the notes are placed. | 
PageSpec |  | com.codename1.wordprocessing.PageSpec | Immutable page geometry in points: paper size and the four margins. | 
Paragraph |  | com.codename1.wordprocessing.Paragraph | An immutable paragraph: styled text plus the paragraph's own layout. | 
PdfExport |  | com.codename1.wordprocessing.PdfExport | Writes a laid out document as PDF, page for page as DocumentView shows it. | 
PdfMeasurer |  | com.codename1.wordprocessing.PdfMeasurer | Measures with the fonts a PDF is drawn in, so a document paginates identically on screen and on paper. | 
Picture |  | com.codename1.wordprocessing.Picture | An immutable picture block: the original encoded image bytes, kept as they were read so a document written back carries the same image, plus its displayed size in points. | 
PictureFormat |  | com.codename1.wordprocessing.PictureFormat | How a picture is shown beyond its size and placement: cropping, a border, transparency, brightness and contrast corrections, a grayscale recoloring and a drop shadow. | 
PositionalTab |  | com.codename1.wordprocessing.PositionalTab | A positional tab: a tab that stops at a place relative to the margins or the indents rather than at the paragraph's tab stops (WordprocessingML's w:ptab). | 
Revision |  | com.codename1.wordprocessing.Revision | A tracked change on a run of text: who inserted or deleted it and when. | 
RichText |  | com.codename1.wordprocessing.RichText | Immutable styled text: a sequence of runs, each a string with one TextStyle, and inline objects -- fields, note references, pictures and embedded components -- each of which takes exactly one character, OBJECT. | 
RichTextDocuments |  | com.codename1.wordprocessing.RichTextDocuments | Moves content between a RichTextArea and a Document, so the light editor and the paged one can work on the same text. | 
ScreenMeasurer |  | com.codename1.wordprocessing.ScreenMeasurer | Measures text with the platform fonts DocumentView draws it in. | 
SectionBreak |  | com.codename1.wordprocessing.SectionBreak | Starts a new section: the blocks after it, up to the next break, are laid out on the page this break gives, with its margins, orientation and columns. | 
Source |  | com.codename1.wordprocessing.Source | A bibliography source that citations name by its tag: a book, an article or a web page. | 
StyleDef |  | com.codename1.wordprocessing.StyleDef | A named style definition kept in the document: the character formatting a paragraph in the style takes. | 
SubDocuments |  | com.codename1.wordprocessing.SubDocuments | Master documents: sections whose content is another file, a sub-document. | 
Table |  | com.codename1.wordprocessing.Table | An immutable table: a rectangular grid of cells, each holding its own blocks (paragraphs, pictures and nested tables), with optional merged ranges. | 
TableBinding |  | com.codename1.wordprocessing.TableBinding | Keeps a table of a document and a live Sheet in step, so the table can be edited in a DataGrid with Excel formulas, sorting and a formula bar, and the document follows. | 
TableOfContents |  | com.codename1.wordprocessing.TableOfContents | A table of contents: the Word TOC field, its switches and the entries it generates. | 
TableSheets |  | com.codename1.wordprocessing.TableSheets | Moves tables between documents and spreadsheets, so a table's numbers and formulas are calculated by the same engine as a Workbook's. | 
TabStop |  | com.codename1.wordprocessing.TabStop | A tab stop: where the text after a tab character lines up. | 
TextBreak |  | com.codename1.wordprocessing.TextBreak | A page or column break inside a paragraph's text: what follows it starts on the next page, or in the next column. | 
TextPosition |  | com.codename1.wordprocessing.TextPosition | A place between two characters of a paragraph: the caret position a point on a page maps to. | 
TextStyle |  | com.codename1.wordprocessing.TextStyle | Immutable character formatting for a run of text. | 
