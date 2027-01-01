# com.codename1.ui.editor

Public API in `com.codename1.ui.editor` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CodePureEditor |  | com.codename1.ui.editor.CodePureEditor | The pure code editor backend. | 
CodeView |  | com.codename1.ui.editor.CodeView | The pure code editor surface. | 
com.codename1.ui.editor |  | com.codename1.ui.editor | The pure Codename One text editing engine that backs com.codename1.ui.RichTextArea and com.codename1.ui.CodeEditor. | 
EditorDocument |  | com.codename1.ui.editor.EditorDocument | The plain text backing store shared by the pure Codename One editors. | 
EditorHost |  | com.codename1.ui.editor.EditorHost | The bridge a pure editor view uses to reach the owning editor component and, through it, the platform text input source. | 
EditorView |  | com.codename1.ui.editor.EditorView | The pure Codename One text editing surface. | 
HtmlImporter |  | com.codename1.ui.editor.HtmlImporter | Parses an HTML string into the pure rich text editor model (plain text plus per character TextStyle and per paragraph RichBlocks.BlockAttr). | 
HtmlSerializer |  | com.codename1.ui.editor.HtmlSerializer | Serializes the pure rich text editor model (text + InlineStyles + RichBlocks) back into an HTML string for RichTextArea#getHtml. | 
InlineStyles |  | com.codename1.ui.editor.InlineStyles | The per character inline style model for the pure rich text editor. | 
LanguageDef |  | com.codename1.ui.editor.LanguageDef | Describes the lexical rules of a programming language for the pure code editor's tokenizer: its keyword set, comment styles, string delimiters and number syntax. | 
LatexSyntax |  | com.codename1.ui.editor.LatexSyntax | Highlighting and validation for LaTeX source in a CodeEditor. | 
MarkupSyntax |  | com.codename1.ui.editor.MarkupSyntax | Highlighting and validation for Markdown and AsciiDoc source in a CodeEditor. | 
PureEditor |  | com.codename1.ui.editor.PureEditor | The pure Codename One editor backend. | 
RichBlocks |  | com.codename1.ui.editor.RichBlocks | The per paragraph block attribute model for the pure rich text editor. | 
RichPureEditor |  | com.codename1.ui.editor.RichPureEditor | The pure rich text editor backend. | 
RichRunPainter |  | com.codename1.ui.editor.RichRunPainter | Shared inline-run styling primitive for the rich text subsystem: it turns a TextStyle plus a paragraph block type into a concrete pixel size and derived Font, and paints one styled run (foreground color, highlight bac... | 
RichTextImporter |  | com.codename1.ui.editor.RichTextImporter | Parses supported rich-text interchange formats into the shared editor model. | 
RichTextSerializer |  | com.codename1.ui.editor.RichTextSerializer | Serializes the native rich-text model directly to its requested interchange format. | 
RichView |  | com.codename1.ui.editor.RichView | The pure rich text editor surface. | 
SyntaxHighlighter | syntax highlighting, code coloring | com.codename1.ui.editor.SyntaxHighlighter | A pluggable incremental syntax highlighter for CodeEditor. | 
SyntaxHighlightResult |  | com.codename1.ui.editor.SyntaxHighlightResult | Result of highlighting one source line, including the opaque state passed to the following line. | 
SyntaxToken |  | com.codename1.ui.editor.SyntaxToken | One highlighted source span. | 
TextStyle |  | com.codename1.ui.editor.TextStyle | An immutable inline text style (bold / italic / underline / strike, foreground color, highlight color and relative font size) used by the pure rich text editor. | 
ThemePalette |  | com.codename1.ui.editor.ThemePalette | The color palette for the pure code editor, mirroring the light (GitHub style) and dark (VS Code style) themes used by the previous BrowserComponent backend so switching backends is visually consistent. | 
Tokenizer |  | com.codename1.ui.editor.Tokenizer | A small, allocation light, stateful lexer for the pure code editor. | 
TouchSelection |  | com.codename1.ui.editor.TouchSelection | The touch selection chrome a text editor shows after a long press: a draggable handle at each end of the selection and a context toolbar with Copy, Cut, Paste and Select All. | 
UndoManager |  | com.codename1.ui.editor.UndoManager | A compact undo / redo stack for the pure editors. | 
WordCharacters |  | com.codename1.ui.editor.WordCharacters | Unicode 16.0.0 letters, marks, decimal digits and underscore. | 
