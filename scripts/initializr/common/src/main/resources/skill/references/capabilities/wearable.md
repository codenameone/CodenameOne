# com.codename1.wearable

Public API in `com.codename1.wearable` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.wearable |  | com.codename1.wearable | Talking between a phone app and its watch app. | 
com.codename1.wearable.spi |  | com.codename1.wearable.spi | Internal service-provider interface for the com.codename1.wearable phone-to-watch API. | 
WearableBridge |  | com.codename1.wearable.spi.WearableBridge | Internal service-provider interface implemented by each platform port to carry the com.codename1.wearable API onto the native phone-to-watch transport (Apple's WCSession or Google's Wearable Data Layer). | 
WearableConnection | Apple Watch connectivity, WatchConnectivity, Wear OS data layer, companion watch app | com.codename1.wearable.WearableConnection | The link between a phone app and its watch app. | 
WearableDataListener |  | com.codename1.wearable.WearableDataListener | Notified when replicated data changes on the peer. | 
WearableMessage |  | com.codename1.wearable.WearableMessage | A payload addressed to a path, used both for live messages and for replicated data. | 
WearableMessageListener |  | com.codename1.wearable.WearableMessageListener | Notified when the peer app sends a live message. | 
WearableNode |  | com.codename1.wearable.WearableNode | A device on the other end of the link: the watch as seen from the phone, or the phone as seen from the watch. | 
WearableReplyHandler |  | com.codename1.wearable.WearableReplyHandler | Receives the answer to a message that asked for one. | 
WearableStateListener |  | com.codename1.wearable.WearableStateListener | Notified when the link to the peer app changes. | 
