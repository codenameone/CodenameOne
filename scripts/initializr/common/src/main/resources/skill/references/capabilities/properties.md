# com.codename1.properties

Public API in `com.codename1.properties` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BooleanProperty |  | com.codename1.properties.BooleanProperty | This is the boolean specific version of property | 
ByteProperty |  | com.codename1.properties.ByteProperty | This is the byte specific version of numeric property | 
CharProperty |  | com.codename1.properties.CharProperty | This is the char specific version of numeric property | 
CollectionProperty |  | com.codename1.properties.CollectionProperty | Base class for a property as a collection which can contain multiple elements within | 
com.codename1.properties |  | com.codename1.properties | High level property objects that allow us to replace getters/setters in business objects with more convenient storage/parsing mappings while retaining type safety. | 
DoubleProperty |  | com.codename1.properties.DoubleProperty | This is the double specific version of numeric property | 
FloatProperty |  | com.codename1.properties.FloatProperty | This is the float specific version of numeric property | 
InstantUI |  | com.codename1.properties.InstantUI | Instant UI generates a user interface for editing a property business object based on common conventions and settings within the properties. | 
IntProperty |  | com.codename1.properties.IntProperty | This is the integer specific version of numeric property | 
ListProperty |  | com.codename1.properties.ListProperty | Base class for a property as a list which can contain multiple elements within | 
LongProperty |  | com.codename1.properties.LongProperty | This is the long specific version of numeric property | 
MapAdapter |  | com.codename1.properties.MapAdapter | Instances of this class adapt an arbitrary object type so a property can appear differently when it's placed into a Map or initialized from a Map. | 
MapProperty |  | com.codename1.properties.MapProperty | Base class for a property as a Map which can contain multiple elements within it | 
NumericProperty |  | com.codename1.properties.NumericProperty | This is the base class to all number properties, it introduces nullability and the ability to convert to all number types. | 
PreferencesObject |  | com.codename1.properties.PreferencesObject | Binds an object to the com.codename1.io.Preferences API for automatic persistent storage. | 
Property | observable property, LiveData, StateFlow, @Published, ValueNotifier, JavaFX Property | com.codename1.properties.Property | Base class for a property, it can store a generic value of any type and broadcast change events to external listeners | 
PropertyBase |  | com.codename1.properties.PropertyBase | Base class for property types | 
PropertyBusinessObject | data model, observable model, POJO with properties, ViewModel, LiveData model, bean, JavaFX property | com.codename1.properties.PropertyBusinessObject | Allows mapping properties generically | 
PropertyChangeListener |  | com.codename1.properties.PropertyChangeListener | Event callback interface, invoked when a property changed its value | 
PropertyIndex |  | com.codename1.properties.PropertyIndex | Maps the properties that are in a class/object and provides access to them so tools such as ORM can implicitly access them for us. | 
SetProperty |  | com.codename1.properties.SetProperty | Base class for a property as a set which can contain multiple elements within | 
SQLMap |  | com.codename1.properties.SQLMap | A simple ORM wrapper for property objects. | 
UiBinding | data binding, two-way binding, bind form to model, ViewBinding | com.codename1.properties.UiBinding | The binding framework can implicitly bind UI elements to properties, this allow seamless model to UI mapping. | 
