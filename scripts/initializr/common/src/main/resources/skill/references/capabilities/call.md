# com.codename1.call

Public API in `com.codename1.call` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CallAction |  | com.codename1.call.session.CallAction | Something the system is asking the app to do to a call: the user pressed answer on the lock screen, hung up from the car, or tapped the keypad. | 
CallActionAdapter |  | com.codename1.call.session.CallActionAdapter | A CallActionListener whose methods all do nothing, for overriding the few that matter. | 
CallActionListener |  | com.codename1.call.session.CallActionListener | What the system asks of a call, and what it tells the app about one. | 
CallAudioRoute |  | com.codename1.call.session.CallAudioRoute | Where a call's audio is going. | 
CallAudioSession |  | com.codename1.call.session.CallAudioSession | The moment the operating system hands a call its audio, and the moment it takes it back. | 
CallAvailability |  | com.codename1.call.CallAvailability | Whether the app may ring a call *right now*. | 
CallBridge |  | com.codename1.call.spi.CallBridge | Internal service-provider interface implemented by each platform port to carry the com.codename1.call API onto the native call stacks: Apple's CallKit and PushKit, and Android's ConnectionService, TelecomManager and C... | 
CallConfiguration |  | com.codename1.call.session.CallConfiguration | The calling identity this app presents to the operating system: the name shown above a call, the icon beside it, the ringtone, and what kinds of address the app understands. | 
CallDirection |  | com.codename1.call.CallDirection | Which way a call was placed. | 
CallDirectory |  | com.codename1.call.directory.CallDirectory | Naming and blocking numbers, for calls that have nothing to do with this app. | 
CallEndReason |  | com.codename1.call.CallEndReason | Why a call ended. | 
CallError |  | com.codename1.call.CallError | Typed error codes carried by every CallException thrown through the failure path of the com.codename1.call APIs. | 
CallException |  | com.codename1.call.CallException | Thrown through the failure path of every AsyncResource returned by the com.codename1.call APIs, and passed to the failure callbacks of the session and directory listeners. | 
CallHandle |  | com.codename1.call.CallHandle | Who is on the other end: an address plus what kind of address it is. | 
CallHandleType |  | com.codename1.call.CallHandleType | What kind of address a CallHandle holds. | 
CallId |  | com.codename1.call.CallId | Canonical form of the identifier that names one call everywhere: in this API, in CallKit, in Telecom, and in the VoIP push payload a server sends. | 
Calls | CallKit, ConnectionService, VoIP call UI, incoming call screen | com.codename1.call.session.Calls | System call integration: the entry point for reporting calls to the operating system and hearing what the user does with them. | 
CallSession |  | com.codename1.call.session.CallSession | One call, from the system's point of view. | 
CallState |  | com.codename1.call.CallState | Where a call is in its life. | 
com.codename1.call |  | com.codename1.call | System call integration: making a call this app carries look, to the operating system and to the user, like a call the phone itself placed. | 
com.codename1.call.directory |  | com.codename1.call.directory | Naming and blocking numbers, for calls this app has nothing to do with. | 
com.codename1.call.session |  | com.codename1.call.session | Reporting calls to the operating system, and hearing what the user does with them. | 
com.codename1.call.spi |  | com.codename1.call.spi | The seam between the portable com.codename1.call API and each platform's native call stack. | 
com.codename1.call.voip |  | com.codename1.call.voip | Ringing when the app is not running. | 
DirectoryEntry |  | com.codename1.call.directory.DirectoryEntry | One number the app can name or block. | 
DirectoryStatus |  | com.codename1.call.directory.DirectoryStatus | What the system currently thinks of this app's caller-identification data. | 
PushedCall |  | com.codename1.call.voip.PushedCall | A call that is already ringing when the app finds out about it. | 
VoipPush |  | com.codename1.call.voip.VoipPush | Ringing when the app is not running. | 
VoipPushListener |  | com.codename1.call.voip.VoipPushListener | Told about calls that arrived as VoIP pushes, and about the token needed to send them. | 
