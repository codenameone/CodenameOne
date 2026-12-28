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
package com.codename1.appadvisor;

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.mcp.MCP;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.JPanel;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Drives the window over a made-up application the way a person does -- by its buttons -- and
/// checks what reaches the project's files. Every view is also written to `target/guide-screens`,
/// the source of the pictures committed for the developer guide.
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AppAdvisorTest {
    private static final int W = 1920;
    private static final int H = 1240;
    private static AppAdvisor app;
    private static Path root;
    private static int requestId;

    @BeforeAll
    static void start() throws Exception {
        root = Files.createTempDirectory("app-advisor");
        File classes = root.resolve("common/target/classes").toFile();
        Files.createDirectories(classes.toPath());
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.acme.trails.TrailMap", "package com.acme.trails;\n\n"
                + "import com.codename1.location.LocationManager;\n\n"
                + "/// Follows the walk on the map.\npublic class TrailMap {\n"
                + "    void follow() {\n        LocationManager.getLocationManager().getCurrentLocationSync();\n    }\n}\n");
        sources.put("com.acme.trails.TrailPhoto", "package com.acme.trails;\n\n"
                + "import com.codename1.capture.Capture;\nimport com.codename1.contacts.ContactsManager;\n\n"
                + "/// Adds a photo to a trail, and shares it.\npublic class TrailPhoto {\n"
                + "    String take() {\n        return Capture.capturePhoto();\n    }\n\n"
                + "    Object friends() {\n        return ContactsManager.getAllContacts();\n    }\n}\n");
        sources.put("com.acme.trails.Membership", "package com.acme.trails;\n\n"
                + "import com.codename1.payment.Purchase;\n\n"
                + "/// Trail maps for members.\npublic class Membership {\n"
                + "    String terms = \"The membership auto-renews every year. Privacy policy and terms\";\n\n"
                + "    void join() {\n        Purchase.getInAppPurchase().subscribe(\"trails.yearly\");\n    }\n\n"
                + "    void restore() {\n        Purchase.getInAppPurchase().restore();\n    }\n}\n");
        for (Map.Entry<String, String> s : sources.entrySet()) {
            write("common/src/main/java/" + s.getKey().replace('.', '/') + ".java", s.getValue());
        }
        File core = new File(com.codename1.ui.Form.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        com.codename1.maven.annotations.JavaSourceCompiler.compile(sources, classes, Collections.singletonList(core));
        write("common/codenameone_settings.properties", "codename1.displayName=Trails\n"
                + "codename1.packageName=com.acme.trails\ncodename1.mainName=Trails\ncodename1.version=2.4\n"
                + "codename1.arg.ios.locationUsageDescription=Shows where you are on the trail\n"
                + "codename1.arg.android.targetSDKVersion=34\n"
                + "codename1.arg.android.disableR8=true\n"
                + "codename1.arg.ios.statusbarHidden=true\n"
                + "codename1.arg.ios.appUsesNonExemptEncryption=false\n"
                + "codename1.arg.android.permision.CAMERA=true\n");
        write("common/cn1-metadata/apple/age_rating.properties", "sharedLocation=false\ndatingAndRelationships=false\n");
        javax.imageio.ImageIO.write(new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB), "png",
                root.resolve("common/icon.png").toFile());

        List<String> args = new ArrayList<String>(Arrays.asList("--project", root.toString()));
        AppAdvisor.setService(new LocalAdvisorService("Trails", args));
        System.setProperty("codename1.arg.desktop.themeMode", "native");
        JavaSEPort.setNativeTheme("/NativeTheme.res");
        if (!Display.isInitialized()) {
            // The size of the screen, which a dialog's place comes from.
            JPanel screen = new JPanel();
            screen.setSize(W, H);
            Display.init(screen);
        }
        onEdt(() -> {
            // A dialog inside the form: nothing here may put a window on somebody's screen.
            Dialog.setDefaultNativeWindowMode(false);
            app = new AppAdvisor();
            app.init(null);
            app.start();
        });
        await("the first review", () -> app.getReport() != null || app.getFailure() != null);
        assertNotNull(app.getReport(), app.getFailure());
    }

    private static void write(String path, String text) throws IOException {
        Path p = root.resolve(path);
        Files.createDirectories(p.getParent());
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(root.resolve(path)), StandardCharsets.UTF_8);
    }

    @Test
    @Order(1)
    void everyViewShowsItsPartOfTheReport() throws Exception {
        show("overview", "");
        assertTrue(texts().contains("Trails"), texts().toString());
        shot("overview");
        show("permissions", "");
        assertTrue(texts().contains("android.permission.READ_CONTACTS"), texts().toString());
        assertTrue(hasText("TrailPhoto.java:"), "a permission names the line that needs it: " + texts());
        shot("permissions");
        show("hints", "");
        assertTrue(texts().contains("android.disableR8"), texts().toString());
        shot("hints");
        show("rules", "");
        assertEquals(Data.maps(app.getReport(), "checks").size(), count("AdvisorTitle"), "every rule has its row");
        shot("rules");
        show("manual", "");
        assertTrue(count("StudioRow") > 5);
        shot("manual");
    }

    @Test
    @Order(2)
    void aFilterShowsOnlyWhatItNames() {
        show("rules", "");
        int all = count("AdvisorTitle");
        press("Blocker");
        int blockers = Data.i(Data.map(app.getReport(), "counts"), "BLOCKER", 0);
        assertTrue(blockers > 0 && blockers < all);
        assertEquals(blockers, count("AdvisorTitle"));
        show("permissions", "LINUX");
        assertTrue(texts().contains("The application asks for nothing here."), texts().toString());
        show("permissions", "IOS");
        assertFalse(texts().contains("android.permission.READ_CONTACTS"));
    }

    @Test
    @Order(3)
    void aReadyFixTurnsItsMarkGreen() throws Exception {
        String before = read("common/codenameone_settings.properties");
        show("rules", "PLAY-TARGET-PINNED");
        assertTrue(hasText("- codename1.arg.android.targetSDKVersion=34"), "the row shows the change: " + texts());
        press("Fix it");
        await("the fix", () -> fix() != null && fix().isFixed());
        assertEquals(before.replace("codename1.arg.android.targetSDKVersion=34\n", ""),
                read("common/codenameone_settings.properties"));
        assertEquals(1, app.getFixed());
        await("the cursor at the start of its line", () -> {
            final int[] cursor = {-1};
            fix().getEditor().getCursorPosition(at -> cursor[0] = at);
            String now = before.replace("codename1.arg.android.targetSDKVersion=34\n", "");
            return cursor[0] == 0 || cursor[0] > 0 && now.charAt(cursor[0] - 1) == '\n';
        });
        assertTrue(fix().getStatus().startsWith("Fixed."), fix().getStatus());
        press("Undo my change");
        await("the finding to come back", () -> !fix().isFixed() && !fix().isBusy());
        assertEquals(before, read("common/codenameone_settings.properties"));
        assertEquals(0, app.getFixed());
        press("Back to the list");
        await("the list", () -> fix() == null);
        press("Fix it");
        await("the fix", () -> fix() != null && fix().isFixed());
        show("hints", "");
        assertFalse(texts().contains("android.targetSDKVersion"));
    }

    @Test
    @Order(4)
    void aPromptTextIsWrittenByTheDeveloper() throws Exception {
        String before = read("common/codenameone_settings.properties");
        show("rules", "PURPOSE-MISSING");
        press("Fix...");
        await("the editor", () -> fix() != null && fix().isDirty());
        assertTrue(editorText().contains("codename1.arg.ios.NS"), "it opens written: " + editorText());
        assertEquals(before, read("common/codenameone_settings.properties"), "nothing is written before it is saved");
        // The confetti of the last fix is still in the air.
        Thread.sleep(3500);
        shot("fix");
        press("Back to the list");
        await("the question", AppAdvisorTest::isDialogUp);
        pressInDialog("Stay");
        await("the editor", () -> !isDialogUp() && fix() != null);
        press("Back to the list");
        await("the question", AppAdvisorTest::isDialogUp);
        pressInDialog("Leave");
        await("the list", () -> !isDialogUp() && fix() == null);
        assertEquals(before, read("common/codenameone_settings.properties"));
    }

    @Test
    @Order(5)
    void acceptingWritesTheReason() throws Exception {
        show("rules", "SUB-NO-MANAGE");
        press("Dismiss...");
        await("the dialog", AppAdvisorTest::isDialogUp);
        pressInDialog("Dismiss");
        assertTrue(isDialogUp(), "nothing is accepted without a reason");
        onEdt(() -> input(dialog()).setText("Members cancel on our web page"));
        Map<String, Object> old = app.getReport();
        pressInDialog("Dismiss");
        await("the next review", () -> app.getReport() != old && app.getReport() != null);
        assertTrue(read("store-audit-accepted.txt").contains("SUB-NO-MANAGE"));
        show("rules", "SUB-NO-MANAGE");
        assertTrue(hasText("Dismissed: Members cancel on our web page"), texts().toString());
        String outcome = Data.s(Data.maps(call("advisor_report", "{\"part\":\"checks\",\"filter\":\"SUB-NO-MANAGE\"}"),
                "checks").get(0), "outcome");
        show("rules", outcome);
        assertEquals(Data.i(Data.map(app.getReport(), "counts"), outcome, 0), count("AdvisorTitle"),
                "the list has what the count says");
        show("rules", "");
        press("Dismissed");
        assertEquals(1, count("AdvisorTitle"));
    }

    @Test
    @Order(6)
    void aFindingShowsWhatToChangeAndWhatCausedIt() throws Exception {
        show("rules", "PURPOSE-MISSING");
        assertTrue(hasText("Add to common/codenameone_settings.properties"), texts().toString());
        assertTrue(hasText("+ codename1.arg.ios.NSCameraUsageDescription="), texts().toString());
        press(find(app.getCurrentCenter(), Button.class, "TrailPhoto.java:"));
        await("the cause", () -> fix() != null && fix().getEditor() != null && editorText().contains("class TrailPhoto"));
        assertFalse(fix().isDirty());
        press("codenameone_settings.properties");
        await("the settings", () -> editorText().contains("codename1.displayName"));
        for (Map<String, Object> c : Data.maps(app.getReport(), "checks")) {
            if (Arrays.asList("BLOCKER", "WARNING", "NOTE").contains(Data.s(c, "outcome"))) {
                assertNotNull(Data.map(c, "change"), Data.s(c, "id") + " leads nowhere");
            }
        }
    }

    @Test
    @Order(6)
    void codeIsFixedInTheEditor() throws Exception {
        String path = "common/src/main/java/com/acme/trails/Membership.java";
        String before = read(path);
        write("store-audit-accepted.txt", "");
        reload();
        show("rules", "SUB-NO-MANAGE");
        press("Fix...");
        await("the editor", () -> fix() != null && fix().getEditor() != null && fix().getPath().equals(path));
        // Code is inserted at the cursor, so it has to be on the line of the finding.
        final int[] cursor = new int[1];
        await("the cursor on the line of the finding", () -> {
            fix().getEditor().getCursorPosition(at -> cursor[0] = at);
            return before.substring(0, cursor[0]).endsWith("subscribe(\"trails.yearly\");");
        });
        type(before.replace("    void restore() {", "    void manage() {\n        Purchase.getInAppPurchase().manage(null);\n"
                + "    }\n\n    void restore() {"));
        // An assistant asks for a new review meanwhile, which must not take away what is typed.
        call("advisor_report", "{\"part\":\"summary\",\"again\":true}");
        assertTrue(fix() != null && fix().isDirty() && editorText().contains("manage(null)"), "the text stays");
        press("Save and check");
        await("the compiler", () -> !fix().isBusy());
        assertFalse(fix().isFixed());
        assertTrue(fix().getStatus().contains("does not compile") && fix().getStatus().contains("Membership.java:14"),
                fix().getStatus());
        type(read(path).replace("manage(null)", "manageSubscriptions(null)"));
        press("Save and check");
        await("the fix", () -> fix().isFixed());
        Thread.sleep(1500);
        shot("fixed");
        assertTrue(read(path).contains("manageSubscriptions(null)"));
        assertFalse(new String(Files.readAllBytes(root.resolve("common/target/classes/com/acme/trails/Membership.class")),
                StandardCharsets.ISO_8859_1).contains("manageSubscriptions"), "the build's classes are the build's");
        write(path, before);
        reload();
    }

    @Test
    void aFindingIsKnownByWhatItIsAboutAndNotByItsWords() {
        Map<String, Object> one = Data.parse("{\"id\":\"A\",\"where\":\"src/B.java:12\",\"message\":\"It has 3\"}");
        Map<String, Object> now = Data.parse("{\"checks\":[{\"id\":\"A\",\"where\":\"src/B.java:9\",\"message\":\"It has 2\","
                + "\"outcome\":\"WARNING\"},{\"id\":\"C\",\"outcome\":\"NOT_CHECKED\"}]}");
        assertEquals(1, Data.open(now, Data.key(one)));
        assertEquals(0, Data.number(now, one));
        assertTrue(!Data.isSettled(now, "C", 0) && Data.isSettled(now, "A", 1));
        Map<String, Object> gone = Data.parse("{\"checks\":[{\"id\":\"ICON-ALPHA\",\"outcome\":\"NOT_APPLICABLE\"}]}");
        assertFalse(Data.isSettled(gone, "ICON-ALPHA", 1), "the icon is missing instead");
        assertTrue(Data.isSettled(gone, "ICON-ALPHA", 0));
        assertEquals("A|https://acme.com", Data.key(Data.parse("{\"id\":\"A\",\"where\":\"https://acme.com\"}")));
    }

    @Test
    void aSettingIsColouredAsTheBuildReadsIt() {
        assertEquals("KEYWORD 0 3, STRING 4 1", tokens("a.b=c"));
        assertEquals("KEYWORD 0 4, STRING 5 1", tokens("a\\=b=c"));
        assertEquals("KEYWORD 0 3, STRING 4 1", tokens("a\\\\=c"));
        assertEquals("KEYWORD 0 1, STRING 4 3", tokens("a = b=c"));
        assertEquals("KEYWORD 0 1, STRING 2 1", tokens("a b"));
        assertEquals("COMMENT 0 5", tokens("# a=b"));
    }

    private static String tokens(String line) {
        StringBuilder sb = new StringBuilder();
        for (com.codename1.ui.editor.SyntaxToken t : new SettingsHighlighter().tokenize(line, 0).tokens) {
            String type = t.kind == com.codename1.ui.editor.SyntaxToken.KEYWORD ? "KEYWORD"
                    : t.kind == com.codename1.ui.editor.SyntaxToken.STRING ? "STRING" : "COMMENT";
            sb.append(sb.length() == 0 ? "" : ", ").append(type).append(' ').append(t.start).append(' ').append(t.length);
        }
        return sb.toString();
    }

    private static void reload() throws Exception {
        Map<String, Object> old = app.getReport();
        onEdt(() -> app.reviewAsync(true));
        await("the next review", () -> app.getReport() != old && app.getReport() != null);
    }

    private static FixView fix() {
        return app.getFixView();
    }

    /// Waits for the text: the editor answers once the part that holds it is there.
    private static String editorText() {
        final java.util.concurrent.atomic.AtomicReference<String> out = new java.util.concurrent.atomic.AtomicReference<String>();
        fix().getEditor().getText(out::set);
        for (int i = 0; i < 200 && out.get() == null && !Display.getInstance().isEdt(); i++) {
            Display.getInstance().callSeriallyAndWait(() -> { }, 25);
        }
        return out.get() == null ? "" : out.get();
    }

    private static void type(String text) throws Exception {
        onEdt(() -> fix().getEditor().setText(text));
        await("the text", () -> fix().isDirty());
    }

    @Test
    @Order(7)
    void theListStaysInPlaceWhenItIsMadeAgain() {
        show("rules", "");
        onEdt(() -> list().scrollBack(700));
        int place = list().getScrollY();
        assertTrue(place > 0);
        show("rules", "");
        assertEquals(place, list().getScrollY());
        show("rules", "open");
        assertEquals(0, list().getScrollY(), "another list starts at its top");
        List<String> areas = new ArrayList<String>();
        for (Map<String, Object> c : Data.maps(app.getReport(), "checks")) {
            String area = Data.s(c, "area");
            if (areas.isEmpty() || !area.equals(areas.get(areas.size() - 1))) {
                assertFalse(areas.contains(area), area + " has two headings");
                areas.add(area);
            }
        }
        show("hints", "ios.nothing");
        assertTrue(texts().contains("ios.nothing is not set."), texts().toString());
    }

    private static Views.Body list() {
        return find(app.getCurrentCenter(), Views.Body.class, null);
    }

    @Test
    @Order(8)
    void anAssistantReadsTheSameReport() {
        Map<String, Object> summary = call("advisor_report", "{}");
        assertEquals("Trails", summary.get("name"));
        Map<String, Object> open = call("advisor_report", "{\"part\":\"checks\",\"filter\":\"open\",\"again\":true}");
        for (Map<String, Object> c : Data.maps(open, "checks")) {
            assertTrue(Arrays.asList("BLOCKER", "WARNING", "NOTE").contains(Data.s(c, "outcome")));
        }
        assertFalse(Data.maps(open, "checks").isEmpty());
        assertEquals("permissions", call("advisor_show", "{\"view\":\"permissions\",\"target\":\"ANDROID\"}").get("view"));
        assertEquals("ANDROID", app.getTarget());
        assertNotNull(call("advisor_show", "{\"view\":\"nothing\"}").get("error"));
        assertNotNull(call("advisor_report", "{\"part\":\"nothing\"}").get("error"));
        assertNotNull(call("advisor_show", "{\"view\":\"permissions\",\"target\":\"iphone\"}").get("error"));
        assertNotNull(call("advisor_report", "{\"part\":\"checks\",\"filter\":\"blocker\"}").get("error"));
        assertTrue(Data.map(summary, "counts").get("PASS") instanceof Long, summary.toString());
        assertTrue(Data.maps(summary, "targets").get(0).get("active") instanceof Boolean, summary.toString());
    }

    @Test
    @Order(9)
    void theTextOfAPromptReachesTheSettings() throws Exception {
        show("overview", "");
        press("Fix them one by one");
        await("the editor", () -> fix() != null && fix().isDirty());
        int before = Data.open(app.getReport(), null);
        String line = "UsageDescription=Adds your photos to a trail \u2603";
        String text = editorText();
        type(text.substring(0, text.lastIndexOf("UsageDescription=")) + line + "\n");
        press("Save and check");
        await("the fix", () -> fix().isFixed());
        assertEquals(before - 1, Data.open(app.getReport(), null));
        assertTrue(read("common/codenameone_settings.properties").endsWith("Adds your photos to a trail \\u2603\n"));
        press(find(app.getCurrentCenter(), Button.class, "Next finding ("));
        await("the next one", () -> fix() != null && !fix().isFixed() && fix().getEditor() != null);
    }

    // ------------------------------------------------------------------ driving

    private static void onEdt(Runnable r) {
        Display.getInstance().callSeriallyAndWait(r);
    }

    private static void show(String view, String target) {
        onEdt(() -> app.show(view, target));
    }

    private static void await(String what, BooleanSupplier done) throws InterruptedException {
        long end = System.currentTimeMillis() + 60000;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            onEdt(() -> ok[0] = done.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("waited for " + what + "; dialog: " + dialogTexts() + "; status " + app.getFailure());
    }

    private static Container dialog() {
        Form f = Display.getInstance().getCurrent();
        return f instanceof Dialog ? f : null;
    }

    private static boolean isDialogUp() {
        return dialog() != null;
    }

    private static Button dialogButton(String text) {
        return dialog() == null ? null : exact(dialog(), text);
    }

    private static void press(String text) {
        press(exact(app.getCurrentCenter(), text));
    }

    private static void pressInDialog(String text) {
        press(dialogButton(text));
    }

    /// Released later on the EDT: a press that opens a dialog blocks until the dialog closes.
    private static void press(Button b) {
        assertNotNull(b, "no such button; there are " + texts() + dialogTexts());
        Display.getInstance().callSerially(() -> {
            b.pressed();
            b.released();
        });
        onEdt(() -> { });
    }

    private static Button exact(Component c, String text) {
        if (c instanceof Button && text.equals(((Button) c).getText())) {
            return (Button) c;
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                Button b = exact(((Container) c).getComponentAt(i), text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static <T extends Component> T find(Component c, Class<T> type, String text) {
        if (type.isInstance(c) && (text == null || text(c).contains(text))) {
            return type.cast(c);
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                T t = find(((Container) c).getComponentAt(i), type, text);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    /// The field a person types in; a SpanLabel is a TextArea too.
    private static TextArea input(Component c) {
        if (c instanceof TextArea && ((TextArea) c).isEditable()) {
            return (TextArea) c;
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                TextArea t = input(((Container) c).getComponentAt(i));
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static String text(Component c) {
        return c instanceof TextArea ? ((TextArea) c).getText()
                : c instanceof com.codename1.ui.Label ? String.valueOf(((com.codename1.ui.Label) c).getText()) : "";
    }

    private static List<String> texts() {
        return texts(app.getCurrentCenter());
    }

    private static List<String> dialogTexts() {
        return dialog() == null ? new ArrayList<String>() : texts(dialog());
    }

    private static List<String> texts(Component c) {
        List<String> out = new ArrayList<String>();
        if (text(c).length() > 0) {
            out.add(text(c));
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                out.addAll(texts(((Container) c).getComponentAt(i)));
            }
        }
        return out;
    }

    private static boolean hasText(String part) {
        return texts().toString().contains(part);
    }

    private static boolean hasDialogText(String part) {
        return dialogTexts().toString().contains(part);
    }

    private static int count(String uiid) {
        return count(app.getCurrentCenter(), uiid);
    }

    private static int count(Component c, String uiid) {
        // A SpanLabel puts the UIID on its text; the component around it has one of its own.
        int n = uiid.equals(c.getUIID()) ? 1 : 0;
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                n += count(((Container) c).getComponentAt(i), uiid);
            }
        }
        return n;
    }

    private static void shot(String name) throws Exception {
        Path dir = new File("target/guide-screens").toPath();
        Files.createDirectories(dir);
        final File file = dir.resolve("app-advisor-" + name + ".png").toFile();
        // Whatever animates in, such as a dialog, has settled by the second look.
        Thread.sleep(400);
        onEdt(() -> Display.getInstance().getCurrent().revalidate());
        onEdt(() -> {
            Image img = Image.createImage(Display.getInstance().getDisplayWidth(),
                    Display.getInstance().getDisplayHeight(), 0xffffffff);
            Display.getInstance().getCurrent().paintComponent(img.getGraphics(), true);
            try (OutputStream o = new FileOutputStream(file)) {
                ImageIO.getImageIO().save(img, o, ImageIO.FORMAT_PNG, 1f);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static Map<String, Object> call(String tool, String args) {
        String response = MCP.getServer().handleMessage("{\"jsonrpc\":\"2.0\",\"id\":" + (++requestId)
                + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + args + "}}");
        Map<String, Object> result = Data.map(Data.parse(response), "result");
        return Data.parse(Data.s(Data.maps(result, "content").get(0), "text", "{}"));
    }
}
