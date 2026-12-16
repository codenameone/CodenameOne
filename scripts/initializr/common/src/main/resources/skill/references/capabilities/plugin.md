# com.codename1.plugin

Public API in `com.codename1.plugin` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.plugin |  | com.codename1.plugin | Plugin SPI for extending core framework behaviour without subclassing. | 
com.codename1.plugin.event |  | com.codename1.plugin.event | Typed events dispatched to plugins. | 
IsGalleryTypeSupportedEvent |  | com.codename1.plugin.event.IsGalleryTypeSupportedEvent | Plugin event fired when Display#isGalleryTypeSupported(int) method is called to give plugins an opportunity to answer this question. | 
OpenGalleryEvent |  | com.codename1.plugin.event.OpenGalleryEvent | Event triggered when int) is called. | 
Plugin |  | com.codename1.plugin.Plugin | Interface that must be implemented by Codename One plugins. | 
PluginEvent |  | com.codename1.plugin.event.PluginEvent | Parent class for all plugin events. | 
PluginSupport |  | com.codename1.plugin.PluginSupport | Support class for implementing plugins in codename one. | 
