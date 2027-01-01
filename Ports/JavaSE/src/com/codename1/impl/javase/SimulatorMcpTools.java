/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.javase;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.impl.javase.record.RecordingOptions;
import com.codename1.impl.javase.record.SimulatorRecorder;
import com.codename1.impl.javase.record.TouchOverlay;
import com.codename1.impl.javase.vkb.KeyboardController;
import com.codename1.io.JSONParser;
import com.codename1.mcp.MCPServer;
import com.codename1.ui.Display;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.geom.Rectangle;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/// The simulator's own MCP tools: the simulated keyboard, touches that go through
/// the real pointer path, rotation and screen recording. Together with the core
/// `ui_*` tools they let an agent script a feature video end to end: start a
/// recording, tap and type with visible touches and keyboard, add captions, stop.
///
/// Registered only by the JavaSE port, so none of these exist on a device.
final class SimulatorMcpTools {

    private final JavaSEPort port;

    private final AnimationWatch watch = new AnimationWatch(mainPackage(), null);

    private static String mainPackage() {
        String main = System.getProperty("MainClass", "");
        return main.substring(0, main.lastIndexOf('.') + 1);
    }

    private SimulatorMcpTools(JavaSEPort port) {
        this.port = port;
    }

    static void register(JavaSEPort port, MCPServer server) {
        final SimulatorMcpTools tools = new SimulatorMcpTools(port);
        tools.addAll(server);
        // From now on, and not only while a film is made: the tap that starts an animation comes before.
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                tools.watch.trace(true);
            }
        });
        registerVerify(port, server);
        registerCapture(server);
        SimulatorVerifier.startIfRequested(port, server);
        SimulatorStyleTools.register(server);
    }

    private static void registerVerify(final JavaSEPort port, final MCPServer server) {
        server.addTool(new Tool("sim_verify",
                "Checks the current screen in light and dark mode, portrait and landscape, and at the largest "
                        + "text size (when the app opts into larger text): unlabeled or zero-size controls, "
                        + "truncated or overflowing text, and text contrast below 3:1. Writes report.json, "
                        + "report.html and a screenshot per condition into dir, puts every setting back, and "
                        + "returns the report. Leaves the clock as it found it.",
                "{\"type\":\"object\",\"properties\":{\"dir\":{\"type\":\"string\","
                        + "\"description\":\"directory for the report\"}},\"required\":[\"dir\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        String dir = str(parse(argumentsJson), "dir");
                        if (dir == null || dir.length() == 0) {
                            throw new IllegalArgumentException("dir is required");
                        }
                        return JSONParser.toJson(new SimulatorVerifier(port, server).verify(new java.io.File(dir)));
                    }
                }));
    }

    /// The before and after of an edit made while the simulator runs, which `cn1:ui-diff`
    /// compares without building anything.
    private static void registerCapture(MCPServer server) {
        server.addTool(new Tool("sim_screen_capture",
                "Saves the current screen for a later comparison: <path>.png, its picture, and <path>.tsv, its "
                        + "components with their bounds, styles and texts. Capture before and after a CSS or GUI "
                        + "Builder edit into two directories under one name, then compare the directories with "
                        + "cn1:ui-diff (cn1.uidiff.before, cn1.uidiff.after). Does not touch the screen.",
                "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\","
                        + "\"description\":\"file to write, without an extension\"}},\"required\":[\"path\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        String path = str(parse(argumentsJson), "path");
                        if (path == null || path.length() == 0) {
                            throw new IllegalArgumentException("path is required");
                        }
                        return JSONParser.toJson(captureScreen(new java.io.File(path).getAbsoluteFile()));
                    }
                }));
    }

    private static Map<String, Object> captureScreen(java.io.File base) throws IOException {
        final String[] model = new String[1];
        final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
        final String[] title = new String[1];
        onEdt(new Runnable() {
            public void run() {
                com.codename1.ui.Form f = Display.getInstance().getCurrent();
                if (f == null || f.getWidth() < 1 || f.getHeight() < 1) {
                    return;
                }
                title[0] = f.getClass().getName();
                model[0] = FormModelWriter.write(f);
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(f.getWidth(), f.getHeight(),
                        0xff000000);
                f.paintComponent(img.getGraphics(), true);
                shot[0] = (java.awt.image.BufferedImage) img.getImage();
            }
        });
        if (model[0] == null) {
            throw new IllegalStateException("no form is showing");
        }
        java.io.File dir = base.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot create " + dir);
        }
        java.io.File png = new java.io.File(base.getPath() + ".png");
        java.io.File tsv = new java.io.File(base.getPath() + ".tsv");
        javax.imageio.ImageIO.write(shot[0], "png", png);
        java.nio.file.Files.write(tsv.toPath(), model[0].getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("form", title[0]);
        out.put("picture", png.getPath());
        out.put("model", tsv.getPath());
        return out;
    }

    private void addAll(MCPServer server) {
        server.addTool(new Tool("sim_keyboard_set",
                "Configures the simulated on-screen keyboard. mode: off (no keyboard, the desktop "
                        + "behaviour), auto (follows the skin's platform), ios or android. "
                        + "androidSoftInput: auto (decide per field like the Android port), resize "
                        + "(the app gets sizeChanged with the height above the keyboard) or pan (the "
                        + "screen shifts up). The keyboard appears when a text field starts editing.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"mode\":{\"type\":\"string\",\"enum\":[\"off\",\"auto\",\"ios\",\"android\"]},"
                        + "\"androidSoftInput\":{\"type\":\"string\",\"enum\":[\"auto\",\"resize\",\"pan\"]}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        final KeyboardController kc = port.getKeyboardController();
                        final String mode = str(a, "mode");
                        final String soft = str(a, "androidSoftInput");
                        onEdt(new Runnable() {
                            public void run() {
                                if (mode != null) {
                                    kc.setMode(KeyboardController.Mode.valueOf(upper(mode)));
                                }
                                if (soft != null) {
                                    kc.setSoftInput(KeyboardController.SoftInput.valueOf(upper(soft)));
                                }
                            }
                        });
                        // Not persisted: a scripted session must not change what the
                        // next interactive simulator starts with.
                        return keyboardState();
                    }
                }));

        server.addTool(new Tool("sim_keyboard_state",
                "Returns the simulated keyboard state: mode, platform, whether it is showing, its "
                        + "height, layout, the Android soft input decision (resize or pan) and the "
                        + "screen size the application currently sees.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) {
                        return keyboardState();
                    }
                }));

        server.addTool(new Tool("sim_keyboard_type",
                "Types text into the field being edited by tapping the simulated keyboard, one "
                        + "character at a time, so a recording shows each key press. A field must be "
                        + "editing first (tap it with sim_tap). \\n presses return.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"text\":{\"type\":\"string\"},"
                        + "\"perKeyDelayMs\":{\"type\":\"integer\",\"description\":\"Pause between keys, default 90\"}},"
                        + "\"required\":[\"text\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        String text = str(a, "text");
                        if (text == null) {
                            throw new IllegalArgumentException("text is required");
                        }
                        long delay = clamp(num(a, "perKeyDelayMs", 90), 0, 2000);
                        final KeyboardController kc = requireEditing();
                        for (int i = 0; i < text.length(); i++) {
                            final String ch = text.substring(i, i + 1);
                            onEdt(new Runnable() {
                                public void run() {
                                    kc.typeChar(ch);
                                }
                            });
                            Thread.sleep(Math.max(0, delay));
                        }
                        return keyboardState();
                    }
                }));

        server.addTool(new Tool("sim_keyboard_key",
                "Presses a special key on the simulated keyboard: return, next, done, backspace, "
                        + "shift or space. done ends editing (the iOS accessory bar's Done on number "
                        + "pads, the action key otherwise).",
                "{\"type\":\"object\",\"properties\":{\"key\":{\"type\":\"string\","
                        + "\"enum\":[\"return\",\"next\",\"done\",\"backspace\",\"shift\",\"space\"]}},"
                        + "\"required\":[\"key\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        final String key = str(parse(argumentsJson), "key");
                        final KeyboardController kc = requireEditing();
                        final boolean[] ok = new boolean[1];
                        onEdt(new Runnable() {
                            public void run() {
                                ok[0] = kc.pressNamed(key == null ? "" : key);
                            }
                        });
                        if (!ok[0]) {
                            throw new IllegalArgumentException("No such key on this layout: " + key);
                        }
                        return keyboardState();
                    }
                }));

        server.addTool(new Tool("sim_tap",
                "Taps the simulated screen through the same path as a mouse click, so touch "
                        + "indicators, tap sounds and the simulated keyboard all react (ui_activate "
                        + "does not). Give x and y in screen pixels, or nodeId from ui_snapshot / "
                        + "ui_find to tap the centre of that node. holdMs makes it a long press.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"x\":{\"type\":\"integer\"},\"y\":{\"type\":\"integer\"},"
                        + "\"nodeId\":{\"type\":\"integer\"},"
                        + "\"holdMs\":{\"type\":\"integer\",\"description\":\"Default 60\"}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        int[] p = point(a, "x", "y", "nodeId");
                        port.dispatchSimulatedPointer(MouseEvent.MOUSE_PRESSED, p[0], p[1]);
                        Thread.sleep(clamp(num(a, "holdMs", 60), 0, MAX_GESTURE_MS));
                        port.dispatchSimulatedPointer(MouseEvent.MOUSE_RELEASED, p[0], p[1]);
                        return ok("x", p[0], "y", p[1]);
                    }
                }));

        server.addTool(new Tool("sim_drag",
                "Drags (swipes) across the simulated screen through the real pointer path, from "
                        + "(x1, y1) to (x2, y2) in screen pixels over durationMs, with intermediate "
                        + "moves so scrolling has velocity and the touch trail shows.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"x1\":{\"type\":\"integer\"},\"y1\":{\"type\":\"integer\"},"
                        + "\"x2\":{\"type\":\"integer\"},\"y2\":{\"type\":\"integer\"},"
                        + "\"durationMs\":{\"type\":\"integer\",\"description\":\"Default 300\"}},"
                        + "\"required\":[\"x1\",\"y1\",\"x2\",\"y2\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        int x1 = (int) required(a, "x1");
                        int y1 = (int) required(a, "y1");
                        int x2 = (int) required(a, "x2");
                        int y2 = (int) required(a, "y2");
                        long duration = clamp(num(a, "durationMs", 300), 16, MAX_GESTURE_MS);
                        int steps = (int) Math.max(2, duration / 16);
                        port.dispatchSimulatedPointer(MouseEvent.MOUSE_PRESSED, x1, y1);
                        for (int i = 1; i <= steps; i++) {
                            Thread.sleep(duration / steps);
                            int x = x1 + (x2 - x1) * i / steps;
                            int y = y1 + (y2 - y1) * i / steps;
                            port.dispatchSimulatedPointer(MouseEvent.MOUSE_DRAGGED, x, y);
                        }
                        port.dispatchSimulatedPointer(MouseEvent.MOUSE_RELEASED, x2, y2);
                        return ok("x", x2, "y", y2);
                    }
                }));

        server.addTool(new Tool("sim_key_type",
                "Types text through hardware key events on the focused component, one key per "
                        + "character, as someone at the Mac keyboard would -- for a code editor or a "
                        + "desktop field, which the simulated on-screen keyboard does not drive. \\n is "
                        + "enter, \\t tab and \\b backspace; the component's own behaviour (auto "
                        + "indent, closing brackets, completion) applies to every key.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"text\":{\"type\":\"string\"},"
                        + "\"perKeyDelayMs\":{\"type\":\"integer\",\"description\":\"Pause between keys, default 70\"}},"
                        + "\"required\":[\"text\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        String text = str(a, "text");
                        if (text == null) {
                            throw new IllegalArgumentException("text is required");
                        }
                        long delay = clamp(num(a, "perKeyDelayMs", 70), 0, 2000);
                        for (int i = 0; i < text.length(); i++) {
                            int[] code = hardwareKey(text.substring(i, i + 1));
                            port.dispatchSimulatedKey(KeyEvent.KEY_PRESSED, code[0], (char) code[1]);
                            port.dispatchSimulatedKey(KeyEvent.KEY_RELEASED, code[0], (char) code[1]);
                            Thread.sleep(delay);
                        }
                        return ok("typed", text.length(), "released", 1);
                    }
                }));

        server.addTool(new Tool("sim_key",
                "Presses and/or releases a hardware key (the Mac keyboard, not the simulated "
                        + "one) on the focused component: space, enter, up, down, left, right, or one "
                        + "letter or digit. action is press, release or tap (default; holdMs apart). "
                        + "Runs alongside sim_drag, so a game can jump while a joystick is held.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"key\":{\"type\":\"string\"},"
                        + "\"action\":{\"type\":\"string\",\"enum\":[\"tap\",\"press\",\"release\"]},"
                        + "\"holdMs\":{\"type\":\"integer\",\"description\":\"Default 60\"}},"
                        + "\"required\":[\"key\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        Object k = a.get("key");
                        int[] code = hardwareKey(k instanceof String ? (String) k : "");
                        Object act = a.get("action");
                        String action = act instanceof String ? (String) act : "tap";
                        char ch = (char) code[1];
                        if (!"release".equals(action)) {
                            port.dispatchSimulatedKey(KeyEvent.KEY_PRESSED, code[0], ch);
                        }
                        if ("tap".equals(action)) {
                            Thread.sleep(clamp(num(a, "holdMs", 60), 0, MAX_GESTURE_MS));
                        }
                        if (!"press".equals(action)) {
                            port.dispatchSimulatedKey(KeyEvent.KEY_RELEASED, code[0], ch);
                        }
                        return ok("keyCode", code[0], "released", "press".equals(action) ? 0 : 1);
                    }
                }));

        server.addTool(new Tool("sim_rotate",
                "Rotates the simulated device to portrait or landscape, as the Rotate menu does.",
                "{\"type\":\"object\",\"properties\":{\"orientation\":{\"type\":\"string\","
                        + "\"enum\":[\"portrait\",\"landscape\"]}},\"required\":[\"orientation\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        String o = str(parse(argumentsJson), "orientation");
                        port.rotateSimulator(!"landscape".equals(o));
                        return ok("portrait", port.isSimulatorPortrait() ? 1 : 0, "width",
                                Display.getInstance().getDisplayWidth());
                    }
                }));

        server.addTool(new Tool("sim_fold",
                "Folds a foldable skin (one whose skin.properties says foldable=true) to a posture "
                        + "- flat, half or closed - or to a hinge angle in degrees (0 closed, 180 flat). "
                        + "The device is drawn folding in 3D and the app receives the posture events "
                        + "as the hinge crosses each threshold; closed moves the app to the cover "
                        + "display. animateMs: transition length (default the simulator's, 0 = at once).",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"posture\":{\"type\":\"string\",\"enum\":[\"flat\",\"half\",\"closed\"]},"
                        + "\"angle\":{\"type\":\"integer\"},\"animateMs\":{\"type\":\"integer\"}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        Object p = a.get("posture");
                        int angle = a.get("angle") instanceof Number ? ((Number) a.get("angle")).intValue() : -1;
                        if (!(p instanceof String) && angle < 0) {
                            throw new IllegalArgumentException("Give a posture or an angle");
                        }
                        long ms = a.get("animateMs") instanceof Number ? ((Number) a.get("animateMs")).longValue() : -1;
                        port.setFoldStateAndWait(p instanceof String ? (String) p : null, angle, ms);
                        FoldableSkin f = port.getFoldableSkin();
                        return ok("targetAngle", port.getFoldController().getTargetAngle(),
                                "postures", f.getPostures().size());
                    }
                }));

        server.addTool(new Tool("sim_touch_indicators",
                "Configures how touches are drawn. style: none, dot or ripple. live: also draw them "
                        + "in the simulator window (recordings always get them unless style is none). "
                        + "color: #RRGGBB or #AARRGGBB. radius in screen pixels. trail: draw drag trails.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"style\":{\"type\":\"string\",\"enum\":[\"none\",\"dot\",\"ripple\"]},"
                        + "\"live\":{\"type\":\"boolean\"},\"color\":{\"type\":\"string\"},"
                        + "\"radius\":{\"type\":\"integer\"},\"trail\":{\"type\":\"boolean\"}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        RecordingOptions o = new RecordingOptions();
                        TouchOverlay t = port.getTouchOverlay();
                        Map<String, Object> mapped = new LinkedHashMap<String, Object>();
                        if (a.get("style") != null) {
                            mapped.put("touches", a.get("style"));
                        }
                        if (a.get("color") != null) {
                            mapped.put("touchColor", a.get("color"));
                        }
                        o.apply(mapped);
                        if (a.get("style") != null) {
                            t.setStyle(o.getTouches());
                        }
                        if (a.get("color") != null) {
                            t.setColor(o.getTouchColor());
                        }
                        if (a.get("radius") instanceof Number) {
                            t.setRadius(((Number) a.get("radius")).intValue());
                        }
                        if (a.get("trail") != null) {
                            t.setShowTrail(RecordingOptions.bool(a.get("trail")));
                        }
                        if (a.get("live") != null) {
                            t.setLiveVisible(RecordingOptions.bool(a.get("live")));
                        }
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("style", t.getStyle().name());
                        out.put("live", Boolean.valueOf(t.isLiveVisible()));
                        out.put("radius", Integer.valueOf(t.getRadius()));
                        out.put("trail", Boolean.valueOf(t.isShowTrail()));
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_menu",
                "Drives the window's real desktop menu bar (desktop mode with native menus). path "
                        + "is item texts separated by /, e.g. Insert/Models/Coin: each menu opens "
                        + "visibly for holdMs (default 700) so a recording shows the dropdown and "
                        + "submenu, then the leaf is clicked; activate=false leaves it open. "
                        + "close=true closes any open menu. Use sim_menu_list to discover paths.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"path\":{\"type\":\"string\"},"
                        + "\"holdMs\":{\"type\":\"integer\",\"description\":\"Per level, default 700\"},"
                        + "\"activate\":{\"type\":\"boolean\",\"description\":\"Default true\"},"
                        + "\"close\":{\"type\":\"boolean\"}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        if (flag(a, "close", false)) {
                            onAwt(new Runnable() {
                                public void run() {
                                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
                                }
                            });
                            return "{\"closed\":true}";
                        }
                        final String path = str(a, "path");
                        final long hold = clamp(num(a, "holdMs", 700), 0, MAX_GESTURE_MS);
                        final boolean activate = flag(a, "activate", true);
                        final javax.swing.JMenuBar[] bar = new javax.swing.JMenuBar[1];
                        final java.util.List<javax.swing.JMenuItem>[] items = new java.util.List[1];
                        onAwt(new Runnable() {
                            public void run() {
                                bar[0] = SimulatorMenus.menuBar(port.getSimulatorFrameForMenus());
                                items[0] = SimulatorMenus.resolve(bar[0], SimulatorMenus.splitPath(path));
                            }
                        });
                        final int n = items[0].size();
                        final boolean leafIsMenu = items[0].get(n - 1) instanceof javax.swing.JMenu;
                        int menus = leafIsMenu ? n : n - 1;
                        for (int d = 1; d <= menus; d++) {
                            final int depth = d;
                            onAwt(new Runnable() {
                                public void run() {
                                    javax.swing.MenuSelectionManager.defaultManager().setSelectedPath(
                                            SimulatorMenus.selectionPath(bar[0], items[0], depth, false));
                                }
                            });
                            Thread.sleep(hold);
                        }
                        if (!leafIsMenu) {
                            onAwt(new Runnable() {
                                public void run() {
                                    javax.swing.MenuSelectionManager.defaultManager().setSelectedPath(
                                            SimulatorMenus.selectionPath(bar[0], items[0], n - 1, true));
                                }
                            });
                            Thread.sleep(Math.min(hold, 400));
                        }
                        boolean clicked = false;
                        if (activate && !leafIsMenu) {
                            final javax.swing.JMenuItem leaf = items[0].get(n - 1);
                            if (!leaf.isEnabled()) {
                                throw new IllegalStateException("\"" + leaf.getText() + "\" is disabled");
                            }
                            onAwt(new Runnable() {
                                public void run() {
                                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
                                    leaf.doClick(0);
                                }
                            });
                            clicked = true;
                        }
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("path", path);
                        out.put("activated", Boolean.valueOf(clicked));
                        out.put("open", Boolean.valueOf(!clicked));
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_menu_list",
                "Returns the window's desktop menu bar as a tree of {text, enabled, children}, "
                        + "the paths sim_menu accepts.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        final Object[] tree = new Object[1];
                        onAwt(new Runnable() {
                            public void run() {
                                tree[0] = SimulatorMenus.tree(SimulatorMenus.menuBar(port.getSimulatorFrameForMenus()));
                            }
                        });
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("menus", tree[0]);
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_record_start",
                "Starts recording the simulator screen to a video. format: mp4 (default), mov, webm "
                        + "or gif. frame: screen (the device screen only) or skin (inside the device "
                        + "frame). fps (default 30), scale (default 1). touches: none, dot or ripple "
                        + "(default ripple), touchTrail, touchColor, touchRadius. tapSound: mix a "
                        + "click into the audio track at every tap. audio: app (default; what the "
                        + "application plays - sound effects, game sounds, music), microphone, "
                        + "app_and_microphone (for narration) or none. maxSeconds stops a "
                        + "forgotten recording (default 600). path defaults to "
                        + "~/CodenameOneRecordings. Needs ffmpeg; without it PNG frames are written. "
                        + "script: timed steps played during the recording, "
                        + "[{at: ms, posture: flat|half|closed | angle: degrees, animateMs | "
                        + "orientation: portrait|landscape}] (postures and angles need a foldable skin). "
                        + "A skin recording is staged: the device keeps one size on a 16:9 backdrop "
                        + "through folds, the cover display and rotations.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"path\":{\"type\":\"string\"},"
                        + "\"format\":{\"type\":\"string\",\"enum\":[\"mp4\",\"mov\",\"webm\",\"gif\"]},"
                        + "\"frame\":{\"type\":\"string\",\"enum\":[\"screen\",\"skin\"]},"
                        + "\"fps\":{\"type\":\"integer\"},\"scale\":{\"type\":\"number\"},"
                        + "\"touches\":{\"type\":\"string\",\"enum\":[\"none\",\"dot\",\"ripple\"]},"
                        + "\"touchTrail\":{\"type\":\"boolean\"},\"touchColor\":{\"type\":\"string\"},"
                        + "\"touchRadius\":{\"type\":\"integer\"},\"tapSound\":{\"type\":\"boolean\"},"
                        + "\"audio\":{\"type\":\"string\",\"enum\":[\"app\",\"microphone\",\"app_and_microphone\",\"none\"]},"
                        + "\"maxSeconds\":{\"type\":\"integer\"},"
                        + "\"script\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{"
                        + "\"at\":{\"type\":\"integer\"},\"posture\":{\"type\":\"string\"},"
                        + "\"angle\":{\"type\":\"integer\"},\"animateMs\":{\"type\":\"integer\"},"
                        + "\"orientation\":{\"type\":\"string\",\"enum\":[\"portrait\",\"landscape\"]}}}}}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        RecordingOptions o = new RecordingOptions();
                        o.apply(parse(argumentsJson));
                        TouchOverlay t = port.getTouchOverlay();
                        t.setStyle(o.getTouches());
                        t.setShowTrail(o.isTouchTrail());
                        t.setColor(o.getTouchColor());
                        t.setRadius(o.getTouchRadius());
                        Map<String, Object> args = parse(argumentsJson);
                        FoldScript script = null;
                        if (args.get("script") != null) {
                            script = FoldScript.parse(args.get("script"));
                            if (port.getFoldableSkin() == null && script.foldsTheDevice()) {
                                throw new IllegalArgumentException("fold steps need a foldable skin");
                            }
                        }
                        if (script != null) {
                            // A scripted clip renders every frame for its moment.
                            o.setLockstep(true);
                        }
                        SimulatorRecorder rec = port.getSimulatorRecorder();
                        // Recordings paint the real menu bar; on macOS that needs it in the window.
                        port.setRecordingMenusInWindow(true);
                        rec.start(o);
                        startFoldScript(script);
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("recording", Boolean.TRUE);
                        out.put("path", rec.getOutput().getAbsolutePath());
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_record_stop",
                "Stops the recording and finishes the file. Returns its path, duration, frame "
                        + "count, size, whether it has audio, and a note when something was degraded "
                        + "(no ffmpeg, no microphone).",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws IOException {
                        port.setRecordingMenusInWindow(false);
                        SimulatorRecorder rec = port.getSimulatorRecorder();
                        SimulatorRecorder.Result r;
                        boolean auto = false;
                        if (rec.isRecording()) {
                            // The script keeps playing while a lockstep video
                            // catches up; it is cancelled only after that.
                            try {
                                r = rec.stopAtWallClock();
                            } finally {
                                startFoldScript(null);
                            }
                        } else if (rec.getLastError() != null) {
                            // It already ended on its own, with an error.
                            throw rec.getLastError();
                        } else if (rec.getLastResult() != null) {
                            // It already stopped at maxSeconds; report that file.
                            r = rec.getLastResult();
                            auto = true;
                        } else {
                            throw new IllegalStateException("Not recording");
                        }
                        startFoldScript(null);
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        if (auto) {
                            out.put("autoStopped", Boolean.TRUE);
                        }
                        out.put("path", r.file.getAbsolutePath());
                        out.put("durationMs", Long.valueOf(r.durationMs));
                        out.put("frames", Integer.valueOf(r.frames));
                        out.put("width", Integer.valueOf(r.width));
                        out.put("height", Integer.valueOf(r.height));
                        out.put("audio", Boolean.valueOf(r.audio));
                        if (r.note != null) {
                            out.put("note", r.note);
                        }
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_record_status",
                "Returns whether a recording is running, its path, elapsed time and frame count.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) {
                        SimulatorRecorder rec = port.getSimulatorRecorder();
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("recording", Boolean.valueOf(rec.isRecording()));
                        if (rec.getOutput() != null) {
                            out.put("path", rec.getOutput().getAbsolutePath());
                        }
                        out.put("elapsedMs", Long.valueOf(rec.elapsed()));
                        out.put("frames", Integer.valueOf(rec.getFrameCount()));
                        if (!rec.isRecording()) {
                            // A recording that ended by itself (time limit or a
                            // failure) is reported here so it is never lost.
                            if (rec.getLastResult() != null) {
                                out.put("lastFile", rec.getLastResult().file.getAbsolutePath());
                                if (rec.getLastResult().note != null) {
                                    out.put("note", rec.getLastResult().note);
                                }
                            }
                            if (rec.getLastError() != null) {
                                out.put("error", String.valueOf(rec.getLastError().getMessage()));
                            }
                        }
                        return JSONParser.toJson(out);
                    }
                }));

        server.addTool(new Tool("sim_record_caption",
                "Shows a caption over the bottom of the recording from now for durationMs "
                        + "(default 2500). Only the video shows it, not the simulator window.",
                "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"},"
                        + "\"durationMs\":{\"type\":\"integer\"}},\"required\":[\"text\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        String text = str(a, "text");
                        if (text == null) {
                            throw new IllegalArgumentException("text is required");
                        }
                        port.getSimulatorRecorder().caption(text, num(a, "durationMs", 2500));
                        return ok("shown", 1, "durationMs", (int) num(a, "durationMs", 2500));
                    }
                }));

        server.addTool(new Tool("sim_record_film",
                "Films an animation deterministically as one contact-sheet PNG: steps the frozen clock "
                        + "(ui_clock_freeze first) by everyMs over overMs and captures the screen at each step, "
                        + "transition frames included. Call it right after the tap that starts the animation. "
                        + "The result lists under problems what is broken: a layout in the middle of the animation or "
                        + "before it, or a jump at its end, with the line of code.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"path\":{\"type\":\"string\",\"description\":\"PNG file to write\"},"
                        + "\"overMs\":{\"type\":\"integer\",\"description\":\"animation time to film, default 600\"},"
                        + "\"everyMs\":{\"type\":\"integer\",\"description\":\"time between frames, default 50, at least 16\"},"
                        + "\"scale\":{\"type\":\"number\",\"description\":\"frame scale, default 0.5\"}"
                        + "},\"required\":[\"path\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = parse(argumentsJson);
                        String path = str(a, "path");
                        if (path == null || path.length() == 0) {
                            throw new IllegalArgumentException("path is required");
                        }
                        long overMs = clamp(num(a, "overMs", 600), 0, MAX_GESTURE_MS);
                        long everyMs = clamp(num(a, "everyMs", 50), 16, MAX_GESTURE_MS);
                        Object sc = a.get("scale");
                        double scale = sc instanceof Number ? ((Number) sc).doubleValue() : 0.5;
                        java.io.File out = new java.io.File(path);
                        java.util.List<Object> problems = new java.util.ArrayList<Object>();
                        int frames = filmFrames(out, overMs, everyMs, Math.max(0.1, Math.min(1.0, scale)), problems);
                        Map<String, Object> result = new LinkedHashMap<String, Object>();
                        result.put("path", out.getAbsolutePath());
                        result.put("frames", Integer.valueOf(frames));
                        result.put("everyMs", Long.valueOf(everyMs));
                        result.put("problems", problems);
                        if (watch.getFailure() != null) {
                            result.put("note", "The animation could not be checked for problems: " + watch.getFailure());
                        }
                        return JSONParser.toJson(result);
                    }
                }));

        server.addTool(new Tool("sim_wait",
                "Waits, so a scripted recording can pace itself (an animation finishing, a pause "
                        + "for the viewer). At most 30000 ms.",
                "{\"type\":\"object\",\"properties\":{\"ms\":{\"type\":\"integer\"}},\"required\":[\"ms\"]}",
                new ToolHandler() {
                    public String invoke(String argumentsJson) throws Exception {
                        long ms = Math.min(30000, Math.max(0, num(parse(argumentsJson), "ms", 0)));
                        Thread.sleep(ms);
                        return ok("waitedMs", (int) ms, "", 0);
                    }
                }));
    }

    private KeyboardController requireEditing() {
        KeyboardController kc = port.getKeyboardController();
        if (!kc.isEnabled()) {
            throw new IllegalStateException("The simulated keyboard is off; call sim_keyboard_set first");
        }
        if (!kc.isShowing()) {
            throw new IllegalStateException("No field is being edited; tap a text field with sim_tap first");
        }
        return kc;
    }

    private String keyboardState() {
        final KeyboardController kc = port.getKeyboardController();
        final Map<String, Object> out = new LinkedHashMap<String, Object>();
        onEdt(new Runnable() {
            public void run() {
                out.put("mode", kc.getMode().name());
                out.put("platform", kc.platform().name());
                out.put("showing", Boolean.valueOf(kc.isShowing()));
                out.put("height", Integer.valueOf(kc.getHeight()));
                out.put("layout", kc.getKeyboard().getLayout().name());
                out.put("androidSoftInput", kc.getSoftInput().name());
                if (kc.isShowing() && kc.platform() == com.codename1.impl.javase.vkb.SimulatedKeyboard.Platform.ANDROID) {
                    out.put("androidDecision", kc.isResizeMode() ? "RESIZE" : "PAN");
                    out.put("panOffset", Integer.valueOf(kc.getPanOffset()));
                }
                out.put("invisibleAreaUnderVKB", Integer.valueOf(Display.getInstance().getInvisibleAreaUnderVKB()));
                out.put("displayWidth", Integer.valueOf(Display.getInstance().getDisplayWidth()));
                out.put("displayHeight", Integer.valueOf(Display.getInstance().getDisplayHeight()));
            }
        });
        return JSONParser.toJson(out);
    }

    /// A tap point in screen pixels from x/y or from the centre of a node. Node
    /// bounds are in application coordinates, which the pan shift moves on screen.
    /// {AWT key code, key char} for a sim_key name.
    static int[] hardwareKey(String name) {
        if ("space".equals(name)) {
            return new int[]{KeyEvent.VK_SPACE, ' '};
        }
        if ("enter".equals(name) || "return".equals(name)) {
            return new int[]{KeyEvent.VK_ENTER, '\n'};
        }
        if ("up".equals(name)) {
            return new int[]{KeyEvent.VK_UP, KeyEvent.CHAR_UNDEFINED};
        }
        if ("down".equals(name)) {
            return new int[]{KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED};
        }
        if ("left".equals(name)) {
            return new int[]{KeyEvent.VK_LEFT, KeyEvent.CHAR_UNDEFINED};
        }
        if ("right".equals(name)) {
            return new int[]{KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED};
        }
        if (name.length() == 1) {
            char c = name.charAt(0);
            if (c >= 'a' && c <= 'z') {
                return new int[]{KeyEvent.VK_A + (c - 'a'), c};
            }
            if (c >= 'A' && c <= 'Z') {
                return new int[]{KeyEvent.VK_A + (c - 'A'), c};
            }
            if (c >= '0' && c <= '9') {
                return new int[]{KeyEvent.VK_0 + (c - '0'), c};
            }
            if (c == '\n') {
                return new int[]{KeyEvent.VK_ENTER, '\n'};
            }
            if (c == '\t') {
                return new int[]{KeyEvent.VK_TAB, '\t'};
            }
            if (c == '\b') {
                return new int[]{KeyEvent.VK_BACK_SPACE, '\b'};
            }
            if (c == ' ') {
                return new int[]{KeyEvent.VK_SPACE, ' '};
            }
            if (c > ' ' && c < 127) {
                // Punctuation: the key code AWT gives the character, which is
                // never one of the arrow or fire codes the cases above map.
                return new int[]{KeyEvent.getExtendedKeyCodeForChar(c), c};
            }
        }
        if ("backspace".equals(name)) {
            return new int[]{KeyEvent.VK_BACK_SPACE, '\b'};
        }
        if ("tab".equals(name)) {
            return new int[]{KeyEvent.VK_TAB, '\t'};
        }
        if ("escape".equals(name)) {
            return new int[]{KeyEvent.VK_ESCAPE, (char) 27};
        }
        throw new IllegalArgumentException("Unknown key: " + name
                + " (space, enter, up, down, left, right, backspace, tab, escape, or one printable character)");
    }

    private int[] point(Map<String, Object> a, String xKey, String yKey, String nodeKey) {
        if (a.get(nodeKey) instanceof Number) {
            final long id = ((Number) a.get(nodeKey)).longValue();
            final Rectangle[] bounds = new Rectangle[1];
            onEdt(new Runnable() {
                public void run() {
                    TopLevelContainer top = Display.getInstance().getCurrentTopLevel();
                    AccessibilityTreeSnapshot snap = AccessibilityManager.getInstance().getSnapshot(top);
                    AccessibilityNodeSnapshot node = snap == null ? null : snap.getNode(id);
                    if (node != null) {
                        bounds[0] = node.getBounds();
                    }
                }
            });
            if (bounds[0] == null) {
                throw new IllegalArgumentException("No node " + id + " on the current screen");
            }
            Rectangle b = bounds[0];
            return new int[]{b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2 - port.simulatorPanOffset()};
        }
        if (!(a.get(xKey) instanceof Number) || !(a.get(yKey) instanceof Number)) {
            throw new IllegalArgumentException("Give x and y, or nodeId");
        }
        return new int[]{((Number) a.get(xKey)).intValue(), ((Number) a.get(yKey)).intValue()};
    }

    private static boolean flag(Map<String, Object> a, String key, boolean def) {
        Object v = a.get(key);
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        if (v instanceof String) {
            return "true".equalsIgnoreCase((String) v);
        }
        return def;
    }

    /// Runs on the AWT event thread and waits, rethrowing what it threw.
    private static void onAwt(final Runnable r) throws Exception {
        if (java.awt.EventQueue.isDispatchThread()) {
            r.run();
            return;
        }
        try {
            java.awt.EventQueue.invokeAndWait(r);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof Exception) {
                throw (Exception) t;
            }
            throw e;
        }
    }

    static void onEdt(final Runnable r) {
        Display d = Display.getInstance();
        if (d.isEdt()) {
            r.run();
            return;
        }
        if (com.codename1.ui.animations.AnimationTime.isOverridden()) {
            onEdtWhileFrozen(d, r);
            return;
        }
        final RuntimeException[] err = new RuntimeException[1];
        d.callSeriallyAndWait(new Runnable() {
            public void run() {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    err[0] = e;
                }
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
    }

    /// A form transition holds back every serial call, and on a frozen clock it never
    /// ends, so an unbounded wait would hang the tool for good. Bounded instead: a call
    /// the EDT has not started within the limit is withdrawn (it never runs late) and the
    /// agent is told to settle. Mirrors `McpUiTools.runOnEdtWhileFrozen`.
    private static void onEdtWhileFrozen(Display d, final Runnable r) {
        final java.util.concurrent.atomic.AtomicInteger state = new java.util.concurrent.atomic.AtomicInteger(0);
        final RuntimeException[] err = new RuntimeException[1];
        final Object gate = new Object();
        d.callSerially(new Runnable() {
            public void run() {
                if (!state.compareAndSet(0, 1)) {
                    return;
                }
                try {
                    r.run();
                } catch (RuntimeException e) {
                    err[0] = e;
                } finally {
                    synchronized (gate) {
                        state.set(3);
                        gate.notifyAll();
                    }
                }
            }
        });
        long deadline = System.currentTimeMillis() + FROZEN_EDT_WAIT_MS;
        synchronized (gate) {
            while (state.get() != 3) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0 && state.compareAndSet(0, 2)) {
                    throw new IllegalStateException("A form transition is running and the clock is frozen, "
                            + "so the simulator cannot act until it finishes. Call ui_clock_settle "
                            + "(or ui_clock_advance), then try again.");
                }
                try {
                    gate.wait(left > 0 ? left : 50);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    if (state.compareAndSet(0, 2)) {
                        throw new IllegalStateException("Interrupted", ex);
                    }
                }
            }
        }
        if (err[0] != null) {
            throw err[0];
        }
    }

    private static final long FROZEN_EDT_WAIT_MS = 1500;

    /// The fold script of the running recording, cancelled when it stops.
    private FoldScript foldScript;

    private synchronized void startFoldScript(FoldScript script) {
        if (foldScript != null) {
            foldScript.cancel();
        }
        foldScript = script;
        if (script != null) {
            script.start(new FoldScript.Target() {
                public void fold(String posture, int angle, long animateMs) {
                    port.setFoldStateAndWait(posture, angle, animateMs);
                }

                public void rotate(boolean portrait) {
                    port.rotateSimulator(portrait);
                }
            });
        }
    }

    /// Steps the frozen animation clock and captures the presented simulator frame at
    /// each step into a grid. The presented frame, not a repaint of the current form,
    /// so a form transition is filmed as it is shown. Runs on the server's thread.
    private int filmFrames(java.io.File out, long overMs, long everyMs, double scale, java.util.List<Object> problems)
            throws IOException {
        if (!com.codename1.ui.animations.AnimationTime.isOverridden()) {
            throw new IllegalStateException("The clock is not frozen; call ui_clock_freeze first");
        }
        // A sheet of more frames than this is unreadable anyway; the step widens to fit.
        if (overMs / everyMs + 1 > MAX_FILM_FRAMES) {
            everyMs = (overMs + MAX_FILM_FRAMES - 2) / (MAX_FILM_FRAMES - 1);
        }
        long start = com.codename1.ui.animations.AnimationTime.now();
        java.util.List<java.awt.image.BufferedImage> shots = new java.util.ArrayList<java.awt.image.BufferedImage>();
        lookForProblems();
        for (long t = 0; t <= overMs; t += everyMs) {
            long target = start + t;
            while (com.codename1.ui.animations.AnimationTime.now() < target) {
                com.codename1.ui.animations.AnimationTime.setTime(
                        Math.min(target, com.codename1.ui.animations.AnimationTime.now() + 16));
                paintOneFrame();
                lookForProblems();
            }
            paintOneFrame();
            java.awt.image.BufferedImage shot = port.captureSimulatorFrame(RecordingOptions.Frame.SCREEN);
            if (shot != null) {
                // Scaled as it is taken, so only the small copy of each frame is held.
                shots.add(scaled(shot, scale));
            }
        }
        problemsSince(start, problems);
        if (shots.isEmpty()) {
            throw new IllegalStateException("No screen to capture");
        }
        int fw = shots.get(0).getWidth();
        int fh = shots.get(0).getHeight();
        int cols = (int) Math.ceil(Math.sqrt(shots.size()));
        int rows = (shots.size() + cols - 1) / cols;
        int gap = 4;
        java.awt.image.BufferedImage sheet = new java.awt.image.BufferedImage(cols * (fw + gap) + gap,
                rows * (fh + gap) + gap, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = sheet.createGraphics();
        try {
            g.setColor(java.awt.Color.DARK_GRAY);
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            for (int i = 0; i < shots.size(); i++) {
                g.drawImage(shots.get(i), gap + (i % cols) * (fw + gap), gap + (i / cols) * (fh + gap), fw, fh, null);
            }
        } finally {
            g.dispose();
        }
        java.io.File parent = out.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        if (!javax.imageio.ImageIO.write(sheet, "png", out)) {
            throw new IOException("No PNG writer");
        }
        return shots.size();
    }

    private static final int MAX_FILM_FRAMES = 64;

    private static java.awt.image.BufferedImage scaled(java.awt.image.BufferedImage src, double scale) {
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private void lookForProblems() {
        onEdtIfFree(new Runnable() {
            public void run() {
                watch.look(Display.getInstance().getCurrent(), new java.util.ArrayList<Object>());
            }
        });
    }

    /// Adds what was found wrong since `start`, and forgets it. It is read from here: a form transition that is
    /// still under way would keep the EDT from telling.
    private void problemsSince(final long start, final java.util.List<Object> out) {
        for (AnimationWatch.Problem p : watch.getProblems(start)) {
            Map<String, Object> one = new LinkedHashMap<String, Object>();
            one.put("kind", p.kind);
            one.put("ms", Long.valueOf(p.at - start));
            one.put("component", p.component);
            one.put("what", p.what);
            if (p.line != null) {
                one.put("at", p.line.toString());
            }
            out.add(one);
        }
        onEdtIfFree(new Runnable() {
            public void run() {
                watch.begin(Display.getInstance().getCurrent());
            }
        });
    }

    /// Runs `r` on the EDT, or not at all while a form transition lets nothing through: no component is
    /// laid out or animated then.
    private static void onEdtIfFree(final Runnable r) {
        if (Display.getInstance().getRunningTransition() != null) {
            // Waiting to find that out would cost a fifth of a second for every step of the clock.
            return;
        }
        final java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                if (turn.compareAndSet(0, 1)) {
                    try {
                        r.run();
                    } finally {
                        ran.countDown();
                    }
                }
            }
        });
        try {
            if (ran.await(200, java.util.concurrent.TimeUnit.MILLISECONDS) || turn.compareAndSet(0, 2)) {
                return;
            }
            ran.await(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /// Two EDT round trips, so one whole loop (paint included) runs between them. A form
    /// transition is painted by a loop that runs no serial calls, so a call not picked up
    /// within 25 ms is waiting behind one, and that loop has repainted meanwhile.
    private static void paintOneFrame() {
        for (int i = 0; i < 2; i++) {
            final boolean[] ran = new boolean[1];
            final Object gate = new Object();
            Display.getInstance().callSerially(new Runnable() {
                public void run() {
                    synchronized (gate) {
                        ran[0] = true;
                        gate.notifyAll();
                    }
                }
            });
            synchronized (gate) {
                long deadline = System.currentTimeMillis() + 25;
                while (!ran[0]) {
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) {
                        return;
                    }
                    try {
                        gate.wait(left);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    private static Map<String, Object> parse(String json) throws IOException {
        if (json == null || json.trim().length() == 0) {
            return new LinkedHashMap<String, Object>();
        }
        Map<String, Object> m = JSONParser.parseJSON(json);
        return m == null ? new LinkedHashMap<String, Object>() : m;
    }

    private static String str(Map<String, Object> a, String key) {
        Object v = a.get(key);
        return v == null ? null : v.toString();
    }

    /// Upper bound for one tap or drag, so a typo cannot hold the MCP worker for hours.
    private static final long MAX_GESTURE_MS = 30000;

    private static long clamp(long v, long min, long max) {
        return Math.max(min, Math.min(max, v));
    }

    private static long required(Map<String, Object> a, String key) {
        Object v = a.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        throw new IllegalArgumentException("Missing number: " + key);
    }

    private static long num(Map<String, Object> a, String key, long def) {
        Object v = a.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        return def;
    }

    /// ASCII upper-casing for enum names; locale independent on purpose.
    private static String upper(String s) {
        char[] c = s.trim().toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'a' && c[i] <= 'z') {
                c[i] = (char) (c[i] - ('a' - 'A'));
            }
        }
        return new String(c);
    }

    private static String ok(String k1, int v1, String k2, int v2) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("ok", Boolean.TRUE);
        out.put(k1, Integer.valueOf(v1));
        if (k2.length() > 0) {
            out.put(k2, Integer.valueOf(v2));
        }
        return JSONParser.toJson(out);
    }
}
