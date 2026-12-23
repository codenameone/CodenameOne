# com.codename1.system

Public API in `com.codename1.system` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AppUpdates | service worker update, PWA update, new version of a web app, skipWaiting, SwUpdate, reload to update, in-app update, force update, check for new version, minimum version, minimum supported version, required update, recommended update, update prompt, mandatory update, kill switch, update gate, AppUpdateManager, Siren, upgrader, open app store page, store listing link, per-store update policy, multi-store update, installer package, install source, AppGallery update, Amazon Appstore update | com.codename1.system.AppUpdates | Checks whether a newer version of the app is in the store, decides how strongly the user should be pushed to install it, and helps them do so. | 
Battery | battery level, charging state, BatteryManager, UIDevice battery | com.codename1.system.Battery | Battery level, charging state and low power mode. | 
com.codename1.system |  | com.codename1.system | Low level calls into the Codename One system, including support for making platform native API calls. | 
CrashReport |  | com.codename1.system.CrashReport | Invoked to indicate that an exception occurred, it is up to the developer to decide whether to send the device log to the server by invoking Log.sendLog(). | 
DefaultCrashReporter |  | com.codename1.system.DefaultCrashReporter | A default implementation of the crash reporter that instantly sends the crash data to the server. | 
Lifecycle | app lifecycle, onCreate, onResume, onPause, AppDelegate, applicationDidBecomeActive, main class, start stop | com.codename1.system.Lifecycle | Optional helper class that implements the Codename One lifecycle methods with reasonable default implementations to help keep sample code smaller. | 
NativeInterface | native code, JNI, platform channel, MethodChannel, native module, call Objective-C, call Swift, call Kotlin, call Android API | com.codename1.system.NativeInterface | This is a marker interface that should be extended by a user interface in order to indicate that said interface is implemented in native code. | references/native-interfaces.md
NativeLookup | load native implementation, native interface lookup | com.codename1.system.NativeLookup | Creates an instance of the native interface which will call the underlying platform using the convention documented in the package docs. | references/native-interfaces.md
Permissions | runtime permissions, request permission, ActivityCompat.requestPermissions, permission_handler, authorization status | com.codename1.system.Permissions | Checks and requests runtime permissions in one place. | 
ScreenBrightness | screen brightness, keep screen on, wake lock | com.codename1.system.ScreenBrightness | The application window's screen brightness, and keeping the screen on. | 
SimulatorHookExecutor |  | com.codename1.system.SimulatorHookExecutor | Cross-platform registry of named actions that the JavaSE simulator exposes. | 
URLCallback |  | com.codename1.system.URLCallback | In platforms that support opening an application via URL this interface can be implemented by the main class to support such functionality. | 
