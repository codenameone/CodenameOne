# com.codename1.continuity

Public API in `com.codename1.continuity` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AppState |  | com.codename1.continuity.AppState | A snapshot of where the user was and what they were doing: the route stack, plus whatever your StateProvider chose to add. | 
com.codename1.continuity |  | com.codename1.continuity | Saves what the user was doing and brings it back -- after the operating system kills the app, and on the other devices that person owns. | 
com.codename1.continuity.spi |  | com.codename1.continuity.spi | The platform seam of the continuity framework. | 
com.codename1.continuity.sync |  | com.codename1.continuity.sync | A small key/value store the platform carries between the devices one person is signed in to, for the handful of durable choices that should follow them everywhere. | 
Continuity |  | com.codename1.continuity.Continuity | Saves what the user was doing, brings it back when the app starts again, and -- where the platform or your own endpoint can carry it -- lets them pick it up on another device. | 
ContinuityBridge |  | com.codename1.continuity.spi.ContinuityBridge | The platform seam of the continuity framework, implemented by ports and returned from CodenameOneImplementation.getContinuityBridge(). | 
ContinuityCallback |  | com.codename1.continuity.spi.ContinuityCallback | The framework's inbound seam, handed to every ContinuityBridge during initialization. | 
ContinuityListener |  | com.codename1.continuity.ContinuityListener | Notified when a state arrives from somewhere other than this device's own storage: one of the user's other devices handed off what they were doing, or a StateRelay produced something newer than what is here. | 
RestStateRelay |  | com.codename1.continuity.RestStateRelay | A StateRelay over your own HTTPS endpoint, which is all most applications need. | 
StateCodec |  | com.codename1.continuity.StateCodec | Turns an AppState into the two forms it has to travel in, and refuses payloads that cannot make the trip. | 
StateProvider |  | com.codename1.continuity.StateProvider | Supplies and consumes the half of the application state the framework cannot work out for itself. | 
StateRelay |  | com.codename1.continuity.StateRelay | Carries state between devices the platform will not carry it between -- an iPhone and an Android tablet, two devices that are never in the same room, a phone and the web build. | 
SyncedStore | iCloud key value sync, cross device sync, synced settings | com.codename1.continuity.sync.SyncedStore | A small key/value store the platform carries between the devices one person signed in to, without them ever being in the same room. | 
SyncedStoreListener |  | com.codename1.continuity.sync.SyncedStoreListener | Notified when the synced store changed because another of the user's devices wrote to it. | 
