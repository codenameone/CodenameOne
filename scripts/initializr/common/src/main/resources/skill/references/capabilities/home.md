# com.codename1.home

Public API in `com.codename1.home` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Accessory |  | com.codename1.home.Accessory | One physical device in the home: HomeKit's HMAccessory, a Google Home device, one Matter node. | 
AccessoryCategory |  | com.codename1.home.AccessoryCategory | Roughly what an Accessory is, for picking an icon and grouping a list. | 
AccessoryService |  | com.codename1.home.AccessoryService | One functional endpoint of an Accessory: HomeKit's HMService, one Matter endpoint. | 
AirQualityLevel |  | com.codename1.home.AirQualityLevel | A summarized air-quality rating, for Trait#AIR_QUALITY. | 
AlarmState |  | com.codename1.home.AlarmState | The state of a life-safety alarm, for Trait#SMOKE_DETECTED and Trait#CO_DETECTED. | 
ChargingState |  | com.codename1.home.ChargingState | Whether an accessory's battery is charging, for Trait#BATTERY_CHARGING. | 
com.codename1.home |  | com.codename1.home | A cross-platform smart-home API: read the home's accessories, read and write what they can do, watch them for change, run scenes, and add new Matter accessories. | 
com.codename1.home.commissioning |  | com.codename1.home.commissioning | Adding a new Matter accessory to the user's home. | 
com.codename1.home.spi |  | com.codename1.home.spi | The service-provider interface each platform port implements to back com.codename1.home.SmartHome. | 
Commissioner |  | com.codename1.home.commissioning.Commissioner | Adds a new Matter accessory to the user's home. | 
CommissioningRequest |  | com.codename1.home.commissioning.CommissioningRequest | What to add, and where the user would like it to land. | 
CommissioningResult |  | com.codename1.home.commissioning.CommissioningResult | What came of a commissioning attempt. | 
CommissioningStyle |  | com.codename1.home.commissioning.CommissioningStyle | How a backend adds a new accessory, so an app can word its own button honestly. | 
DoorState |  | com.codename1.home.DoorState | The state of a door or garage door, for Trait#DOOR_STATE and Trait#TARGET_DOOR_STATE. | 
FanMode |  | com.codename1.home.FanMode | How a fan is running, for Trait#FAN_MODE. | 
HeatingCoolingMode |  | com.codename1.home.HeatingCoolingMode | What a thermostat is doing, for Trait#CURRENT_HEATING_COOLING, or what it has been asked to do, for Trait#TARGET_HEATING_COOLING. | 
HomeAuthorizationStatus |  | com.codename1.home.HomeAuthorizationStatus | Whether the user has granted this app access to their home. | 
HomeAvailability |  | com.codename1.home.HomeAvailability | Whether a home graph is usable right now, and when it is not, why. | 
HomeBackend |  | com.codename1.home.HomeBackend | Which platform service is behind this SmartHome instance. | 
HomeBridge |  | com.codename1.home.spi.HomeBridge | Internal service-provider interface implemented by each platform port to back com.codename1.home.SmartHome with HomeKit, the Google Home APIs, or a local simulated home. | 
HomeChangeListener |  | com.codename1.home.HomeChangeListener | Told when a watched Trait changes value. | 
HomeConfigurationException |  | com.codename1.home.HomeConfigurationException | Raised when the app itself is missing something the backend needs -- an entitlement, a build hint, a Google Cloud project id -- rather than the user or the device being at fault. | 
HomeError |  | com.codename1.home.HomeError | Typed failure reasons carried by HomeException. | 
HomeException |  | com.codename1.home.HomeException | The failure delivered through an AsyncResource when a smart-home operation does not succeed. | 
HomeRoom |  | com.codename1.home.HomeRoom | A room in a HomeStructure: HomeKit's HMRoom, a Google Home room. | 
HomeStructure |  | com.codename1.home.HomeStructure | One home: HomeKit's HMHome, a Google Home structure. | 
HomeStructureEvent |  | com.codename1.home.HomeStructureEvent | Notification that the home graph moved, delivered to a HomeStructureListener on the EDT. | 
HomeStructureListener |  | com.codename1.home.HomeStructureListener | Told when the home graph moves -- an accessory added, removed, renamed, moved between rooms, or its reachability changing. | 
HomeZone |  | com.codename1.home.HomeZone | A named grouping of rooms -- "upstairs", "the annexe": HomeKit's HMZone. | 
LockState |  | com.codename1.home.LockState | The state of a door lock, for Trait#LOCK_STATE and Trait#TARGET_LOCK_STATE. | 
PositionState |  | com.codename1.home.PositionState | Which way a window covering is moving, for Trait#COVERING_MOTION. | 
Scene |  | com.codename1.home.Scene | A named set of accessory states that can be applied in one go: HomeKit's HMActionSet, a Google Home scene. | 
SceneAction |  | com.codename1.home.SceneAction | One thing a Scene does: set one Trait on one AccessoryService to one value. | 
SceneType |  | com.codename1.home.SceneType | What kind of Scene this is. | 
ServiceType |  | com.codename1.home.ServiceType | What one AccessoryService is: HomeKit's HMService type, Matter's device type on an endpoint. | 
SetupPayload |  | com.codename1.home.commissioning.SetupPayload | A Matter onboarding payload: the MT: string behind the QR code on an accessory, or the 11 or 21 digit code printed under it. | 
SmartHome | HomeKit, Google Home, Matter, smart home devices | com.codename1.home.SmartHome | Entry point for the Codename One smart-home API -- reading the accessories in a user's home, reading and writing what they can do, watching them for change, running scenes, and adding new Matter accessories. | 
StructureChangeKind |  | com.codename1.home.StructureChangeKind | What moved in the home, for HomeStructureEvent. | 
SubscriptionRequest |  | com.codename1.home.SubscriptionRequest | Which traits to watch, and how often you are willing to hear about them. | 
Trait |  | com.codename1.home.Trait | One capability an accessory can have: a light's brightness, a lock's state, a sensor's reading. | 
TraitChangeBatch |  | com.codename1.home.TraitChangeBatch | A coalesced set of trait changes, delivered to a HomeChangeListener on the EDT. | 
TraitConstraint |  | com.codename1.home.TraitConstraint | What one particular accessory will actually accept for one particular Trait: whether it can be read or written, the range it works over, the step it moves in, and for an enum trait, which constants it can produce. | 
TraitReading |  | com.codename1.home.TraitReading | One trait's value at one moment, or the reason there isn't one. | 
TraitReadRequest |  | com.codename1.home.TraitReadRequest | Which traits to read, and how fresh they have to be. | 
TraitSubscription |  | com.codename1.home.TraitSubscription | A live watch on a set of traits, returned by SmartHome#subscribe(SubscriptionRequest, HomeChangeListener). | 
TraitUnit |  | com.codename1.home.TraitUnit | A unit of measure for a Trait value. | 
TraitUnitDimension |  | com.codename1.home.TraitUnitDimension | What a TraitUnit measures. | 
TraitValue |  | com.codename1.home.TraitValue | One value of one Trait: immutable, typed, and carrying its unit. | 
TraitValueKind |  | com.codename1.home.TraitValueKind | What sort of value a Trait carries, and therefore which TraitValue getter is the one that works. | 
TraitWrite |  | com.codename1.home.TraitWrite | One change to make: set one Trait on one AccessoryService to one value. | 
TraitWriteResult |  | com.codename1.home.TraitWriteResult | What happened to one TraitWrite. | 
