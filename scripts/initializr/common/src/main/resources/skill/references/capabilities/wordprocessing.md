# com.codename1.wordprocessing

Public API in `com.codename1.wordprocessing` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Block |  | com.codename1.wordprocessing.Block | One top-level unit of a Document's body: a Paragraph, a Table or a Picture. | 
BlockXml |  | com.codename1.wordprocessing.BlockXml | The .cn1doc XML of a list of blocks, for formats that hold document text inside their own files. | 
com.codename1.wordprocessing |  | com.codename1.wordprocessing | Word-processing documents. | 
Comment |  | com.codename1.wordprocessing.Comment | A review comment anchored to a range of the document: from an offset in one paragraph to an offset in the same or a later one. | 
Document |  | com.codename1.wordprocessing.Document | An immutable word-processing document: a list of Blocks (paragraphs, tables and pictures), the page they are laid out on and a title. | 
DocumentEditor | word processor, docx editor, rich document editor | com.codename1.wordprocessing.DocumentEditor | A DocumentView with its embedded components alive: each component box on screen holds a real Codename One component, made by the factory EmbeddedComponents has for its type, that the user can tap, drag and type into. | 
DocumentLayout |  | com.codename1.wordprocessing.DocumentLayout | A document broken into pages: every line, table, picture and footnote placed, in points. | 
DocumentListener |  | com.codename1.wordprocessing.DocumentListener | Notified when a DocumentModel's document is replaced, by an edit, an undo or a redo. | 
DocumentModel |  | com.codename1.wordprocessing.DocumentModel | The editable state behind a document view: the current immutable Document, its listeners and its undo history. | 
DocumentView |  | com.codename1.wordprocessing.DocumentView | Shows a document as pages and edits it, the way DataGrid shows and edits a Sheet. | 
EmbeddedComponent |  | com.codename1.wordprocessing.EmbeddedComponent | A live Codename One component placed in a document's text, such as a chart, a map, a button or a form. | 
EmbeddedComponents |  | com.codename1.wordprocessing.EmbeddedComponents | The registry that turns an EmbeddedComponent -- a type name and a state string in a document -- into a live Codename One component, and back. | 
Field |  | com.codename1.wordprocessing.Field | A field: an instruction such as PAGE, DATE \@ "d MMMM yyyy" or =SUM(ABOVE) with the result it last produced. | 
Inline |  | com.codename1.wordprocessing.Inline | Content that sits inside a paragraph's text and takes one character there, RichText.OBJECT: a Field, a Note reference, a Picture placed in the line, or an EmbeddedComponent. | 
LayoutItem |  | com.codename1.wordprocessing.LayoutItem | One thing drawn on a laid out page: a piece of text, a filled or stroked rectangle, a line, a picture or the box of an embedded component. | 
LayoutPage |  | com.codename1.wordprocessing.LayoutPage | One page of a DocumentLayout: its size and everything drawn on it, in painting order. | 
LayoutPainter |  | com.codename1.wordprocessing.LayoutPainter | Paints laid out items on a Graphics, the way DocumentView paints its pages. | 
Measurer |  | com.codename1.wordprocessing.Measurer | Measures text for DocumentLayout, in points. | 
Note |  | com.codename1.wordprocessing.Note | A footnote or endnote, placed in the text where its reference mark goes. | 
PageSpec |  | com.codename1.wordprocessing.PageSpec | Immutable page geometry in points: paper size and the four margins. | 
Paragraph |  | com.codename1.wordprocessing.Paragraph | An immutable paragraph: styled text plus the paragraph's own layout. | 
PdfExport |  | com.codename1.wordprocessing.PdfExport | Writes a laid out document as PDF, page for page as DocumentView shows it. | 
PdfMeasurer |  | com.codename1.wordprocessing.PdfMeasurer | Measures with the fonts a PDF is drawn in, so a document paginates identically on screen and on paper. | 
Picture |  | com.codename1.wordprocessing.Picture | An immutable picture block: the original encoded image bytes, kept as they were read so a document written back carries the same image, plus its displayed size in points. | 
Revision |  | com.codename1.wordprocessing.Revision | A tracked change on a run of text: who inserted or deleted it and when. | 
RichText |  | com.codename1.wordprocessing.RichText | Immutable styled text: a sequence of runs, each a string with one TextStyle, and inline objects -- fields, note references, pictures and embedded components -- each of which takes exactly one character, OBJECT. | 
RichTextDocuments |  | com.codename1.wordprocessing.RichTextDocuments | Moves content between a RichTextArea and a Document, so the light editor and the paged one can work on the same text. | 
ScreenMeasurer |  | com.codename1.wordprocessing.ScreenMeasurer | Measures text with the platform fonts DocumentView draws it in. | 
SectionBreak |  | com.codename1.wordprocessing.SectionBreak | Starts a new section: the blocks after it, up to the next break, are laid out on the page this break gives, with its margins, orientation and columns. | 
Table |  | com.codename1.wordprocessing.Table | An immutable table: a rectangular grid of cells, each holding its own blocks (paragraphs, pictures and nested tables), with optional merged ranges. | 
TableBinding |  | com.codename1.wordprocessing.TableBinding | Keeps a table of a document and a live Sheet in step, so the table can be edited in a DataGrid with Excel formulas, sorting and a formula bar, and the document follows. | 
TableSheets |  | com.codename1.wordprocessing.TableSheets | Moves tables between documents and spreadsheets, so a table's numbers and formulas are calculated by the same engine as a Workbook's. | 
TabStop |  | com.codename1.wordprocessing.TabStop | A tab stop: where the text after a tab character lines up. | 
TextPosition |  | com.codename1.wordprocessing.TextPosition | A place between two characters of a paragraph: the caret position a point on a page maps to. | 
TextStyle |  | com.codename1.wordprocessing.TextStyle | Immutable character formatting for a run of text. | 
