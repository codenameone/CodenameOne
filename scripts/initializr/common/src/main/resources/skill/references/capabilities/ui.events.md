# com.codename1.ui.events

Public API in `com.codename1.ui.events` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

ActionEvent |  | com.codename1.ui.events.ActionEvent | Event object delivered when an ActionListener callback is invoked | 
ActionListener |  | com.codename1.ui.events.ActionListener | Event callback interface invoked when a component action occurs | 
ActionSource |  | com.codename1.ui.events.ActionSource | An interface that can be implemented by any class that broadcasts ActionEvents. | 
AnimationEvent |  | com.codename1.ui.events.AnimationEvent | An event reported by an interactive animated image, such as a Rive animation, delivered to the listeners added with Image.addAnimationListener(ActionListener). | 
BrowserNavigationCallback |  | com.codename1.ui.events.BrowserNavigationCallback | Important: Calls to this interface are always performed on a separate thread from the EDT! | 
com.codename1.ui.events |  | com.codename1.ui.events | Observable pattern event listeners in the spirit of AWT 1.1's event dispatching architecture, all events are dispatched on the EDT (Event Dispatch Thread). | 
ComponentStateChangeEvent |  | com.codename1.ui.events.ComponentStateChangeEvent | An event that is fired when the state of a component is changed to and from initialized. | 
DataChangedListener |  | com.codename1.ui.events.DataChangedListener | Event callback interface invoked when a com.codename1.ui.list.ListModel changes its state thus indicating to the view that it should refresh. | 
FocusListener |  | com.codename1.ui.events.FocusListener | Observes focus change events for a given form and invokes the callbacks to enable us to assign functionality based on current focused component. | 
MessageEvent |  | com.codename1.ui.events.MessageEvent | Encapsulates an event that either originates outside the App (e.g. | 
PointerEvent |  | com.codename1.ui.events.PointerEvent | Immutable snapshot describing the rich detail of a pointer interaction that goes beyond the simple x/y coordinates carried by the legacy pointer callbacks. | 
ScrollListener |  | com.codename1.ui.events.ScrollListener | Invoked to indicate a scroll change events | 
SelectionListener |  | com.codename1.ui.events.SelectionListener | Invoked to indicate a selection change in the list model | 
StyleListener |  | com.codename1.ui.events.StyleListener | Invoked to indicate a change in a Style property | 
WheelEvent |  | com.codename1.ui.events.WheelEvent | Event delivered to mouse wheel listeners when the wheel or a trackpad scroll gesture is moved. | 
WindowEvent |  | com.codename1.ui.events.WindowEvent | Describes a change in the native window hosting the Codename One display on desktop platforms. | 
