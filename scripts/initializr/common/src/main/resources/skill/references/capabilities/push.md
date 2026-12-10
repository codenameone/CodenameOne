# com.codename1.push

Public API in `com.codename1.push` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.push |  | com.codename1.push | Typed push notification registration, delivery, and custom transport APIs. | 
Push | push notifications, FCM, Firebase Cloud Messaging, APNs, remote notifications, OneSignal, send push | com.codename1.push.Push | Utility class for sending a push message to a different device through the Codename One push servers. | 
PushAction |  | com.codename1.push.PushAction | Encapsulates a push notification action. | 
PushActionCategory |  | com.codename1.push.PushActionCategory | Encapsulates a category for push notifications. | 
PushActionsProvider |  | com.codename1.push.PushActionsProvider | This callback interface is invoked when a push notification with a "category" is received by the application. | 
PushBuilder |  | com.codename1.push.PushBuilder | A convenience class for building a push notification Payload. | 
PushCallback | receive push, push handler, onMessageReceived, didReceiveRemoteNotification | com.codename1.push.PushCallback | This callback interface is invoked when a push notification is received by the application. | 
PushClient |  | com.codename1.push.PushClient | Owns push registration and delivers typed push events to an application. | 
PushContent |  | com.codename1.push.PushContent | Encapsulates the content of a Push message. | 
PushError |  | com.codename1.push.PushError | Describes a push registration or envelope-processing error. | 
PushListener |  | com.codename1.push.PushListener | Receives registration, message, and error events from a PushClient. | 
PushMessage |  | com.codename1.push.PushMessage | Immutable typed push message used by clients and sending code. | 
PushRegistrationSink |  | com.codename1.push.PushRegistrationSink | Mirrors native subscription changes to an application-owned server. | 
PushSubscription |  | com.codename1.push.PushSubscription | Immutable native registration produced by a push transport. | 
PushTransport |  | com.codename1.push.PushTransport | Low-level native push integration for a CN1Lib or private provider. | 
