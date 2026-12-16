# com.codename1.car

Public API in `com.codename1.car` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Car | CarPlay, Android Auto, car app | com.codename1.car.Car | The static entry point for Apple CarPlay and Google Android Auto support. | 
CarAction |  | com.codename1.car.CarAction | A tappable action -- a button shown in a CarActionStrip, a header action, or an action attached to a CarPaneTemplate / CarMessageTemplate. | 
CarActionListener |  | com.codename1.car.CarActionListener | Callback invoked when the user activates an in-car element -- a CarRow, CarGridItem or CarAction. | 
CarActionStrip |  | com.codename1.car.CarActionStrip | An ordered set of CarActions shown together in a head-unit action bar -- a template header strip or the navigation map controls. | 
CarApplication |  | com.codename1.car.CarApplication | The entry point an app implements to provide its in-car (Apple CarPlay / Google Android Auto) experience. | 
CarBridge |  | com.codename1.car.spi.CarBridge | Internal service-provider interface implemented by each platform port to render the portable com.codename1.car template tree onto the native in-car UI (Apple CarPlay's CPTemplate hierarchy or Google Android Auto's and... | 
CarColor |  | com.codename1.car.CarColor | A small, head-unit-safe colour palette for CarAction backgrounds and accents. | 
CarConnectionListener |  | com.codename1.car.CarConnectionListener | Notified when a head unit (Apple CarPlay / Google Android Auto) connects or disconnects. | 
CarContext |  | com.codename1.car.CarContext | The live handle to a connected head unit. | 
CarGridItem |  | com.codename1.car.CarGridItem | A single cell in a CarGridTemplate: a large image with a short title and optional secondary text. | 
CarGridTemplate |  | com.codename1.car.CarGridTemplate | A grid of image-forward CarGridItems -- browse categories, station presets, playlist artwork. | 
CarListTemplate |  | com.codename1.car.CarListTemplate | A scrolling list of selectable rows, optionally grouped into CarSections, with an optional header CarActionStrip. | 
CarMessageTemplate |  | com.codename1.car.CarMessageTemplate | A short message with an icon and action buttons -- an error/empty state, a permission prompt, or (for communication apps) an incoming-message card with read-aloud and voice-reply actions. | 
CarNavigationTemplate |  | com.codename1.car.CarNavigationTemplate | A turn-by-turn navigation surface: a drawable map (via a CarSurfaceCallback), an optional next-manoeuvre / arrival info strip, and map-control action strips. | 
CarNowPlayingTemplate |  | com.codename1.car.CarNowPlayingTemplate | The system now-playing surface for audio apps. | 
CarPaneTemplate |  | com.codename1.car.CarPaneTemplate | A detail pane: a handful of informational CarRows (label / value lines) plus up to two action buttons. | 
CarRow |  | com.codename1.car.CarRow | A single selectable row in a CarListTemplate. | 
CarScreen |  | com.codename1.car.CarScreen | One screen of the in-car experience -- the unit of the head-unit back stack. | 
CarSection |  | com.codename1.car.CarSection | A titled group of CarRows within a CarListTemplate. | 
CarSurfaceCallback |  | com.codename1.car.CarSurfaceCallback | The drawing surface callback for a CarNavigationTemplate. | 
CarTemplate |  | com.codename1.car.CarTemplate | The base type for the fixed catalog of in-car templates. | 
com.codename1.car |  | com.codename1.car | Portable in-car UI for Apple CarPlay and Google Android Auto. | 
com.codename1.car.spi |  | com.codename1.car.spi | Internal service-provider interface for the com.codename1.car in-car API. | 
