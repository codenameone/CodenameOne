/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.build.shared;

import com.codename1.build.shared.BuildHints.Hint;

import java.util.List;

/**
 * Desktop, native Windows, native Linux and JavaScript build hints.
 *
 * <p>Seeded by mining every {@code getArg} call site in the builders, so the
 * name and the default match what the build actually reads. Curated entries
 * carry an annotation attribute and, where the domain is provably closed, an
 * enum; the rest are described but set through
 * {@code codenameone_settings.properties}.</p>
 *
 * <p>Split out of {@link BuildHints} because a single class initializer
 * holding every entry would exceed the JVM's 64KB per-method limit.</p>
 */
final class BuildHintsDesktop {

    private BuildHintsDesktop() {
    }

    static void register(List<Hint> h) {

        h.add(new Hint("desktop.title")
                .group(HintGroup.DESKTOP)
                .type(HintType.STRING)
                .platform("desktop"));

        h.add(new Hint("javascript.background_color")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Legacy alias for the PWA background color. `javascript.manifest.background_color` takes precedence."));

        h.add(new Hint("javascript.theme_color")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Legacy alias for the PWA theme color. `javascript.manifest.theme_color` takes precedence."));

        h.add(new Hint("javascript.short_name")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Legacy alias for the PWA short name. `javascript.manifest.short_name` takes precedence."));

        h.add(new Hint("javascript.prefetch")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Comma-separated bundle files the app fetches while it starts, such as its fonts "
                        + "(`assets/Inter-Regular.ttf`) or `theme.res`, for `index.html` to prefetch. They then "
                        + "download alongside the app's scripts instead of after them. The scripts the app's "
                        + "worker imports are always prefetched. A path that isn't a file of the bundle, letter "
                        + "case included, fails the build."));

        h.add(new Hint("javascript.pwa.precacheExclude")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Comma-separated patterns of bundle files the offline cache leaves out, such as "
                        + "`assets/*.zip`. Once the app has started, its service worker downloads every file "
                        + "of the bundle so it can run offline; large files the app opens only on demand "
                        + "can be left to the network instead. `*` matches within one folder and `**` "
                        + "across folders. An excluded file isn't available offline. A pattern that matches no "
                        + "file fails the build, and so does one that would leave out the page, a script, "
                        + "stylesheet or manifest it loads, the worker's scripts or a file named in "
                        + "`javascript.prefetch`."));

        h.add(new Hint("javascript.orientation")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Legacy alias for the PWA screen orientation. `javascript.manifest.orientation` takes precedence."
                        + " Omitted by default so the browser can use any orientation."));

        h.add(new Hint("javascript.extension")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .platform("javascript")
                .doc("Whether the JavaScript build also writes `<Main>-extension.zip`, the companion browser"
                        + " extension. Unset, the build writes it when the app uses `com.codename1.extension.BrowserExtension`"
                        + " or sets `@WebExtension(appUrls)`; `false` turns it off, `true` forces it."));

        h.add(new Hint("javascript.includeVideoJS")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("javascript"));

        h.add(new Hint("javascript.inject_proxy")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("javascript")
                .doc("true/false (defaults to `true`). The ParparVM builder generates a same-origin proxy "
                        + "bundle and configures the app to use it. Setting this to `false` disables both proxy "
                        + "generation and proxy URL injection."));

        h.add(new Hint("javascript.allowBrowserTranslation")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("javascript")
                .doc("true/false (defaults to `false`). By default the page opts out of browser "
                        + "machine translation (`<meta name=\"google\" content=\"notranslate\">` and "
                        + "`translate=\"no\"`), because a translator rewriting the page under the running "
                        + "app, or loading it through a translation proxy, breaks it. Set to `true` to let "
                        + "the browser offer translation."));

        h.add(new Hint("javascript.darkreaderLock")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("javascript")
                .doc("true/false (defaults to `true`). Emits `<meta name=\"darkreader-lock\">` so the "
                        + "Dark Reader extension leaves the app's own colors alone. Dark Reader honours the "
                        + "lock in its default Dynamic mode only; its Filter, Filter+ and Static modes "
                        + "ignore it. Set to `false` to omit the tag."));

        h.add(new Hint("javascript.splash.appearance")
                .group(HintGroup.JAVASCRIPT)
                .values("SplashAppearance", "auto", "light", "dark")
                .platform("javascript")
                .doc("Which colors the loading screen uses. Defaults to `auto` when any "
                        + "`javascript.splash.dark*` color is set and to `light` otherwise, so an app "
                        + "that never asked for a dark loading screen doesn't get one. `auto` follows the "
                        + "browser's light/dark preference, or the choice the app remembered with "
                        + "`Display.setProperty(\"platformHint.javascript.splashAppearance\", \"dark\")`. "
                        + "`light` and `dark` always use that set, for apps with one appearance."));

        h.add(new Hint("javascript.splash.background")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#ffffff")
                .platform("javascript")
                .doc("The loading screen's background in light appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.textColor")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#666666")
                .platform("javascript")
                .doc("The color of the application name on the loading screen in light appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.accentColor")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#0072ff")
                .platform("javascript")
                .doc("The color of the loading screen's animation in light appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.darkBackground")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#121212")
                .platform("javascript")
                .doc("The loading screen's background in dark appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.darkTextColor")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#b3b3b3")
                .platform("javascript")
                .doc("The color of the application name on the loading screen in dark appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.darkAccentColor")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("#4da3ff")
                .platform("javascript")
                .doc("The color of the loading screen's animation in dark appearance, as a hex color (`#rgb`, `#rrggbb`, "
                        + "with optional alpha) or a CSS color name. Applied from the first frame the "
                        + "page paints until the first form shows."));

        h.add(new Hint("javascript.splash.logo")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("The image in the middle of the loading screen, as a path relative to "
                        + "the bundle's `index.html` (letters, digits, `/`, `.`, `-` and `_`). Defaults to the "
                        + "app icon, but not to the stock icon of a new project; `none` shows no image."));

        h.add(new Hint("javascript.desktopTheme")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("auto")
                .valuePattern("auto|fluent|aqua|adwaita|none")
                .platform("javascript")
                .doc("The native theme a desktop browser gets. `auto` (default) picks Windows Fluent, "
                        + "macOS Aqua or GNOME Adwaita from the browser's operating system when "
                        + "`nativeTheme=native`; phones and tablets keep the iOS and Android themes. "
                        + "`fluent`, `aqua` or `adwaita` pins one theme for every desktop browser, so "
                        + "the bundle carries only that one. `none` keeps the mobile themes on the "
                        + "desktop too."));

        h.add(new Hint("javascript.native.theme")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("An explicit native theme resource, such as `/WindowsFluentTheme.res`, used in "
                        + "every browser instead of the one the theme hints and the browser would pick."));

        h.add(new Hint("javascript.portSources")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript"));

        h.add(new Hint("javascript.proxy.allowedTargets")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("Comma-separated target origins, host names, or wildcard subdomains that a generated "
                        + "proxy may access, for example `https://api.example.com,*.services.example.org`. If "
                        + "omitted, the proxy accepts any HTTP or HTTPS target and the build emits a warning."));

        h.add(new Hint("javascript.proxy.target")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("jakarta-servlet")
                .platform("javascript")
                .doc("The generated ParparVM proxy deployment platform. Supported values are `jakarta-servlet` "
                        + "(default), `javax-servlet`, `node`, `php`, `aws-lambda`, `google-cloud-functions`, "
                        + "`cloudflare-workers`, and `none`."));

        h.add(new Hint("javascript.proxy.url")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .platform("javascript")
                .doc("The URL of an existing proxy to use for network requests. Setting it suppresses "
                        + "generated proxy packaging unless `javascript.proxy.target` is also set. If "
                        + "`javascript.inject_proxy` is `false`, this build hint is ignored."));

        h.add(new Hint("javascript.pruneThemes")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("javascript")
                .doc("true/false (defaults to `true`). The build ships only the native themes the "
                        + "application can reach from its theme hints, plus any theme its code names "
                        + "as a string. Set to `false` for an application that loads a native theme by "
                        + "a name it computes or reads from configuration, which no build can see."));

        h.add(new Hint("javascript.textSelection")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("javascript")
                .doc("true/false (defaults to `false`). Makes read-only text -- labels, span labels and "
                        + "non-editable text areas -- selectable and copyable in every form, using the "
                        + "framework's own text selection. A mouse selects by dragging; a touch screen "
                        + "selects with a long press, so a swipe still scrolls."));

        h.add(new Hint("javascript.titleBar")
                .group(HintGroup.JAVASCRIPT)
                .type(HintType.STRING)
                .def("toolbar")
                .valuePattern("toolbar|html")
                .platform("javascript")
                .doc("How a desktop native theme presents the form title and commands in a browser. "
                        + "`toolbar` (default) keeps the Toolbar in the app, styled by the desktop theme. "
                        + "`html` shows the title in an HTML title bar and the commands in an HTML menu "
                        + "bar above the app, the way the native desktop ports use the window title and "
                        + "the system menu bar."));

        h.add(new Hint("steam.appId")
                .group(HintGroup.STEAM)
                .type(HintType.STRING)
                .valuePattern("[0-9]+")
                .platform("linux")
                .doc("The Steamworks app id. Required by the `steam` build target: it goes into the "
                        + "generated SteamPipe build scripts and into `launch.sh`, which hands it to the "
                        + "application so Steamworks connects even when the game is started outside Steam."));

        h.add(new Hint("steam.depotId")
                .group(HintGroup.STEAM)
                .type(HintType.STRING)
                .valuePattern("[0-9]+")
                .platform("linux")
                .doc("The Linux depot to upload the build into. Defaults to `steam.appId` + 1, which is "
                        + "the depot Steamworks creates with a new app."));

        h.add(new Hint("steam.branch")
                .group(HintGroup.STEAM)
                .type(HintType.STRING)
                .platform("linux")
                .doc("A beta branch to set the uploaded build live on, such as `beta`. Empty (default) "
                        + "uploads without setting it live. Valve doesn't allow setting the default branch "
                        + "live from an upload: do that in the Steamworks partner site."));

        h.add(new Hint("steam.buildDescription")
                .group(HintGroup.STEAM)
                .type(HintType.STRING)
                .platform("linux")
                .doc("The description shown for the build in the Steamworks build list. Defaults to the "
                        + "application version."));

        h.add(new Hint("steam.sdkPath")
                .group(HintGroup.STEAM)
                .type(HintType.STRING)
                .platform("linux")
                .doc("Local builds only: the unzipped Steamworks SDK, whose redistributable "
                        + "`libsteam_api.so` is packaged with the game. Also read from the `STEAMWORKS_SDK` "
                        + "environment variable; the cloud build supplies it itself. Without it the game is "
                        + "packaged without Steamworks, and `GameServices` reports unavailable."));

        h.add(new Hint("steam.package")
                .group(HintGroup.STEAM)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("linux")
                .doc("true/false (defaults to `false`). Lays a native Linux build out as a Steam depot "
                        + "with its SteamPipe scripts. `cn1:buildSteam` and `cn1:buildSteamLocal` set it."));

        h.add(new Hint("steam.fullscreen")
                .group(HintGroup.STEAM)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("linux")
                .doc("true/false (defaults to `true`). Starts the game fullscreen, as Steam Deck and "
                        + "Steam Machine players expect."));

        h.add(new Hint("linux.arch")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux"));

        h.add(new Hint("linux.embedded")
                .group(HintGroup.LINUX)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("linux")
                .doc("Builds for an embedded Linux device: the application owns the screen through "
                        + "DRM/KMS or the framebuffer, with no window system and no GTK, and reads "
                        + "touch, mouse, keyboard and rotary input straight from evdev."));

        h.add(new Hint("linux.embedded.board")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .def("generic-arm64")
                .platform("linux")
                .doc("Board profile for `linux.embedded`, which sets the architecture and display "
                        + "defaults: `rpi5`, `rpi4`, `rpi3`, `rpi-zero2`, `rpi-armv7`, `rpi-touch7`, "
                        + "`imx8`, `imx6`, `rk3588`, `jetson`, `beagleplay`, `visionfive2`, "
                        + "`generic-arm64`, `generic-armv7`, `generic-x64` or `generic-riscv64`."));

        h.add(new Hint("linux.embedded.display")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .def("auto")
                .platform("linux")
                .doc("Default display backend for `linux.embedded`: `auto` (KMS, then the "
                        + "framebuffer), `kms`, `fbdev`, `memory` or `headless`. `CN1_DISPLAY` on the "
                        + "device overrides it."));

        h.add(new Hint("linux.embedded.renderer")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux")
                .doc("Renderer for `linux.embedded`: `gpu` draws with OpenGL ES 2 on a GBM surface "
                        + "over KMS, `software` with the CPU. Defaults to the board profile's choice, "
                        + "`gpu` for boards with a reliable Mesa driver. A `gpu` build links libgbm, "
                        + "libEGL and libGLESv2 and still falls back to software on a device where "
                        + "they find no GPU."));

        h.add(new Hint("linux.embedded.rotation")
                .group(HintGroup.LINUX)
                .type(HintType.INT)
                .def("0")
                .platform("linux")
                .doc("Clockwise panel rotation for `linux.embedded`: 0, 90, 180 or 270."));

        h.add(new Hint("linux.embedded.dpi")
                .group(HintGroup.LINUX)
                .type(HintType.INT)
                .def("0")
                .platform("linux")
                .doc("Panel density for `linux.embedded` when the display doesn't report its "
                        + "physical size; 0 uses what the panel reports."));

        h.add(new Hint("linux.sysroot")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux")
                .doc("Target sysroot (a Yocto SDK, Buildroot staging directory or a mounted device "
                        + "image) whose headers and libraries a cross build compiles and links against."));

        h.add(new Hint("linux.nativeVerify")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux")
                .doc("`nativeVerify` for the native Linux translation alone."));

        h.add(new Hint("linux.cc")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux"));

        h.add(new Hint("linux.debug")
                .group(HintGroup.LINUX)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("linux")
                .risk(false, "(?i)true",
                        "A debug build is not the one to publish. Remove it for the release."));

        h.add(new Hint("linux.libc")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .def("glibc")
                .platform("linux"));

        h.add(new Hint("linux.musl")
                .group(HintGroup.LINUX)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("linux"));

        h.add(new Hint("linux.muslNativeCc")
                .group(HintGroup.LINUX)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("linux"));

        h.add(new Hint("linux.toolchain")
                .group(HintGroup.LINUX)
                .type(HintType.STRING)
                .platform("linux"));

        h.add(new Hint("windows.arch")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows")
                .doc("Native Windows port only (the `windows-native` build target -- not the JVM `win.*` "
                        + "desktop hints above). Target CPU architecture for the standalone `.exe`: `x64` (the "
                        + "default) or `arm64`. Accepts the usual synonyms (`x86_64`/`amd64`, `aarch64`). clang-cl "
                        + "cross-compiles to the chosen architecture from either host. See the "
                        + "link:#_working_with_the_native_windows_port[Working with the native Windows port "
                        + "chapter]."));

        h.add(new Hint("windows.calendar.restrictedCapability")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("windows"));

        h.add(new Hint("windows.nativeVerify")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows")
                .doc("`nativeVerify` for the native Windows translation alone."));

        h.add(new Hint("windows.debug")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("windows")
                .doc("Native Windows port only. true/false (defaults to false). When `false` the `.exe` is "
                        + "built optimized and *stripped* -- no PDB, dead-stripped unreferenced code (`/OPT:REF`) "
                        + "and folded identical functions (`/OPT:ICF`) -- which is the shipping default. Set `true` "
                        + "to keep debug symbols (a `.pdb` next to the exe, via `RelWithDebInfo` / clang-cl `/Zi` + "
                        + "linker `/DEBUG`) so a native crash address can be symbolized during development. "
                        + "Optimizations stay on in both cases.")
                .risk(false, "(?i)true",
                        "The executable keeps its debug symbols and is not stripped: a larger download. Remove it "
                        + "before publishing."));

        h.add(new Hint("windows.msix")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("windows"));

        h.add(new Hint("windows.msix.identityName")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.msix.password")
                .group(HintGroup.WINDOWS)
                .type(HintType.SECRET)
                .platform("windows"));

        h.add(new Hint("windows.msix.pfx")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.msix.publisher")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.msix.version")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.embedded")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("windows")
                .doc("Native Windows port only. Builds the kiosk target for a Windows IoT Enterprise "
                        + "device: one borderless, topmost window covering a whole monitor, the Windows key "
                        + "and the shell's task switching shortcuts filtered, and text edited through an "
                        + "on-screen keyboard. `cn1:deploy-device` installs it as the device's shell through "
                        + "Shell Launcher. Can't be combined with `windows.xbox`."));

        h.add(new Hint("windows.embedded.board")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .def("generic-x64")
                .platform("windows")
                .doc("Board profile for `windows.embedded`, which sets the architecture and the "
                        + "cursor and density defaults: `generic-x64`, `generic-x64-mouse`, "
                        + "`generic-arm64`, `imx8` or `qualcomm-iot`."));

        h.add(new Hint("windows.embedded.rotation")
                .group(HintGroup.WINDOWS)
                .type(HintType.INT)
                .def("0")
                .platform("windows")
                .doc("Clockwise rotation `windows.embedded` applies to its monitor while it runs: "
                        + "0, 90, 180 or 270. Windows restores the panel's own orientation when the "
                        + "application exits. `CN1_ROTATION` on the device overrides it."));

        h.add(new Hint("windows.embedded.dpi")
                .group(HintGroup.WINDOWS)
                .type(HintType.INT)
                .def("0")
                .platform("windows")
                .doc("Panel density for `windows.embedded` when the panel misreports its size; 0 "
                        + "uses what Windows reports. `CN1_DPI` on the device overrides it."));

        h.add(new Hint("windows.embedded.monitor")
                .group(HintGroup.WINDOWS)
                .type(HintType.INT)
                .def("0")
                .platform("windows")
                .doc("Which monitor `windows.embedded` covers, in Windows' enumeration order; 0, or a "
                        + "monitor that doesn't exist, is the primary. `CN1_MONITOR` on the device "
                        + "overrides it."));

        h.add(new Hint("windows.embedded.cursor")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .platform("windows")
                .doc("Whether `windows.embedded` shows the mouse cursor. Defaults to the board "
                        + "profile's choice: hidden on touch panels. `CN1_CURSOR` on the device "
                        + "overrides it."));

        h.add(new Hint("windows.xbox")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("windows")
                .doc("Native Windows port only, experimental. true/false (defaults to false). Builds a UWP app for Xbox "
                        + "Developer Mode instead of a desktop `.exe`: the app runs in the app container on a "
                        + "CoreWindow, the gamepad drives navigation, and the result is an `.msix` to install "
                        + "through the console's Device Portal. Without a signing certificate a self-signed "
                        + "development one is generated and shipped beside the package as `<main class>-dev.cer`. "
                        + "Desktop-only features (secondary windows, menus, native widgets, file dialogs, "
                        + "printing, the camera) report unsupported. Cannot be combined with `windows.msix`."));

        h.add(new Hint("windows.sdkRoot")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows")
                .doc("Native Windows port only; used when building on a *non-Windows* host (for example a "
                        + "Linux build server). Path to a Windows SDK laid out by "
                        + "https://github.com/Jake-Shadle/xwin[`xwin splat`] (a directory containing `crt/include` "
                        + "and `sdk/include/um`), used to cross-compile the `.exe` with clang-cl + lld-link instead "
                        + "of a Visual Studio environment. If unset, the `CN1_XWIN_SYSROOT` environment variable is "
                        + "used. Ignored on Windows hosts, which build through Visual Studio. The same SDK serves "
                        + "both `windows.arch` targets (its `x86_64` / `aarch64` lib subdirs)."));

        h.add(new Hint("windows.signing")
                .group(HintGroup.WINDOWS)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("windows")
                .doc("Native Windows port only. `true`/`false` (default `true`). Set `false` to force an "
                        + "unsigned build even when a certificate is available."));

        h.add(new Hint("windows.signing.digest")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .def("sha256")
                .platform("windows")
                .doc("Native Windows port only. Signature digest algorithm. Default `sha256`."));

        h.add(new Hint("windows.signing.name")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.signing.password")
                .group(HintGroup.WINDOWS)
                .type(HintType.SECRET)
                .platform("windows"));

        h.add(new Hint("windows.signing.pkcs12")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));

        h.add(new Hint("windows.signing.timestampUrl")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .def("http://timestamp.digicert.com")
                .platform("windows")
                .doc("Native Windows port only. RFC&#160;3161 timestamp server used when signing, so the "
                        + "signature stays valid after the certificate expires. Default "
                        + "`http://timestamp.digicert.com`; set empty to disable timestamping."));

        h.add(new Hint("windows.signing.url")
                .group(HintGroup.WINDOWS)
                .type(HintType.STRING)
                .platform("windows"));
    }
}
