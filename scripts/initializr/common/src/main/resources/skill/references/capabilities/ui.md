# com.codename1.ui

Public API in `com.codename1.ui`.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractDialog |  | com.codename1.ui.AbstractDialog | Shared dialog contract for Dialog and InteractionDialog. | 
AbstractEditorComponent |  | com.codename1.ui.AbstractEditorComponent | Base class for the pure Codename One visual editors (rich text and code). | 
AccessibilityColorVisionDeficiency |  | com.codename1.ui.AccessibilityColorVisionDeficiency | Describes a color-vision deficiency selected in the operating system or simulated by the Java SE simulator. | 
AnimationManager |  | com.codename1.ui.AnimationManager | Animation manager concentrates all of the animations for a given form into a single place that allows us to manage all mutations to a Form in a way the prevents collisions between mutations. | 
AutoCompleteTextComponent |  | com.codename1.ui.AutoCompleteTextComponent | A TextComponent version of com.codename1.ui.AutoCompleteTextField | 
AutoCompleteTextField | autocomplete, AutoCompleteTextView, typeahead, combobox with search, suggestions dropdown, datalist | com.codename1.ui.AutoCompleteTextField | An editable com.codename1.ui.TextField with completion suggestions that show up in a drop down menu while the user types in text. | references/ui-components.md
AutofillHint | autofill, autocomplete, autocomplete attribute, textContentType, UITextContentType, autofillHints, setAutofillHints, HintConstants, AutofillManager, password manager, Password AutoFill, save password, strong password, new-password, one-time-code, address autofill, credit card autofill, AutofillHints Flutter, autoComplete React Native | com.codename1.ui.AutofillHint | What a text field holds, in the vocabulary password managers and the platform autofill services match on. | 
BlockingDisallowedException |  | com.codename1.ui.BlockingDisallowedException | Exception that is thrown if attempting to run invokeAndBlock while blocking is disabled. | 
BrowserComponent | WebView, WKWebView, webview_flutter, embedded browser, iframe, JEditorPane html, render html, javascript bridge | com.codename1.ui.BrowserComponent | The browser component is an interface to an embeddable native platform browser on platforms that support embedding the native browser in place, if you need wide compatibility and flexibility you should check out the H... | references/ui-components.md
BrowserWindow |  | com.codename1.ui.BrowserWindow | Encapsulates a WebView that is contained in its own separate window when run on a Desktop (e.g. | 
Button | button, UIButton, JButton, ElevatedButton, TextButton, onClick, clickable | com.codename1.ui.Button | Button is the base class for several UI widgets allowing clickability. | references/ui-components.md
ButtonGroup | radio group, RadioGroup, exclusive selection, segmented control group | com.codename1.ui.ButtonGroup | This class is used to create a multiple-exclusion scope for com.codename1.ui.RadioButton. | 
Calendar | calendar view, month view, CalendarView, date grid, JCalendar | com.codename1.ui.Calendar | Date widget for selecting a date/time value. | 
CheckBox | checkbox, UISwitch (as check), Checkbox, JCheckBox, tick box | com.codename1.ui.CheckBox | CheckBox is a button that can be selected or deselected and displays its state to the user. | 
ClipboardContent | clipboard, copy paste, ClipboardManager, UIPasteboard, navigator.clipboard | com.codename1.ui.ClipboardContent | A set of alternative clipboard representations keyed by MIME type. | 
ClipboardDataProvider |  | com.codename1.ui.ClipboardDataProvider | Produces a clipboard or drag-and-drop representation on demand, so a payload that is expensive to build is only built if something actually asks for it. | 
CN | static helpers, convenience methods, isTablet, isPortrait, callSerially, invokeAndBlock, getProperty, execute url, open url | com.codename1.ui.CN | This is a global context static class designed for static import, this class allows us to write more terse code. | references/mobile-adaptability.md
CN1Constants |  | com.codename1.ui.CN1Constants | Common constants for Display and CN | 
CodeCompletion |  | com.codename1.ui.CodeCompletion | A single code completion proposal returned by a CodeCompletionProvider and shown in the CodeEditor completion popup. | 
CodeCompletionProvider |  | com.codename1.ui.CodeCompletionProvider | Supplies IDE style code completion proposals to a CodeEditor. | 
CodeDiagnostic |  | com.codename1.ui.CodeDiagnostic | A diagnostic (error / warning / information) shown in a CodeEditor as a squiggly underline over a source range, a marker in the line-number gutter and a tooltip carrying the message. | 
CodeEditor | code editor, syntax highlighting editor, Monaco, CodeMirror | com.codename1.ui.CodeEditor | An IDE style source code editor with syntax highlighting, a line-number gutter and asynchronous code completion. | 
CodeHoverProvider |  | com.codename1.ui.CodeHoverProvider | Supplies hover documentation to a CodeEditor: the text shown in a popup when the mouse rests on a word, or the word is long-pressed on a touch screen. | 
CodeLineHighlight |  | com.codename1.ui.CodeLineHighlight | A band of whole lines painted behind the text of a CodeEditor: the lines a change touched, the body of a method being inspected, the lines a search found. | 
CodeSelection |  | com.codename1.ui.CodeSelection | The selection of a CodeEditor, as CodeEditor#getSelection(com.codename1.util.SuccessCallback) reports it: two character offsets and the text between them. | 
CodeSignatureHelpProvider |  | com.codename1.ui.CodeSignatureHelpProvider | Supplies signature help to a CodeEditor: while the caret is inside the parentheses of a call, the editor shows the signature the provider gives above the line, and asks again as arguments are typed. | 
com.codename1.ui |  | com.codename1.ui | Main widget package containing the component/container "composite" similar both in terminology and design to Swing/AWT. | 
ComboBox | dropdown, select, Spinner (Android), JComboBox, picker list, DropdownButton, <select> | com.codename1.ui.ComboBox | A ComboBox is a list that allows only one selection at a time, when a user clicks the ComboBox a popup button with the full list of elements allows the selection of a single element. | references/ui-components.md
Command | action, menu item, toolbar action, MenuItem, UIBarButtonItem, Action (Swing) | com.codename1.ui.Command | The Command class provides a useful extension to the ActionListener interface in cases where the same functionality may be accessed by several controls. | 
CommonProgressAnimations |  | com.codename1.ui.CommonProgressAnimations | A collection of useful progress animations and utility methods. | 
Component |  | com.codename1.ui.Component | The component class is the basis of all UI widgets in Codename One, to arrange multiple components together we use the Container class which itself "IS A" Component subclass. | 
ComponentEdit |  | com.codename1.ui.ComponentEdit | An edit made through a component, which brings that component back into view when it is undone or redone. | 
ComponentGroup |  | com.codename1.ui.ComponentGroup | A component group is a container that applies the given UIID to a set of components within it and gives the same UIID with "First"/"Last" prepended to the first and last components. | 
ComponentImage |  | com.codename1.ui.ComponentImage | A utility wrapper that allows a Component to be used as an Image so that it can be set as the icon for a Label or button. | 
ComponentSelector | jQuery, $ selector, select components, query components, bulk style | com.codename1.ui.ComponentSelector | A tool to facilitate selection and manipulation of UI components as sets. | 
ConicGradient |  | com.codename1.ui.ConicGradient | Conic (sweep) gradient. | 
Container | view group, ViewGroup, UIView container, div, panel, JPanel, Column, Row, Stack, box | com.codename1.ui.Container | A composite pattern with Component, allows nesting and arranging multiple components using a pluggable layout manager architecture. | references/ui-components.md
ContextMenu | context menu, right-click menu, long press menu, popup menu, PopupMenu, overflow menu | com.codename1.ui.ContextMenu | The right-click menu. | references/ui-components.md
CSSColor |  | com.codename1.ui.CSSColor | Parses the CSS color forms into a packed 0xAARRGGBB integer: #rgb, #rgba, #rrggbb, #rrggbbaa, rgb(...) / rgba(...) with integer or percentage components, and the CSS named-color subset. | 
Desktop |  | com.codename1.ui.Desktop | The desktop a windowed application runs on: the monitors attached to it and the Window instances open on them. | 
DevicePosture | foldable posture, hinge state, fold state | com.codename1.ui.DevicePosture | Describes the physical fold posture of a foldable or dual screen device such as a Galaxy Fold, Galaxy Flip, Pixel Fold or Surface Duo. | 
Dialog | alert, AlertDialog, UIAlertController, modal, popup, confirm dialog, message box, JOptionPane, showDialog, prompt | com.codename1.ui.Dialog | A dialog is a form that occupies a part of the screen and appears as a modal entity to the developer. | references/ui-components.md
Display | screen size, display metrics, DisplayMetrics, UIScreen, device density, callSerially, runOnUiThread, main thread, dispatch_async main, EDT | com.codename1.ui.Display | Central class for the API that manages rendering/events and is used to place top level components (Form) on the "display". | references/mobile-adaptability.md
DynamicImage |  | com.codename1.ui.DynamicImage | A base class for images that dynamically painted, just like a normal component. | 
Editable |  | com.codename1.ui.Editable | An interface that can be implemented to provide editing capabilities for any component in the UI. | 
EditField |  | com.codename1.ui.EditField | A pure Codename One text field. | 
EncodedImage | encoded image, PNG/JPEG bytes, compressed image, image placeholder | com.codename1.ui.EncodedImage | EncodedImage is the workhorse of Codename One. | 
FoldState |  | com.codename1.ui.FoldState | An immutable snapshot of a foldable device's fold, expressed relative to one container. | 
Font | font, typeface, Typeface, UIFont, TextStyle, custom font, ttf | com.codename1.ui.Font | Codename One currently supports 3 font types: | 
FontImage | icon font, material icons, vector icon, icon, Icons.add, SF Symbols, font awesome, glyph icon | com.codename1.ui.FontImage | FontImage allows using an icon font as if it was an image. | references/ui-components.md
Form | screen, page, Activity, ViewController, UIViewController, Scaffold, route page, JFrame, window content | com.codename1.ui.Form | Top level component that serves as the root for the UI, this Container subclass works in concert with the Toolbar to create menus. | references/ui-components.md
GeneratedSVGImage |  | com.codename1.ui.GeneratedSVGImage | Base class for SVG images emitted by the build-time transcoder (maven/svg-transcoder). | 
Gradient |  | com.codename1.ui.Gradient | Abstract description of a CSS-style gradient that can be used as a background or painted directly via Graphics#fillGradient. | 
Graphics | canvas, Canvas, draw, CGContext, Graphics2D, CustomPainter, onDraw, paint | com.codename1.ui.Graphics | Abstracts the underlying platform graphics context thus allowing us to achieve portability across platforms. | references/ui-components.md
Haptics | haptic feedback, vibration, vibrate, impact feedback, UIFeedbackGenerator, HapticFeedback | com.codename1.ui.Haptics | Typed haptic feedback: impacts, selection ticks and notification feedback, mapped to the platform's own effects. | 
IconHolder |  | com.codename1.ui.IconHolder | An interface implemented by Component classes that can display an icon. | 
Image | image, bitmap, Bitmap, UIImage, BufferedImage, picture, scale image, resize image | com.codename1.ui.Image | Abstracts the underlying platform images allowing us to treat them as a uniform object. | 
ImageFactory |  | com.codename1.ui.ImageFactory | A factory class for creating mutable images. | 
InfiniteContainer | infinite scroll, RecyclerView, lazy list, UITableView, FlatList, ListView.builder, endless list, paginated list, LazyColumn, virtualized list, load more | com.codename1.ui.InfiniteContainer | This abstract Container can scroll indefinitely (or at least until we run out of data). | references/ui-components.md
InputComponent |  | com.codename1.ui.InputComponent | A base class for com.codename1.ui.TextComponent, com.codename1.ui.PickerComponent and potentially other components that wish to accept input in a dynamic way that matches iOS and Android native input guidelines. | 
InputMask | input mask, formatted input, masked text field, phone mask | com.codename1.ui.InputMask | Formats text as it is typed against a pattern: a phone number, a card expiry, a postal code. | 
InterFormContainer |  | com.codename1.ui.InterFormContainer | A container that allows you to use the same component on multiple forms. | 
Label | label, TextView, UILabel, Text, JLabel, static text, icon with text | com.codename1.ui.Label | Allows displaying a single line of text and icon (both optional) with different alignment options. | 
LinearGradient |  | com.codename1.ui.LinearGradient | Multi-stop linear gradient at an arbitrary angle. | 
LinearGradientPaint |  | com.codename1.ui.LinearGradientPaint | LinearGradientPaint provides a way to fill a Shape with a linear gradient. | 
List | JList, ListView (legacy), renderer list | com.codename1.ui.List | A set of elements that is rendered using a com.codename1.ui.list.ListCellRenderer and are extracted via the com.codename1.ui.list.ListModel, notice that we strongly discourage usage of lists. | 
MenuBar |  | com.codename1.ui.MenuBar | This class represents the Form MenuBar. | 
Monitor |  | com.codename1.ui.Monitor | One physical display attached to the desktop. | 
MultipleGradientPaint |  | com.codename1.ui.MultipleGradientPaint | A base class for Paints that use multiple gradients. | 
NativeDragAndDrop | drag and drop between apps, native drag, drop files | com.codename1.ui.NativeDragAndDrop | Drag and drop through the operating system rather than inside the application. | 
NativeDragOperation |  | com.codename1.ui.NativeDragOperation | Everything the operating system needs in order to drag something out of a Codename One component: what is being dragged, what the receiver is allowed to do with it, and what the user should see under the cursor while... | 
NativeDropEvent |  | com.codename1.ui.NativeDropEvent | One step of a native operating system drag passing over, or landing on, a component that was marked as a native drop target with Component#setNativeDropTarget(boolean). | 
NavigationCommand |  | com.codename1.ui.NavigationCommand | The NavigationCommand is a Command that navigates to a given Form. | 
Paint |  | com.codename1.ui.Paint | An interface for providing custom painting such as gradients. | 
Painter |  | com.codename1.ui.Painter | Painter can be used to draw on components backgrounds. | 
PeerComponent | native view, embed native widget, AndroidView, UiKitView, platform view | com.codename1.ui.PeerComponent | A peer component is essentially a "dummy" Codename One component used to calculate the position of the actual native platform specific component. | 
PickerComponent |  | com.codename1.ui.PickerComponent | A picker component similar to com.codename1.ui.TextComponent that adapts to native UI conventions and leverages the com.codename1.ui.spinner.Picker API. | 
RadialGradient |  | com.codename1.ui.RadialGradient | Multi-stop radial gradient with CSS shape / extent / center / radius support. | 
RadioButton | radio button, option button, JRadioButton, Radio | com.codename1.ui.RadioButton | RadioButton is a Button that maintains a selection state exclusively within a specific ButtonGroup. | 
ReleasableComponent |  | com.codename1.ui.ReleasableComponent | An Interface that any Component that could be released from the parent Form can implement. | 
RGBImage |  | com.codename1.ui.RGBImage | An image that stores its data as an integer RGB array internally, this image cannot be manipulated via Graphics primitives however its array is accessible and modifiable programmatically. | 
RichTextArea | rich text editor, WYSIWYG, formatted text input, contenteditable | com.codename1.ui.RichTextArea | A native visual editor for rich text / HTML content (a WYSIWYG editor). | 
RichTextClipboardData |  | com.codename1.ui.RichTextClipboardData | Clipboard content with both a plain-text fallback and optional rich representations. | 
RichTextComponent |  | com.codename1.ui.RichTextComponent | A read-only component that renders multi-styled, word-wrapped rich text: headings, bold / italic / underline / strike, inline code, colored and highlighted spans, per-paragraph alignment and indentation, ordered and u... | 
RichTextFormat |  | com.codename1.ui.RichTextFormat | Input formats understood by RichTextArea. | 
ScrollSurface |  | com.codename1.ui.ScrollSurface | A painted component that scrolls on two axes, under an optional pinned header row and pinned header column. | 
SelectableIconHolder |  | com.codename1.ui.SelectableIconHolder | An interface that is implemented by "selectable" components that hold icons, such as Button, SpanButton, MultiButton, etc... | 
Sheet | bottom sheet, BottomSheetDialog, action sheet, modal bottom sheet, half sheet, drawer from bottom | com.codename1.ui.Sheet | A light-weight dialog that slides up from the bottom of the screen on mobile devices. | references/ui-components.md
SideMenuBar |  | com.codename1.ui.SideMenuBar | (deprecated) This is Menu Bar that displays it's commands on a side bar navigation similar to Google+/Facbook apps navigation | 
Slider | progress bar, ProgressBar, SeekBar, range input, volume slider, determinate progress | com.codename1.ui.Slider | The slider component serves both as a slider widget to allow users to select a value on a scale via touch/arrows and also to indicate progress. | references/ui-components.md
Stroke |  | com.codename1.ui.Stroke | Encapsulates the stroke used for drawing paths. | 
SwipeableContainer | swipe to delete, swipe actions, swipe row, UIContextualAction, Dismissible, slidable list item | com.codename1.ui.SwipeableContainer | SwipeableContainer allows us to side swipe a component and expose underlying configuration within it. | references/ui-components.md
SystemBars | status bar color, StatusBar, navigation bar color, edge to edge, safe area insets, notch | com.codename1.ui.SystemBars | Styles the system bars: the status bar's icon style, color and visibility, the Android navigation bar's color, and drawing behind both bars (edge to edge). | 
Tabs | tabs, tab bar, TabLayout, UITabBarController, BottomNavigationView, bottom navigation, TabBar, JTabbedPane, ViewPager | com.codename1.ui.Tabs | A component that lets the user switch between a group of components by clicking on a tab with a given title and/or icon. | references/ui-components.md
TextArea | multi-line text input, textarea, UITextView, multiline EditText, JTextArea, memo | com.codename1.ui.TextArea | An optionally multi-line editable region that can display text and allow a user to edit it. | 
TextComponent | material text field, floating label input, outlined text field, TextInputLayout, form field with label and error | com.codename1.ui.TextComponent | Encapsulates a text field and label into a single component. | references/ui-components.md
TextComponentPassword | password field, secure text field, password input with show toggle, JPasswordField | com.codename1.ui.TextComponentPassword | TextComponent extended to automatically add mask/unmask password button near the TextField; it acts like a normal TextComponent if the Constraint is not TextArea.PASSWORD | 
TextField | text input, EditText, UITextField, TextInput, TextFormField, input box, JTextField, edit box | com.codename1.ui.TextField | A specialized version of com.codename1.ui.TextArea with some minor deviations from the original specifically: | references/ui-components.md
TextHolder |  | com.codename1.ui.TextHolder | An interface implemented by Component classes that can support setting/getting text. | 
TextInputClient |  | com.codename1.ui.TextInputClient | A low level text input client, the counterpart to a platform text input source (soft keyboard, IME, autocorrect and hardware keyboard). | 
TextInputConfig |  | com.codename1.ui.TextInputConfig | Immutable configuration handed to the platform when a TextInputClient binds to the low level text input source (see com.codename1.impl.CodenameOneImplementation#startTextInput). | 
TextInputGeometry |  | com.codename1.ui.TextInputGeometry | Immutable screen geometry for synchronous native keyboard queries. | 
TextInputState |  | com.codename1.ui.TextInputState | An immutable snapshot of the editing state shared between a TextInputClient and the platform text input source. | 
TextSelection |  | com.codename1.ui.TextSelection | Text selection support for Codename One applications. | 
Toolbar | app bar, action bar, ActionBar, navigation bar, UINavigationBar, AppBar, title bar, hamburger menu, side menu, drawer, NavigationDrawer, search bar in toolbar | com.codename1.ui.Toolbar | Toolbar replaces the default title area with a powerful abstraction that allows functionality ranging from side menus (hamburger) to title animations and any arbitrary component type. | references/ui-components.md
TooltipManager | tooltip, hover hint, title attribute, ToolTip | com.codename1.ui.TooltipManager | Central management for tooltips, this class can be derived/customized to override the default tooltip behavior. | 
TopLevelContainer |  | com.codename1.ui.TopLevelContainer | The contract shared by the two things that can sit at the root of a Codename One component hierarchy: Form, which fills the application's main surface, and Window, which is a separate native operating system window on... | 
Transform |  | com.codename1.ui.Transform | Encapsulates a 3D transform that can be used in com.codename1.ui.Graphics contexts or with com.codename1.ui.geom.Shapes to transform in various ways. | 
UIFragment |  | com.codename1.ui.UIFragment | Encapsulates an XML or JSON template for a UI component hierarchy. | 
URLImage | load image from URL, Glide, Picasso, Coil, SDWebImage, Kingfisher, CachedNetworkImage, remote image, lazy image, img src | com.codename1.ui.URLImage | URLImage allows us to create an image from a URL. | references/ui-components.md
VectorGraphicsTarget |  | com.codename1.ui.VectorGraphicsTarget | Receives drawing as shapes and text instead of pixels, so it can be written out as vectors (a PDF page, an SVG document). | 
VirtualInputDevice |  | com.codename1.ui.VirtualInputDevice | Represents a virtual input device that may need to be closed/disposed, providing a way Widgets that require exclusive access to the user's input (but perhaps not all of the user interactions with the app) need to prov... | 
Window |  | com.codename1.ui.Window | A separate native operating system window, with its own Codename One component hierarchy inside it. | 
