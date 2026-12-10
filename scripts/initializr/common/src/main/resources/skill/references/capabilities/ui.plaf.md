# com.codename1.ui.plaf

Public API in `com.codename1.ui.plaf` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Border |  | com.codename1.ui.plaf.Border | Base class that allows us to render a border for a component, a border is drawn before the component and is drawn within the padding region of the component. | 
ColorMatrixBlend |  | com.codename1.ui.plaf.ColorMatrixBlend | Reference implementation of Graphics.colorMatrixRegion over an ARGB buffer. | 
com.codename1.ui.plaf |  | com.codename1.ui.plaf | Look of the application can be fully customized via this package, it represents a rendering layer that can be plugged in separately in runtime and themed to provide any custom look. | 
CSSBorder |  | com.codename1.ui.plaf.CSSBorder | A border that can be configured using a limited subset of CSS directives. | 
CSSFilterParser |  | com.codename1.ui.plaf.CSSFilterParser | Runtime parser for CSS filter: / backdrop-filter: chains. | 
DefaultLookAndFeel |  | com.codename1.ui.plaf.DefaultLookAndFeel | (deprecated) Used to render the default look of Codename One | 
DynamicColors |  | com.codename1.ui.plaf.DynamicColors | The system's dynamic color palette: Material You on Android 12 and newer, the accent color on platforms that have one. | 
GlassLensBlend |  | com.codename1.ui.plaf.GlassLensBlend | Reference implementation of Graphics.glassLensRegion: the optics of a raised Liquid Glass lens (the lifted iOS 27 tab selection) laid over what is already painted. | 
GlassRecipe |  | com.codename1.ui.plaf.GlassRecipe | A typed, named recipe for the "Liquid Glass" backdrop materials (iOS 26). | 
LookAndFeel |  | com.codename1.ui.plaf.LookAndFeel | (deprecated) Allows a UI developer to completely customize the look of the application by overriding drawing/sizing methods appropriately. | 
RoundBorder | circle border, pill shape, round button | com.codename1.ui.plaf.RoundBorder | A border that can either be a circle or a circular rectangle which is a rectangle whose sides are circles. | 
RoundRectBorder | rounded corners, border radius, corner radius, shape drawable, cardview | com.codename1.ui.plaf.RoundRectBorder | Customizable rounded rectangle border that breaks down the border into customizable pieces. | 
Style | style, CSS style, padding, margin, background color, font color, setStyle | com.codename1.ui.plaf.Style | Represents the look of a given component: colors, fonts, transparency, margin and padding & images. | references/css.md
StyleParser |  | com.codename1.ui.plaf.StyleParser | Parses Style strings into StyleInfo objects, which can be converted to Style objects at runtime. | 
UIManager | theme, theming, uiid, look and feel, dark mode switch, UIManager | com.codename1.ui.plaf.UIManager | Central point singleton managing the look of the application, this class allows us to customize the styles (themes) as well as the look instance. | references/css.md
VibrancyMatrix |  | com.codename1.ui.plaf.VibrancyMatrix | The colour matrix iOS uses to draw VIBRANT content over glass -- tab bar icons and labels, among others. | 
