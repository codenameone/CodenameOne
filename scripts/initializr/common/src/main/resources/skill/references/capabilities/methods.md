# Methods that are a capability of their own

One-call features that live on a class, not in one of their own.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CN.canDial | can make calls, has telephony | com.codename1.ui.CN#canDial | Returns true if the device has dialing capabilities | 
CN.convertToPixels | dp to px, millimeters to pixels, density independent pixels, dip, points, rem | com.codename1.ui.CN#convertToPixels | Converts the dips count to pixels, dips are roughly 1mm in length. | references/mobile-adaptability.md
CN.dial | phone call, dial number, tel: link, call phone, ACTION_DIAL | com.codename1.ui.CN#dial | Opens the device Dialer application with the given phone number | 
CN.execute | open URL, open link in browser, Intent.ACTION_VIEW, UIApplication.open, url_launcher, Linking.openURL, launch app by URL scheme | com.codename1.ui.CN#execute | Executes the given URL on the native platform | 
CN.exitApplication | exit app, quit, finish activity, System.exit | com.codename1.ui.CN#exitApplication | Exits the application... | 
CN.getDeviceDensity | screen density, DPI, pixel ratio, devicePixelRatio | com.codename1.ui.CN#getDeviceDensity | Returns one of the density variables appropriate for this device, notice that density doesn't always correspond to resolution and an implementation might decide to change the density based on DPI constraints. | 
CN.getSharedJavascriptContext | run javascript, eval JS, JavaScript engine | com.codename1.ui.CN#getSharedJavascriptContext | Gets a reference to an application-wide shared Javascript context that can be used for running Javascript commands. | 
CN.isDarkMode | dark mode detection, prefers-color-scheme, userInterfaceStyle, night mode | com.codename1.ui.CN#isDarkMode | Returns true if the platform is in dark mode, null is returned for unknown status | 
CN.isTablet | tablet detection, device type, iPad check, form factor | com.codename1.ui.CN#isTablet | Indicates whether the device is a tablet, notice that this is often a guess. | references/mobile-adaptability.md
CN.lockOrientation | lock orientation, portrait only, screenOrientation, supportedInterfaceOrientations, rotation lock | com.codename1.ui.CN#lockOrientation | On devices that return true for canForceOrientation() this method can lock the device orientation either to portrait or landscape mode | 
CN.openGallery | open gallery, pick photo, choose image from library, PHPicker, image_picker | com.codename1.ui.CN#openGallery | Opens the device gallery to pick an image or a video. | 
CN.registerPush | register for push, push token, FCM token, device token | com.codename1.ui.CN#registerPush | Register to receive push notification, invoke this method once (ever) to receive push notifications. | 
CN.sendMessage | send email, compose mail, mailto | com.codename1.ui.CN#sendMessage | Send an email using the platform mail client. | 
CN.sendSMS | send SMS, text message, sms: link, SmsManager | com.codename1.ui.CN#sendSMS | Sends a SMS message to the given phone number | 
CN.setDarkMode | force dark mode, force light mode, theme mode override | com.codename1.ui.CN#setDarkMode | Override the default dark mode setting | 
CN.setScreenSaverEnabled | keep screen on, wake lock, idle timer disabled, FLAG_KEEP_SCREEN_ON | com.codename1.ui.CN#setScreenSaverEnabled | If isScreenSaverDisableSupported() returns true calling this method will lock the screen display on | 
CN.setTimeout | setTimeout, delayed task, run later, postDelayed, DispatchQueue asyncAfter | com.codename1.ui.CN#setTimeout | Convenience method to schedule a task to run on the EDT after timeoutms. | 
CN.share | share text, share image, share file, native share, share intent | com.codename1.ui.CN#share | Share the required information using the platform sharing services. | 
CN.vibrate | vibrate, Vibrator, vibration | com.codename1.ui.CN#vibrate | Vibrates the device for the given length of time, notice that this might ignore the time value completely on some OS's where this level of control isn't supported e.g. | 
Component.addLongPressListener | long press, long click, onLongClick, UILongPressGestureRecognizer, onLongPress, press and hold | com.codename1.ui.Component#addLongPressListener | Adds a listener to the pointer event | 
Component.addPullToRefresh | pull to refresh, swipe to refresh, SwipeRefreshLayout, UIRefreshControl, RefreshIndicator, refreshControl | com.codename1.ui.Component#addPullToRefresh | This method adds a refresh task to the Component, the task will be executed if the user has pulled the scroll beyond a certain height. | references/ui-components.md
Component.addScrollListener | scroll listener, onScroll, scroll position, scrollViewDidScroll | com.codename1.ui.Component#addScrollListener | Registers interest in receiving callbacks for scroll gained events, a scroll event is invoked when the component is scrolled. | 
Component.setDraggable | drag and drop, draggable component, reorder by drag, Draggable | com.codename1.ui.Component#setDraggable | Indicates whether this component can be dragged in a drag and drop operation rather than scroll the parent | 
Component.setDropTarget | drop target, drop zone, DragTarget | com.codename1.ui.Component#setDropTarget | Indicates whether this component can receive dropped components into it, notice that when dropping on a component or container the parents will be checked recursively to find a valid drop target | 
Component.setHidden | hide component, visibility gone, View.GONE, display none, collapse view | com.codename1.ui.Component#setHidden | Makes the components preferred size equal 0 when hidden and restores it to the default size when not. | 
Component.setTensileDragEnabled | overscroll, bounce scroll, elastic scroll | com.codename1.ui.Component#setTensileDragEnabled | Indicates whether tensile drag (dragging beyond the boundry of the component and snapping back) is enabled for this component. | 
Component.setVisible | invisible, View.INVISIBLE, visibility hidden | com.codename1.ui.Component#setVisible | Toggles visibility of the component | 
Container.animateLayout | animate layout, LayoutTransition, animateLayoutChanges, withAnimation, AnimatedContainer, layout animation | com.codename1.ui.Container#animateLayout | Animates a pending layout into place, this effectively replaces revalidate with a more visual form of animation | references/ui-components.md
Container.setSafeArea | safe area, notch padding, SafeArea, safeAreaInsets, WindowInsets, display cutout | com.codename1.ui.Container#setSafeArea | Marks this container as a "safe area", meaning that it will automatically supply sufficient padding as necessary for its children to be laid out inside the safe area of the screen. | 
Container.setScrollableY | ScrollView, vertical scroll, scrollable, UIScrollView, SingleChildScrollView, overflow auto, JScrollPane | com.codename1.ui.Container#setScrollableY | Sets whether the component should/could scroll on the Y axis | 
Display.capturePhoto | take picture, capture photo, camera shot | com.codename1.ui.Display#capturePhoto | This method tries to invoke the device native camera to capture images. | 
Display.copyToClipboard | copy to clipboard, set clipboard text | com.codename1.ui.Display#copyToClipboard | Performs a clipboard copy operation, if the native clipboard is supported by the implementation it would be used | 
Display.getUdid | device id, unique device identifier, UDID, ANDROID_ID, identifierForVendor | com.codename1.ui.Display#getUdid | Returns the UDID for devices that support it | 
Display.openNativeNavigationApp | open Google Maps directions, open Apple Maps, navigate to address, geo: intent | com.codename1.ui.Display#openNativeNavigationApp | Opens the native navigation app in the given coordinate. | 
Display.scheduleLocalNotification | schedule notification, reminder at time, alarm | com.codename1.ui.Display#scheduleLocalNotification | Schedules a local notification that will occur after the given time elapsed. | 
Display.setBadgeNumber | app icon badge, launcher badge count, applicationIconBadgeNumber, ShortcutBadger | com.codename1.ui.Display#setBadgeNumber | Sets the number that appears on the application icon in iOS | 
Label.setBadgeText | badge, notification count badge, BadgeDrawable, badge on icon, unread count | com.codename1.ui.Label#setBadgeText | Sets the badge text to be used on this label. | 
Toolbar.addMaterialCommandToSideMenu | side menu item, navigation drawer item, hamburger menu entry | com.codename1.ui.Toolbar#addMaterialCommandToSideMenu | Adds a Command to the left or right side navigation menu (according to the state of RTL) with a material design icon reference com.codename1.ui.FontImage. | 
Toolbar.addSearchCommand | search bar, SearchView, UISearchController, search in toolbar, filter list as you type | com.codename1.ui.Toolbar#addSearchCommand | This method add a search Command on the right bar of the Toolbar. | 
