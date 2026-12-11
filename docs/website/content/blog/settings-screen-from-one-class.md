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

Every app grows a settings screen, and nobody wants to write it. Each option needs a `Preferences` key, a component, code to load the component from the stored value, code to save it back, and a menu entry to open the screen. Then the details pile up. On a Mac, "Settings..." belongs in the application menu with Command-comma, and users notice when it isn't there. Testers want a staging server switch, verbose logging and a button that crashes the app on purpose, and none of that can ship to your users.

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

## Show it where each platform expects it

One line adds the settings command to a form:

```java {class="cn1-no-try"}
Settings.install(mainForm);
```

On a phone it goes in the overflow menu. On a desktop build with a native menu bar it carries the settings role, so it appears as "Settings..." in the macOS application menu, under Tools on Windows and under Edit on Linux, the way native desktop apps place it. You don't write three menu layouts for three desktops.

The screen groups the settings, gives each type a control, and has a search command that filters by title, description and group. Choices and ranged numbers show their value with a chevron and open a picker from anywhere on the row. Wide numbers and text edit in a dialog. Settings marked `requiresRestart` say so, advanced ones wait behind a switch, and the last row shows the app's name and version.

![The generated settings screen with Display and Sync groups](/blog/media-1211/settings-screen.png)

Every row shares one inset in millimeters, so labels, values and switches line up on every density. If your theme defines the `SettingsValue`, `SettingsAction` or `SettingsVersion` UIIDs, the screen uses them. If not, it looks like the screenshot.

## The hidden developer section

Mark a setting `SettingVisibility.DEBUG` and it stays hidden until someone unlocks the debug tier. By default that's seven taps on the version row, the same gesture Android uses for its developer options:

```java {class="cn1-no-try"}
Settings.setDebugUnlock(DebugUnlock.tapSequence(7).withPasscode("4321"));
Settings.install(mainForm);
```

Your QA team switches to the staging server on a production build, turns on verbose logging, and reproduces the bug without a special build. Once unlocked, it stays unlocked across restarts until they tap Hide debug settings.

![The settings screen with the Developer group unlocked](/blog/media-1211/settings-debug-unlocked.png)

Other policies cover other teams. `DebugUnlock.always()` suits an internal build, `DebugUnlock.never()` locks it for good, and `unlockedInSimulator(true)` skips the taps while you develop.

Hidden isn't the same as gone, so for a release a build hint removes the debug tier entirely:

```properties
codename1.arg.settings.debug=strip
```

That leaves every debug setting and action out of the generated registrations, so nobody can unlock what isn't there. The opposite, `unlocked`, opens the tier for a tester build.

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

`advanced()` and `debug()` apply to every setting after them in the group. Read a value with `((IntSetting) Settings.get("fontSize")).get()` or watch it with `addChangeListener`.

## Why this belongs in the framework

A settings screen is the definition of boilerplate. It's the same in every app and slightly wrong in most of them: a value that isn't persisted, a switch that doesn't update until restart, a desktop build with its settings in the wrong menu, a debug flag that shipped to production. Declaring a setting once and generating the rest removes every one of those bugs at the source. And when your agent adds a feature flag, it adds one annotated field instead of touching four files.

The [Application Settings chapter](/developer-guide/#app-settings-section) of the developer guide has the reference. Tomorrow: {{< post-link path="/blog/google-play-memory-rules" text="Google Play's new memory rules, and why your app is already ahead" >}}.
