---
title: "Your Settings Screen From One Annotated Class"
slug: settings-screen-from-one-class
url: /blog/settings-screen-from-one-class/
date: '2026-12-13'
author: Shai Almog
description: "Annotate static fields and Codename One generates a persisted, searchable settings screen, opens it from the macOS app menu, Windows Tools or the phone's overflow menu, and hides a developer section your testers unlock with seven taps. A builder API covers settings decided at run time, and a build hint strips the debug tier from release builds."
feed_html: "<img src=\"https://www.codenameone.com/blog/settings-screen-from-one-class.jpg\" alt=\"Your settings screen from one class\" /> Declare a setting once: it's stored, shown on a generated screen, placed in the right menu on every platform, and testers get a hidden developer section."
series: ["release-2026-12-11"]
---

![Your settings screen from one class](/blog/settings-screen-from-one-class.jpg)

Every app grows a settings screen, and nobody wants to write it. Each option needs a `Preferences` key, a component, code to load the component from the stored value, code to save it back, and a menu entry to open the screen. Then the details pile up. On a Mac, "Settings…" belongs in the application menu with Command-comma, and users notice when it isn't there. Testers want a staging server switch, verbose logging and a button that crashes the app on purpose, and none of that can ship to your users.

So you write it again, slightly differently from the last app, with slightly different bugs. As of this week, you write one class.

## Declare it once

Annotate a class with `@PreferenceGroup` and its static fields with `@Preference`:

```java {class="cn1-no-try"}
@PreferenceGroup("Display")
public class DisplayPrefs {
    @Preference(title = "Dark mode", description = "Use dark colors throughout the app")
    public static boolean darkMode;

    @Preference(title = "Font size", min = 10, max = 24, requiresRestart = true)
    public static int fontSize = 14;

    @Preference(title = "Server", visibility = SettingVisibility.DEBUG,
            choices = {"production", "staging", "local"})
    public static String server = "production";

    @PreferenceAction(title = "Dump log", visibility = SettingVisibility.DEBUG)
    public static void dumpLog() {
        Log.sendLogAsync();
    }
}
```

That's the whole thing. There's no registration call to remember, because the build generates the registration code from the annotations, with no reflection, so it's as fast on iOS as it is in the simulator.

The fields always hold the current value. Read `DisplayPrefs.fontSize` anywhere, as you'd read any field. It's loaded from `Preferences` when the app starts and updated whenever the value changes, whether the user changed it on the settings screen or your code called `Preferences.set` somewhere else. The initializer is the default.

Fields can be `boolean`, `int`, `double`, `String` or an `enum`. Numbers take `min` and `max`, a `String` with `choices` becomes a picker, an `enum` is always a picker, and a static method with `@PreferenceAction` becomes a button. If you annotate something the build can't bind, a private field, a final one or an instance field, the build fails and names the member. You find out at compile time, not from a user who reports that dark mode never sticks.

| Declaration | What the screen shows |
| --- | --- |
| `boolean` | A switch |
| `int` or `double` with `min` and `max` | The value with a chevron, and a picker over the range |
| `int` or `double` without a range | The value, edited in a dialog |
| `String` with `choices` | The value with a chevron, and a picker |
| `String` without `choices` | The text, edited in a dialog |
| `enum` | A picker over its constants |
| `@PreferenceAction` method | A button that calls the method |

## Enums, ordering and keys that survive refactoring

An enum is the cleanest way to declare a choice, because the compiler checks every place you read it:

```java {class="cn1-no-try"}
public enum SyncMode { WIFI_ONLY, ANY_NETWORK, MANUAL }

@PreferenceGroup(value = "Sync", order = 2)
public class SyncPrefs {
    @Preference(title = "Sync", description = "When to upload your notes", order = 1)
    public static SyncMode mode = SyncMode.WIFI_ONLY;

    @Preference(title = "Interval (minutes)", min = 5, max = 120, order = 2,
            visibility = SettingVisibility.ADVANCED)
    public static int interval = 15;

    @Preference(title = "Keep deleted notes (days)", key = "trashDays", min = 0, max = 90, order = 3)
    public static int keepDeleted = 30;

    @PreferenceAction(title = "Sync now", description = "Upload everything that changed", order = 4)
    public static void syncNow() {
        SyncService.start();
    }
}
```

`order` sorts groups on the screen and settings inside a group. `SettingVisibility.ADVANCED` puts a setting behind the "Show advanced settings" switch, so the everyday screen stays short. Each setting is stored under `ClassName.fieldName` unless `key` says otherwise. That matters the day you rename a field: set `key` to the old key, the whole `ClassName.fieldName` string such as `SyncPrefs.keepDeleted`, and every user keeps the value they stored with the previous version of your app.

A custom action is any static, no-argument method. "Sync now", "Clear cache", "Sign out", and "Export my data" each take a single annotated method, and they sit in the same searchable list as everything else.

## How the generated registration works

The annotations never get read at run time. A processor in the build reads them and writes plain Java next to your class:

{{< mermaid >}}
flowchart TD
    A["DisplayPrefs.java<br/>@PreferenceGroup"] --> P[Settings annotation processor<br/>at build time]
    P --> G["DisplayPrefsCn1Settings.register()<br/>one Setting per field and action"]
    P --> B["cn1app.SettingsBootstrap<br/>calls every register()"]
    B --> S[App stub creates it<br/>before Display.init]
    G --> L[Fields loaded from Preferences<br/>once the display is ready]
    L --> W[Every change writes the field back]
{{< /mermaid >}}

For every annotated class the build generates `DisplayPrefsCn1Settings`, whose static `register()` creates a `Setting` for each field and action, loads each field from `Preferences`, and assigns the field again on every change. Those are ordinary field assignments and method calls. A single generated `SettingsBootstrap` calls every `register()`, and the per-build application stub creates it before the app starts. The simulator finds the same class by name, so what you see in the simulator is what ships.

Since it's all plain code, the iOS translator sees every reference and keeps what you use, and nothing relies on reflection that a device might not have. Registration also waits for the display to initialize, so your class's static initializer never runs too early.

## React when a value changes

Reading a field is enough most of the time. When the app has to act the moment a value changes, attach a listener to the setting. It fires on the thread that made the change, after the value is stored:

```java {class="cn1-no-try"}
Settings.get("DisplayPrefs.darkMode").addChangeListener(setting -> {
    boolean dark = ((BooleanSetting) setting).get();
    UIManager.getInstance().setThemeProps(dark ? darkTheme : lightTheme);
    Display.getInstance().getCurrent().refreshTheme();
});
```

The listener hears about every change, from the settings screen or from a `Preferences.set` anywhere else in your code, so there's one place to apply a theme switch and you never miss a change. Read the new value from the `Setting` you're handed, as above. Listeners run newest first, so yours runs before the one that updates the annotated field, and `DisplayPrefs.darkMode` still holds the old value inside it. `removeChangeListener` detaches it, and `Setting.reset()` puts a value back to its default.

## Show it where each platform expects it

One line adds the settings command to a form:

```java {class="cn1-no-try"}
Settings.install(mainForm);
```

On a phone it goes in the overflow menu. On a desktop build with a native menu bar it carries the settings role, so it appears as "Settings…" in the macOS application menu, under Tools on Windows and under Edit on Linux, the way native desktop apps place it. You don't write three menu layouts for three desktops.

The screen groups the settings, gives each type a control, and has a search command that filters by title, description, and group. Choices and ranged numbers show their value with a chevron and open a picker from anywhere on the row. Wide numbers and text edit in a dialog. Settings marked `requiresRestart` say so, advanced ones wait behind a switch, and the last row shows the app's name and version.

![The generated settings screen with Display and Sync groups](/blog/media-1211/settings-screen.png)

Every row shares one inset in millimeters, so labels, values and switches line up on every density.

You don't have to use `install`. `Settings.createCommand()` returns the same command to place in a side menu or a toolbar yourself, and `Settings.show()` opens the screen from any button. `Settings.setTitle` names the screen, and `Settings.setVersionText` replaces the text on the version row.

## Theming the screen

The screen styles itself from UIIDs when your theme defines them, and falls back to the theme's list styles and its own spacing when it doesn't. So it looks right out of the box and looks like your app the moment you want it to:

| UIID | Styles | Falls back to |
| --- | --- | --- |
| `SettingsGroupHeader` | The heading above each group | `MultiLine2` |
| `SettingsTitle` | A setting's title | `MultiLine1` |
| `SettingsDescription` | The line under a title | `MultiLine2` |
| `SettingsValue` | The value shown with a chevron | `MultiLine2` |
| `SettingsAction` | Action buttons | `MultiLine1` |
| `SettingsVersion` | The version row at the bottom | `MultiLine2` |
| `SettingsRow` | Each row's container | `Container` |

In CSS that's a few lines:

```css
SettingsGroupHeader {
    color: #2563eb;
    font-size: 2.5mm;
    font-weight: bold;
}
SettingsValue {
    color: #6b7280;
}
```

## The hidden developer section

Mark a setting `SettingVisibility.DEBUG` and it stays hidden until someone unlocks the debug tier. By default that's seven taps on the version row, the same gesture Android uses for its developer options:

```java {class="cn1-no-try"}
Settings.setDebugUnlock(DebugUnlock.tapSequence(7).withPasscode("4321"));
Settings.install(mainForm);
```

Your QA team switches to the staging server on a production build, turns on verbose logging, and reproduces the bug without a special build. Once unlocked, it stays unlocked across restarts until they tap Hide debug settings.

![The settings screen with the Developer group unlocked](/blog/media-1211/settings-debug-unlocked.png)

Other policies cover other teams:

| Policy | Who sees the debug settings |
| --- | --- |
| `DebugUnlock.tapSequence(7)` | Anyone who taps the version row seven times. This is the default |
| `tapSequence(n).withPasscode(code)` | Someone who taps `n` times and then knows the code |
| `DebugUnlock.always()` | Everyone, which suits an internal build |
| `DebugUnlock.never()` | Nobody, for good |
| `.unlockedInSimulator(true)` | You, in the simulator, without tapping |

Pick the policy from what you know at startup. A build for the QA team can open the tier outright while the store build keeps the taps and the code:

```java {class="cn1-no-try"}
DebugUnlock policy = DebugUnlock.tapSequence(7)
        .withPasscode("4321")
        .unlockedInSimulator(true);
Settings.setDebugUnlock(policy);
if (Settings.isDebugUnlocked()) {
    Log.setLevel(Log.DEBUG);
}
```

{{< mermaid >}}
stateDiagram-v2
    [*] --> Hidden
    Hidden --> Counting: tap the version row
    Counting --> Counting: more taps
    Counting --> Passcode: seventh tap, passcode set
    Counting --> Unlocked: seventh tap, no passcode
    Passcode --> Unlocked: right code
    Passcode --> Hidden: wrong code
    Unlocked --> Unlocked: app restarts
    Unlocked --> Hidden: Hide debug settings
{{< /mermaid >}}

The debug tier is where testers get real power. A server switch, verbose logging, a "crash now" button, a "reset onboarding" button, and a "clear every cache" button each take a single annotated member, and none of them needs a separate build.

Hidden isn't the same as gone, so for a release a build hint removes the debug tier entirely:

```properties
codename1.arg.settings.debug=strip
```

That leaves every debug setting and action out of the generated registrations, so nobody can unlock what isn't there. The annotated fields and methods stay in your classes, and the optimizer drops them when nothing else in the app uses them.

| `settings.debug` | What the build generates |
| --- | --- |
| not set | Every setting, with debug ones behind your `DebugUnlock` policy |
| `strip` | No debug settings or actions at all |
| `unlocked` | A call to `Settings.setDebugUnlock(DebugUnlock.always())` before the app starts. Your own `setDebugUnlock` runs later and wins |

The build reads the hint from `codenameone_settings.properties` as it compiles, and only from there: a `-Dcodename1.arg.settings.debug=strip` on the Maven command line doesn't reach it. It applies to every build that compiles with it, the simulator included. So have your release or tester job add the line to that file before it builds, and keep it out of the copy you develop with, or you'll strip your own debug tools. It affects annotated settings only. Settings you declare in code are yours to leave out.

## Or build it in code

Some settings depend on the device or on what your server says. The builder declares the same settings at run time:

```java {class="cn1-no-try"}
Settings.group("Display")
        .bool("darkMode", "Dark mode", false).describe("Use dark colors throughout the app")
        .integer("fontSize", "Font size", 14, 10, 24)
        .choice("startScreen", "Start screen", "Notes", "Notes", "Folders", "Search");
Settings.group("Sync")
        .bool("cellular", "Sync over cellular", true).advanced()
        .integer("syncInterval", "Sync interval (minutes)", 15, 5, 120);
Settings.group("Developer").debug()
        .choice("server", "Server", "production", "production", "staging", "local")
        .action("crash", "Crash now", () -> {
            throw new IllegalStateException("Test crash");
        });
```

`advanced()` and `debug()` apply to every setting after them in the group, and `describe` adds a line under the setting declared last. Read a value through its typed object and watch it the same way as an annotated one:

```java {class="cn1-no-try"}
IntSetting fontSize = (IntSetting) Settings.get("fontSize");
applyFont(fontSize.get());
fontSize.addChangeListener(s -> applyFont(((IntSetting) s).get()));

ChoiceSetting start = (ChoiceSetting) Settings.get("startScreen");
if ("Search".equals(start.get())) {
    showSearch();
}
```

The builder suits settings your server decides. Fetch a feature list at startup, call `bool` for each flag, and the screen grows a row per flag with no release. Each typed class, `BooleanSetting`, `IntSetting`, `DoubleSetting`, `TextSetting`, and `ChoiceSetting`, has a `get` and a `set`, and `set` stores the value and notifies listeners the same way the screen does.

## Why this belongs in the framework

A settings screen is the definition of boilerplate. It's the same in every app and slightly wrong in most of them: a value that isn't persisted, a switch that doesn't update until restart, a desktop build with its settings in the wrong menu, a debug flag that shipped to production. Declaring a setting once and generating the rest removes every one of those bugs at the source. And when your agent adds a feature flag, it adds one annotated field instead of touching four files.

The [Application Settings chapter](/developer-guide/#app-settings-section) of the developer guide has the reference. Tomorrow: {{< post-link path="/blog/google-play-memory-rules" text="Google Play's new memory rules, and why your app is already ahead" >}}.
