# com.codename1.surfaces

Public API in `com.codename1.surfaces` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.surfaces |  | com.codename1.surfaces | External surfaces: home-screen widgets and live activities from one declarative API. | 
com.codename1.surfaces.spi |  | com.codename1.surfaces.spi | The platform seam of the external surfaces framework. | 
LiveActivity |  | com.codename1.surfaces.LiveActivity | A running live activity: an ongoing-state surface (delivery, timer, ride, score) presented on the iOS lock screen and Dynamic Island, as an ongoing Android notification, or as a floating pill window on desktop. | 
LiveActivityDescriptor |  | com.codename1.surfaces.LiveActivityDescriptor | Describes a live activity: an ongoing-state surface (delivery, timer, ride, score) that stays visible outside the app while it is in progress. | 
SurfaceActionEvent |  | com.codename1.surfaces.SurfaceActionEvent | A user interaction with an external surface: the user tapped a node that carries an action id. | 
SurfaceActionHandler |  | com.codename1.surfaces.SurfaceActionHandler | Receives surface action events. | 
SurfaceAlignment |  | com.codename1.surfaces.SurfaceAlignment | Nine-way alignment of a node within its parent. | 
SurfaceBox |  | com.codename1.surfaces.SurfaceBox | A container that stacks its children on top of each other. | 
SurfaceBridge |  | com.codename1.surfaces.spi.SurfaceBridge | The platform seam of the external surfaces framework, implemented by ports and returned from CodenameOneImplementation.getSurfaceBridge() (null on unsupported ports, making the whole public API an inert no-op). | 
SurfaceColor |  | com.codename1.surfaces.SurfaceColor | A color used on an external surface. | 
SurfaceColumn |  | com.codename1.surfaces.SurfaceColumn | A container that stacks its children vertically. | 
SurfaceContainer |  | com.codename1.surfaces.SurfaceContainer | The base class of surface nodes that hold children: SurfaceColumn, SurfaceRow and SurfaceBox. | 
SurfaceDynamicText |  | com.codename1.surfaces.SurfaceDynamicText | A date-driven text node the operating system animates natively -- the headline feature for timers, delivery ETAs and elapsed-time displays: a countdown keeps ticking every second on the widget or Dynamic Island even t... | 
SurfaceFontWeight |  | com.codename1.surfaces.SurfaceFontWeight | Font weight of a surface text node. | 
SurfaceImage |  | com.codename1.surfaces.SurfaceImage | An image node. | 
SurfaceNode |  | com.codename1.surfaces.SurfaceNode | The base class of all surface layout nodes. | 
SurfaceProgress |  | com.codename1.surfaces.SurfaceProgress | A progress indicator node. | 
SurfaceRasterizer |  | com.codename1.surfaces.SurfaceRasterizer | A shared software renderer for desktop ports (the JavaSE simulator, the native Windows and Linux ports): draws a parsed surface descriptor node into a mutable Codename One Image using only Graphics primitives -- no Co... | 
SurfaceRow |  | com.codename1.surfaces.SurfaceRow | A container that lays its children out horizontally. | 
Surfaces | home screen widget, App Widget, WidgetKit, Glance, live activity, lock screen widget | com.codename1.surfaces.Surfaces | The static entry point for external surfaces: home-screen widgets and live activities -- the two faces of one concept, a live source of information that resides outside your app. | 
SurfaceSerializer |  | com.codename1.surfaces.SurfaceSerializer | Serializes surface descriptors to the canonical wire format shared by every port: a compact JSON document plus PNG blobs named by content hash. | 
SurfaceSpacer |  | com.codename1.surfaces.SurfaceSpacer | A flexible spacer that absorbs the leftover space of its parent row or column, pushing its siblings apart. | 
SurfaceText |  | com.codename1.surfaces.SurfaceText | A static text node. | 
SurfaceVector |  | com.codename1.surfaces.SurfaceVector | A retained vector drawing node: a small catalog of fill/stroke/text operations recorded in paint order and replayed natively by every platform renderer (SwiftUI Canvas on iOS, an in-process bitmap on Android, Codename... | 
WidgetKind |  | com.codename1.surfaces.WidgetKind | Declares one kind of home-screen widget the app offers (an app may offer several). | 
WidgetSize |  | com.codename1.surfaces.WidgetSize | The size families a widget kind supports. | 
WidgetTimeline |  | com.codename1.surfaces.WidgetTimeline | The content of a widget kind: a layout descriptor plus a timeline of dated state snapshots. | 
