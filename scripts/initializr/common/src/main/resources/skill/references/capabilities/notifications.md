# com.codename1.notifications

Public API in `com.codename1.notifications` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.notifications |  | com.codename1.notifications | Local Notification API | 
LocalNotification | local notification, scheduled notification, reminder, NotificationCompat, UNUserNotificationCenter, flutter_local_notifications, alarm notification | com.codename1.notifications.LocalNotification | Local notifications are user notifications that are scheduled by the app itself. | 
LocalNotificationCallback |  | com.codename1.notifications.LocalNotificationCallback | An interface that can be implemented by the application's main class (i.e. | 
NotificationChannelBuilder |  | com.codename1.notifications.NotificationChannelBuilder | Builds and registers a notification channel. | 
NotificationPermissionCallback |  | com.codename1.notifications.NotificationPermissionCallback | Callback used to receive the outcome of a notification permission request issued via com.codename1.ui.Display#requestNotificationPermission(NotificationPermissionCallback). | 
NotificationPermissionRequest |  | com.codename1.notifications.NotificationPermissionRequest | Describes which notification capabilities an app wants to request when calling com.codename1.ui.Display#requestNotificationPermission(NotificationPermissionRequest, NotificationPermissionCallback). | 
NotificationPermissionResult |  | com.codename1.notifications.NotificationPermissionResult | The result of a notification permission request delivered to a NotificationPermissionCallback. | 
