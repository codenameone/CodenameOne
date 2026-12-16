# com.codename1.nearby

Public API in `com.codename1.nearby` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AssociationRequest |  | com.codename1.nearby.companion.AssociationRequest | What to show the user in the system device chooser, built with AssociationRequest.Builder. | 
com.codename1.nearby |  | com.codename1.nearby | Nearby devices: how far away one is, which one is yours, and how to send it something. | 
com.codename1.nearby.companion |  | com.codename1.nearby.companion | Companion-device association: telling the operating system which accessory is yours, and getting privileges back for it. | 
com.codename1.nearby.ranging |  | com.codename1.nearby.ranging | Ultra-wideband precision ranging: how far away another device is, and in which direction. | 
com.codename1.nearby.spi |  | com.codename1.nearby.spi | The service-provider interface each port implements to carry com.codename1.nearby onto the platform's short-range stacks. | 
com.codename1.nearby.transport |  | com.codename1.nearby.transport | Sending bytes and files to a device in the same room, with no access point, no pairing and no internet. | 
CompanionDevice |  | com.codename1.nearby.companion.CompanionDevice | A device this app is associated with. | 
CompanionDevices |  | com.codename1.nearby.companion.CompanionDevices | Companion-device association: the OS-managed relationship between this app and one particular accessory. | 
CompanionProfile |  | com.codename1.nearby.companion.CompanionProfile | What kind of thing is being associated. | 
DeviceFilter |  | com.codename1.nearby.companion.DeviceFilter | Narrows what the system device chooser offers the user. | 
Endpoint |  | com.codename1.nearby.transport.Endpoint | Another device seen advertising the same service id. | 
IncomingConnection |  | com.codename1.nearby.transport.IncomingConnection | An incoming request from another device that wants to connect, delivered to TransportListener#connectionRequested. | 
NearbyAvailability |  | com.codename1.nearby.NearbyAvailability | How much of a com.codename1.nearby feature is really usable right now. | 
NearbyBridge |  | com.codename1.nearby.spi.NearbyBridge | Internal service-provider interface implemented by each platform port to carry the com.codename1.nearby API onto the native short-range stacks: Apple's Nearby Interaction, MultipeerConnectivity and AccessorySetupKit,... | 
NearbyError |  | com.codename1.nearby.NearbyError | Typed error codes carried by every NearbyException thrown through the failure path of the com.codename1.nearby APIs. | 
NearbyException |  | com.codename1.nearby.NearbyException | Thrown through the failure path of every AsyncResource returned by the com.codename1.nearby APIs, and passed to the failure callbacks of the ranging and transport listeners. | 
NearbyPermission |  | com.codename1.nearby.NearbyPermission | The runtime permissions the com.codename1.nearby APIs may need, named by what the app is trying to do rather than by any one platform's permission string. | 
NearbyTransport | Nearby Connections, Multipeer Connectivity, peer to peer offline transfer | com.codename1.nearby.transport.NearbyTransport | Moving bytes and files to a device that is physically nearby, with no access point, no pairing and no internet. | 
Payload |  | com.codename1.nearby.transport.Payload | Something to send to a connected endpoint: either a block of bytes or a file. | 
PayloadStatus |  | com.codename1.nearby.transport.PayloadStatus | Where a payload transfer got to, carried by PayloadTransferUpdate. | 
PayloadTransferUpdate |  | com.codename1.nearby.transport.PayloadTransferUpdate | Progress on one payload, delivered to TransportListener#payloadProgress. | 
PresenceListener |  | com.codename1.nearby.companion.PresenceListener | Told when an associated device comes into or goes out of range. | 
Ranging |  | com.codename1.nearby.ranging.Ranging | Precision ranging: how far away another device is, and in which direction. | 
RangingAdapter |  | com.codename1.nearby.ranging.RangingAdapter | A RangingListener whose methods all do nothing, so a caller interested in one event overrides one method. | 
RangingCapabilities |  | com.codename1.nearby.ranging.RangingCapabilities | What the current device can actually measure. | 
RangingListener |  | com.codename1.nearby.ranging.RangingListener | Receives everything a RangingSession has to say. | 
RangingRemovalReason |  | com.codename1.nearby.ranging.RangingRemovalReason | Why a peer stopped being ranged, delivered to RangingListener#peerRemoved. | 
RangingRole |  | com.codename1.nearby.ranging.RangingRole | Which end of a UWB session this device is. | 
RangingSession |  | com.codename1.nearby.ranging.RangingSession | One ranging conversation with one peer or accessory, obtained from Ranging#prepareSession. | 
RangingToken |  | com.codename1.nearby.ranging.RangingToken | The handle one device publishes so another can range against it. | 
RangingUnit |  | com.codename1.nearby.ranging.RangingUnit | The unit a distance is read in. | 
RangingUpdate |  | com.codename1.nearby.ranging.RangingUpdate | One measurement of where the peer is, delivered to RangingListener#updated on the EDT. | 
TransportAdapter |  | com.codename1.nearby.transport.TransportAdapter | A TransportListener whose methods all do nothing, so a caller interested in two events overrides two methods. | 
TransportListener |  | com.codename1.nearby.transport.TransportListener | Receives everything the nearby transport has to say. | 
TransportStrategy |  | com.codename1.nearby.transport.TransportStrategy | The connection topology a transport session uses. | 
