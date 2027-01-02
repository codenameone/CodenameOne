# com.codename1.io

Public API in `com.codename1.io` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AccessToken |  | com.codename1.io.AccessToken | This class represent an access token. | 
Adler32 |  | com.codename1.io.gzip.Adler32 | (class) | 
BackgroundTransfer | background download, background upload, DownloadManager, URLSession background | com.codename1.io.BackgroundTransfer | File downloads and uploads with progress and a completion listener. | 
BluetoothLink |  | com.codename1.io.link.BluetoothLink | A Bluetooth Classic serial (SPP) connection, over com.codename1.bluetooth.classic.BluetoothClassic: the usual way to reach a portable receipt printer or a Bluetooth barcode scanner in serial mode. | 
BonjourBrowser | Bonjour, mDNS, zeroconf, NSD, service discovery on LAN | com.codename1.io.bonjour.BonjourBrowser | Browses the local network for Bonjour / mDNS services. | 
BonjourPlatform |  | com.codename1.io.bonjour.BonjourPlatform | Platform-supplied implementation of the Bonjour / mDNS APIs. | 
BonjourPublisher |  | com.codename1.io.bonjour.BonjourPublisher | Advertises a Bonjour / mDNS service on the local network. | 
BonjourService |  | com.codename1.io.bonjour.BonjourService | A Bonjour / mDNS service discovered by BonjourBrowser or registered by BonjourPublisher. | 
BonjourServiceListener |  | com.codename1.io.bonjour.BonjourServiceListener | Callback for BonjourBrowser.browse(...). | 
BufferedInputStream |  | com.codename1.io.BufferedInputStream | Based on the buffered input stream from the JDK with some minor tweaks to allow external classes to monitor stream status and progress. | 
BufferedOutputStream |  | com.codename1.io.BufferedOutputStream | Based on the buffered output stream from the JDK with some minor tweaks to allow external classes to monitor stream status and progress. | 
ByteLink |  | com.codename1.io.link.ByteLink | A two-way byte connection to one device: a serial port, a TCP socket, a USB endpoint pair, or anything else with bytes in and out. | 
ByteSink |  | com.codename1.io.ByteSink | A growable byte buffer that callers reuse. | 
CachedData |  | com.codename1.io.services.CachedData | Cached data class for use with the cached data service | 
CachedDataService |  | com.codename1.io.services.CachedDataService | Simple service that allows downloading and caching data locally. | 
CacheMap | cache, LRU cache, memory cache | com.codename1.io.CacheMap | A cache map is essentially a hashtable that indexes entries based on age and is limited to a fixed size. | 
CharArrayReader |  | com.codename1.io.CharArrayReader | A specialized Reader for reading the contents of a char array. | 
com.codename1.io |  | com.codename1.io | Networking, Storage, Filesystem & related API's | 
com.codename1.io.bonjour |  | com.codename1.io.bonjour | Bonjour / mDNS-SD service discovery and publication. | 
com.codename1.io.filechooser |  | com.codename1.io.filechooser | Native Open and Save dialogs with portable filters and options, and platform specific hints and callbacks. | 
com.codename1.io.graphql |  | com.codename1.io.graphql | GraphQL client runtime. | 
com.codename1.io.grpc |  | com.codename1.io.grpc | gRPC-Web client runtime. | 
com.codename1.io.gzip |  | com.codename1.io.gzip | gzip support based on https://github.com/ymnk/jzlib | 
com.codename1.io.link |  | com.codename1.io.link | Byte links to devices on a cable or the local network -- a serial port, a TCP socket, a USB bulk endpoint -- behind one blocking interface, for the protocol drivers of payment terminals, receipt printers and other poi... | 
com.codename1.io.mqtt |  | com.codename1.io.mqtt | A small MQTT 3.1.1 client. | 
com.codename1.io.oidc |  | com.codename1.io.oidc | OpenID Connect (OIDC) client with PKCE. | 
com.codename1.io.outbox |  | com.codename1.io.outbox | A durable store-and-forward queue for devices whose network comes and goes. | 
com.codename1.io.rest |  | com.codename1.io.rest | Simplified REST API | 
com.codename1.io.services |  | com.codename1.io.services | Default WebService implementations | 
com.codename1.io.tar |  | com.codename1.io.tar | Tar support allowing us to package multiple separate files into a single package which is useful in supporting hierarchies in a portable way. | 
com.codename1.io.usb |  | com.codename1.io.usb | USB host-mode device access. | 
com.codename1.io.webauthn |  | com.codename1.io.webauthn | WebAuthn / passkey client. | 
com.codename1.io.wifi |  | com.codename1.io.wifi | WiFi inspection, scanning, connection and peer-to-peer (WiFi Direct). | 
com.codename1.io.zip |  | com.codename1.io.zip | Streaming ZIP archive creation with portable Unix file metadata. | 
ConnectionRequest | HTTP request, HttpURLConnection, low-level networking, download, upload, XMLHttpRequest, request headers | com.codename1.io.ConnectionRequest | This class represents a connection object in the form of a request response typically common for HTTP/HTTPS connections. | 
Cookie |  | com.codename1.io.Cookie | A cookie for an HTTP request | 
CRC32 |  | com.codename1.io.gzip.CRC32 | (class) | 
CSVParser | CSV parse, read csv | com.codename1.io.CSVParser | The CSVParser allows importing data into applications quickly from a CSV source. | 
CSVWriter |  | com.codename1.io.CSVWriter | Writes rows of values as CSV, the counterpart of CSVParser. | 
Data |  | com.codename1.io.Data | An interface that can be implemented by any object to allow it to be treated as data. | 
Deflater |  | com.codename1.io.gzip.Deflater | (class) | 
DeflaterOutputStream |  | com.codename1.io.gzip.DeflaterOutputStream | (class) | 
EncryptedFileException |  | com.codename1.io.EncryptedFileException | Thrown when a file is password protected and was read without its password, or with the wrong one. | 
ErrorCodeHandler |  | com.codename1.io.rest.ErrorCodeHandler | A generic error callback interface for an error code returned from the server | 
Externalizable |  | com.codename1.io.Externalizable | Externalizable is similar to the Java SE Externalizable interface this interface. | 
File | java.io.File replacement, File object | com.codename1.io.File | This class provides a similar API to java.io.File making it almost into a "drop in" replacement. | 
FileAccessGrants |  | com.codename1.io.FileAccessGrants | Keeps the files and folders a person picked in a file dialog usable after the app restarts. | 
FileDialogFeatures |  | com.codename1.io.filechooser.FileDialogFeatures | Capabilities a platform's file dialogs may have, queried with com.codename1.ui.Display#isFileDialogFeatureSupported(int). | 
FileDialogOption |  | com.codename1.io.filechooser.FileDialogOption | A declarative control added to a native file dialog: a checkbox, a choice list or a text field. | 
FileDialogRequest |  | com.codename1.io.filechooser.FileDialogRequest | The settings shared by OpenFileRequest and SaveFileRequest. | 
FileDialogResult |  | com.codename1.io.filechooser.FileDialogResult | The outcome of a file dialog, delivered to the callback on the EDT. | 
FilePreviewProvider |  | com.codename1.io.filechooser.FilePreviewProvider | Supplies the preview an open dialog shows beside its file list. | 
FileSystemStorage | file system, files, java.io.File, FileManager, path_provider, documents directory, read file, write file, list directory | com.codename1.io.FileSystemStorage | Unlike networking, the file system storage mostly tries to emulate java.io.File with some simplifications for mobile devices. | 
FileTypeFilter |  | com.codename1.io.filechooser.FileTypeFilter | A named group of file types a file dialog offers, such as "PNG Image" or "Text Documents". | 
FilterInputStream |  | com.codename1.io.gzip.FilterInputStream | Simple version of filter input stream | 
FilterOutputStream |  | com.codename1.io.gzip.FilterOutputStream | Dummy implementation of filter output stream | 
GraphQL |  | com.codename1.io.graphql.GraphQL | High-level GraphQL-over-HTTP invoker used by generated @GraphQLClient implementations. | 
GraphQLClients |  | com.codename1.io.graphql.GraphQLClients | Runtime registry that wires @GraphQLClient-annotated interfaces to the build-time-generated implementations. | 
GraphQLError |  | com.codename1.io.graphql.GraphQLError | One entry from a GraphQL response errors array. | 
GraphQLResponse |  | com.codename1.io.graphql.GraphQLResponse | Result of a GraphQL query or mutation. | 
GraphQLSubscription |  | com.codename1.io.graphql.GraphQLSubscription | Handle for a live GraphQL subscription. | 
GrpcClients |  | com.codename1.io.grpc.GrpcClients | Runtime registry that wires @GrpcClient-annotated interfaces to the build-time-generated implementations. | 
GrpcException |  | com.codename1.io.grpc.GrpcException | Thrown when a synchronous helper observes a non-OK gRPC status or a transport-level failure. | 
GrpcResponse |  | com.codename1.io.grpc.GrpcResponse | Result of a unary gRPC call. | 
GrpcWeb |  | com.codename1.io.grpc.GrpcWeb | High-level gRPC-Web invoker used by generated @GrpcClient implementations. | 
GZConnectionRequest |  | com.codename1.io.gzip.GZConnectionRequest | A connection request that can detect a GZipped response, parse it automatically and unzip it. | 
GZIPException |  | com.codename1.io.gzip.GZIPException | (class) | 
GZIPHeader |  | com.codename1.io.gzip.GZIPHeader | - "http://www.ietf.org/rfc/rfc1952.txt" | 
GZIPInputStream | gzip, decompress, inflate | com.codename1.io.gzip.GZIPInputStream | (class) | 
GZIPOutputStream |  | com.codename1.io.gzip.GZIPOutputStream | (class) | 
ImageDownloadService |  | com.codename1.io.services.ImageDownloadService | (deprecated) Simplifies the process of implementing an image link for labels and lists by binding a request to a component. | 
Inflater |  | com.codename1.io.gzip.Inflater | (class) | 
InflaterInputStream |  | com.codename1.io.gzip.InflaterInputStream | (class) | 
IOProgressListener |  | com.codename1.io.IOProgressListener | Callback for IO updates from a buffered input/output stream | 
JSONParseCallback |  | com.codename1.io.JSONParseCallback | The event based parser allows parsing without creating an object tree by receiving callbacks to this class. | 
JSONParseException |  | com.codename1.io.JSONParseException | Thrown by JSONParser#parseStrict(String) and its overloads for a document that is not JSON, carrying where in the text reading stopped. | 
JSONParser | JSON parse, JSONObject, JSON to Map, JSON.parse, Codable, json_serializable, parse json | com.codename1.io.JSONParser | Fast and dirty parser for JSON content on the web, it essentially returns a java.util.Map object containing the object fields mapped to their values. | 
JSONValueFactory |  | com.codename1.io.JSONValueFactory | Builds the values JSONParser#parseStrict(String, JSONValueFactory) reads. | 
JSONWriter | JSON stringify, write json, toJson | com.codename1.io.JSONWriter | Convenience JSON writer to complement JSONParser. | 
JZlib |  | com.codename1.io.gzip.JZlib | (class) | 
Log | logging, Log.d, NSLog, console.log, print, logger, slf4j, log to file, send crash log | com.codename1.io.Log | Pluggable logging framework that allows a developer to log into storage using the file connector API. | 
MalformedURLException |  | com.codename1.io.MalformedURLException | Thrown when attempting to create a URL that doesn't conform to specification. | 
MemoryLink |  | com.codename1.io.link.MemoryLink | Two links joined back to back in memory: what one writes the other reads. | 
MqttClient | MQTT, IoT messaging, paho, pub/sub broker | com.codename1.io.mqtt.MqttClient | An MQTT 3.1.1 client for QoS 0 and QoS 1. | 
MqttCodec |  | com.codename1.io.mqtt.MqttCodec | Encodes and decodes MQTT 3.1.1 control packets on plain streams, so it is independent of the transport. | 
MqttException |  | com.codename1.io.mqtt.MqttException | A malformed, oversized or unsupported MQTT packet, or an MQTT protocol violation by the peer. | 
MqttListener |  | com.codename1.io.mqtt.MqttListener | Receives the life cycle and the messages of an MqttClient. | 
MqttMessageListener |  | com.codename1.io.mqtt.MqttMessageListener | Receives the messages of one subscription made with MqttClient#subscribe(String, int, MqttMessageListener). | 
MqttOptions |  | com.codename1.io.mqtt.MqttOptions | Everything an MqttClient needs to open and identify a connection. | 
MqttPacket |  | com.codename1.io.mqtt.MqttPacket | One MQTT 3.1.1 control packet as a value. | 
MqttTopic |  | com.codename1.io.mqtt.MqttTopic | Topic names and topic filters: validation and the + / # matching rules of MQTT 3.1.1 section 4.7. | 
MultipartRequest | file upload, multipart form, form-data upload, upload image | com.codename1.io.MultipartRequest | A multipart post request allows a developer to submit large binary data files to the server in a multipart mime post request. | 
NetworkEvent |  | com.codename1.io.NetworkEvent | Event containing more meta data for network events which may be error events or an update for progress indication code. | 
NetworkGuard | offline detection, connectivity check, network reachability, is online | com.codename1.io.NetworkGuard | Interception point for cross-cutting network policy: decorating outgoing requests, and vetting the TLS certificate chain before a request body is written. | 
NetworkManager | network queue, connectivity, request threads, global headers, proxy | com.codename1.io.NetworkManager | Main entry point for managing the connection requests, this is essentially a threaded queue that makes sure to route all connections via the network thread while sending the callbacks through the Codename One EDT. | 
NetworkTracer |  | com.codename1.io.NetworkTracer | Observes every ConnectionRequest the NetworkManager runs, so a tracer can time each one and put trace context on it. | 
NetworkTypeListener |  | com.codename1.io.NetworkTypeListener | Receives notifications when the device's active network changes type (WiFi Cellular Ethernet None VPN). | 
NetworkTypePlatform |  | com.codename1.io.NetworkTypePlatform | Platform-supplied implementation of the network-type tracking API. | 
Oauth2 | legacy OAuth2 web flow (use OidcClient) | com.codename1.io.Oauth2 | (deprecated) Legacy OAuth2 authentication helper. | 
Octal |  | com.codename1.io.tar.Octal | (class) | 
OidcBrowserNative |  | com.codename1.io.oidc.OidcBrowserNative | Service-provider interface that SystemBrowser uses to dispatch a sign-in flow through the OS's hardened sign-in surface (ASWebAuthenticationSession on iOS, androidx.browser.customtabs / Credential Manager on Android). | 
OidcClient | OAuth, OIDC, OpenID Connect, AppAuth, login with Keycloak, Okta, Auth0 PKCE, SSO | com.codename1.io.oidc.OidcClient | Modern OpenID Connect / OAuth 2.0 client. | 
OidcConfiguration |  | com.codename1.io.oidc.OidcConfiguration | The subset of an OpenID Connect provider's .well-known/openid-configuration document that OidcClient cares about. | 
OidcDeviceAuthorization |  | com.codename1.io.oidc.OidcDeviceAuthorization | What an authorization server answers when a device starts the device authorization grant (RFC 8628): the code the user types, where they type it, and how the device waits. | 
OidcException |  | com.codename1.io.oidc.OidcException | Thrown for failures during an OpenID Connect / OAuth 2.0 flow driven by OidcClient. | 
OidcLoopbackRedirect |  | com.codename1.io.oidc.OidcLoopbackRedirect | Service-provider interface that SystemBrowser uses to sign in through the user's own browser on a desktop, as command-line tools do: the app listens on the loopback interface, opens the default browser at the authoriz... | 
OidcRequestAuthorizer |  | com.codename1.io.oidc.OidcRequestAuthorizer | Sends an OidcClient's access token with the application's requests, and renews it with the refresh token when the service refuses it. | 
OidcTokens |  | com.codename1.io.oidc.OidcTokens | The tokens returned by an OpenID Connect token endpoint, with convenience accessors for the OIDC ID token claims. | 
OpenFileRequest | file picker, image picker, gallery picker, document picker, UIDocumentPicker, input type=file, FileChooser, JFileChooser, open file dialog, choose file, file picker request | com.codename1.io.filechooser.OpenFileRequest | Describes a native Open dialog for com.codename1.ui.Display#showOpenDialog(OpenFileRequest, com.codename1.util.SuccessCallback). | 
Outbox | offline queue, retry later, sync queue, offline first writes | com.codename1.io.outbox.Outbox | A durable queue of outgoing messages, kept in the application's own database, for a device whose link to the server comes and goes. | 
OutboxMessage |  | com.codename1.io.outbox.OutboxMessage | One message waiting in an Outbox, as the transport receives it. | 
PkceChallenge |  | com.codename1.io.oidc.PkceChallenge | One PKCE pair (RFC 7636). | 
PreferenceListener |  | com.codename1.io.PreferenceListener | Respond to changes to the Preferences | 
Preferences | SharedPreferences, UserDefaults, NSUserDefaults, localStorage, shared_preferences, settings storage, key value store, java.util.prefs, persist a setting | com.codename1.io.Preferences | Simple map like class to store application and Codename One preference settings in the com.codename1.io.Storage. | 
Process |  | com.codename1.io.Process | A child OS process. | 
ProcessBuilder |  | com.codename1.io.ProcessBuilder | Creates desktop/backend subprocesses using JavaSE-style command lists and pipes. | 
Properties |  | com.codename1.io.Properties | A Properties object is a Hashtable where the keys and values must be Strings. | 
ProtoCodec |  | com.codename1.io.grpc.ProtoCodec | Per-class encoder / decoder for a @ProtoMessage type. | 
ProtoCodecs |  | com.codename1.io.grpc.ProtoCodecs | Runtime registry that wires @ProtoMessage classes to their build-time-generated ProtoCodecs. | 
ProtoReader |  | com.codename1.io.grpc.ProtoReader | Low-level protobuf wire-format reader used by generated ProtoCodec implementations. | 
ProtoWriter |  | com.codename1.io.grpc.ProtoWriter | Low-level protobuf wire-format writer used by generated ProtoCodec implementations. | 
PublicKeyCredential |  | com.codename1.io.webauthn.PublicKeyCredential | The authenticator's response to a passkey ceremony -- either a registration (type=public-key, response.attestationObject present) or an assertion (response.signature + response.authenticatorData present). | 
PublicKeyCredentialCreationOptions |  | com.codename1.io.webauthn.PublicKeyCredentialCreationOptions | W3C PublicKeyCredentialCreationOptionsJSON -- the options blob your relying-party server sends to start a passkey *registration* ceremony. | 
PublicKeyCredentialRequestOptions |  | com.codename1.io.webauthn.PublicKeyCredentialRequestOptions | W3C PublicKeyCredentialRequestOptionsJSON -- the options blob your relying-party server sends to start a passkey *sign-in* (assertion) ceremony. | 
RequestAuthorizer |  | com.codename1.io.RequestAuthorizer | Supplies the Authorization header of the requests an application sends to its own service, and renews it when the service refuses it. | 
RequestBuilder |  | com.codename1.io.rest.RequestBuilder | This class is used to build, invoke the http request and to get the http response | 
Response |  | com.codename1.io.rest.Response | The http Response class | 
Rest | REST client, HTTP GET, HTTP POST, fetch, axios, Retrofit, OkHttp, URLSession, http package, Dio, HttpClient, RestTemplate, WebClient, call an API | com.codename1.io.rest.Rest | This class is used to create the Http RequestBuilder(get/post/head/options/delete/put) | references/api-clients.md
RestClients |  | com.codename1.io.rest.RestClients | Runtime registry that wires @RestClient-annotated interfaces to the build-time-generated implementations. | 
RestoreCredentials | Restore Credentials, restore key, zero-tap sign-in, zero tap sign in restoration, Block Store, BlockStore, sign in on new device, device transfer login, backup login, CreateRestoreCredentialRequest, Google Play sign-in requirement | com.codename1.io.webauthn.RestoreCredentials | Zero-tap sign-in restoration: a user who signed in on their old Android device is signed in on the new one, with no screen and no tap. | 
RestoreCredentialsNative |  | com.codename1.io.webauthn.RestoreCredentialsNative | Service-provider interface for restore keys, the hidden WebAuthn credentials Android carries to a new device through backup or device transfer (Credential Manager's Restore Credentials API). | 
RSSService |  | com.codename1.io.services.RSSService | Simple RSS read and parse request, to handle errors just subclass this and override parsingError. | 
SaveContent |  | com.codename1.io.filechooser.SaveContent | Writes the content of a file once the user has chosen where to save it. | 
SaveFileRequest | save file dialog, save as, export file | com.codename1.io.filechooser.SaveFileRequest | Describes a native Save dialog for com.codename1.ui.Display#showSaveDialog(SaveFileRequest, com.codename1.util.SuccessCallback). | 
SecureStorageTokenStore |  | com.codename1.io.oidc.SecureStorageTokenStore | A TokenStore that keeps an OidcClient's tokens in the platform's secure storage -- the iOS keychain, the Android keystore, and what each desktop and browser port provides -- instead of the application's ordinary com.c... | 
SerialLink |  | com.codename1.io.link.SerialLink | A serial port: an RS-232 cable, or a USB serial adapter the operating system presents as one (COM3, /dev/ttyUSB0, /dev/ttyACM0). | 
Socket | TCP socket, raw socket, client socket, server socket | com.codename1.io.Socket | Class implementing the socket API | 
SocketConnection |  | com.codename1.io.SocketConnection | Callback for establishment of a socket connection. | 
Storage | app private storage, internal storage, sandboxed files, cache files, save object to disk, AsyncStorage | com.codename1.io.Storage | Abstracts the underlying application specific storage system, unlike the com.codename1.io.FileSystemStorage this class is a higher level abstraction. | 
StreamConnection |  | com.codename1.io.StreamConnection | A blocking, bidirectional byte stream to a remote host that can be upgraded to TLS in place. | 
StreamLink |  | com.codename1.io.link.StreamLink | A link over a pair of streams that are already connected, such as a Bluetooth socket's. | 
SystemBrowser |  | com.codename1.io.oidc.SystemBrowser | Routes an authorization-code-flow sign-in through the *system browser* (ASWebAuthenticationSession on iOS, an Android Custom Tab on Android) and resolves with the final redirect URL once the OS hands it back. | 
TarConstants |  | com.codename1.io.tar.TarConstants | (class) | 
TarEntry |  | com.codename1.io.tar.TarEntry | (class) | 
TarHeader |  | com.codename1.io.tar.TarHeader | Header | 
TarInputStream | tar archive, untar | com.codename1.io.tar.TarInputStream | (class) | 
TarOutputStream |  | com.codename1.io.tar.TarOutputStream | (class) | 
TarUtils |  | com.codename1.io.tar.TarUtils | (class) | 
TcpLink |  | com.codename1.io.link.TcpLink | A TCP connection to a device on the local network: a receipt printer on port 9100, a ZVT or nexo terminal on its configured port. | 
TokenStore |  | com.codename1.io.oidc.TokenStore | Pluggable persistence for an OidcClient's tokens. | 
TwitterRESTService |  | com.codename1.io.services.TwitterRESTService | Calls to the Twitter REST API can be performed via this class although currently support for authentication isn't implemented due to the transition to oAuth instead of basic authentication. | 
URL |  | com.codename1.io.URL | This class provides a similar API to URL making it almost into a "drop in" replacement. | 
Usb | USB, USB host, usb device | com.codename1.io.usb.Usb | USB Host API. | 
UsbDevice |  | com.codename1.io.usb.UsbDevice | One attached USB device. | 
UsbDeviceListener |  | com.codename1.io.usb.UsbDeviceListener | Callback for USB attach/detach and permission events. | 
UsbLink |  | com.codename1.io.link.UsbLink | A USB device's bulk endpoints: a USB receipt printer, or a USB CDC device -- many payment terminals -- whose serial line settings do not matter. | 
UsbPlatform |  | com.codename1.io.usb.UsbPlatform | Platform-supplied implementation of the USB host APIs. | 
Util | utilities, copy stream, read input stream to bytes, url encode, download url to file | com.codename1.io.Util | Various utility methods used for HTTP/IO operations | 
WebAuthnClient | passkeys, WebAuthn, FIDO2, passwordless login, Credential Manager, ASAuthorizationPlatformPublicKeyCredentialProvider, navigator.credentials, Windows Hello, simulator passkey | com.codename1.io.webauthn.WebAuthnClient | Modern WebAuthn / passkey client. | 
WebAuthnConditionalNative |  | com.codename1.io.webauthn.WebAuthnConditionalNative | Optional extension of WebAuthnNative for a provider that can offer passkeys in the platform's autofill suggestions -- the W3C mediation: "conditional" request. | 
WebAuthnException |  | com.codename1.io.webauthn.WebAuthnException | Thrown for failures during a WebAuthn / passkey ceremony driven by WebAuthnClient. | 
WebAuthnNative |  | com.codename1.io.webauthn.WebAuthnNative | Service-provider interface that WebAuthnClient uses to dispatch a passkey ceremony through the OS's public-key credential API (ASAuthorizationPlatformPublicKeyCredentialProvider on iOS 16+ and macOS, androidx.credenti... | 
WebServiceProxyCall |  | com.codename1.io.WebServiceProxyCall | Utility class used by the webservice proxy code to invoke server code | 
WebSocket | WebSocket, socket.io (raw), ws, OkHttp WebSocket, URLSessionWebSocketTask, realtime connection | com.codename1.io.WebSocket | Client-side WebSocket. | 
WebSocketState |  | com.codename1.io.WebSocketState | Lifecycle state of a WebSocket. | 
WiFi | WiFi, wifi scan, connect to wifi network, SSID | com.codename1.io.wifi.WiFi | Entry point for inspecting, scanning and connecting to WiFi networks. | 
WiFiConnectCallback |  | com.codename1.io.wifi.WiFiConnectCallback | Callback for WiFi.connect(...). | 
WiFiDirect |  | com.codename1.io.wifi.WiFiDirect | WiFi Direct (Wi-Fi P2P) discovery and grouping. | 
WiFiDirectListener |  | com.codename1.io.wifi.WiFiDirectListener | Listener for WiFi Direct peer discovery. | 
WiFiDirectPeer |  | com.codename1.io.wifi.WiFiDirectPeer | One peer discovered by WiFiDirect.startDiscovery(...). | 
WifiDirectPlatform |  | com.codename1.io.wifi.WifiDirectPlatform | Platform-supplied implementation of the WiFi-Direct API. | 
WiFiNetwork |  | com.codename1.io.wifi.WiFiNetwork | One entry in a WiFi scan result. | 
WifiPlatform |  | com.codename1.io.wifi.WifiPlatform | Platform-supplied implementation of the WiFi APIs. | 
WiFiScanCallback |  | com.codename1.io.wifi.WiFiScanCallback | Callback for WiFi.scan(...). | 
WiFiSecurity |  | com.codename1.io.wifi.WiFiSecurity | Security mode advertised by an access point. | 
ZipArchiveOutputStream | zip, create zip archive, compress files | com.codename1.io.zip.ZipArchiveOutputStream | Streaming ZIP writer with optional Unix permissions. | 
ZStream |  | com.codename1.io.gzip.ZStream | (deprecated) ZStream | 
