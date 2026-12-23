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
package com.codename1.codevisualizer;

import com.codename1.mcp.MCP;
import com.codename1.ui.Component;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.Display;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.GraphShapes;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Drives the visualizer the way an assistant does -- JSON-RPC into its MCP tools -- over a
/// small git repository with one change, and checks what each view put on screen.
class VisualizerToolsTest {
    private static CodeVisualizer app;
    private static int requestId;

    private static Path fixture;

    @AfterAll
    static void deleteFixture() throws IOException {
        if (fixture != null) {
            try (java.util.stream.Stream<Path> all = Files.walk(fixture)) {
                all.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            }
        }
    }

    @BeforeAll
    static void start() throws Exception {
        Path root = Files.createTempDirectory("cvtest");
        fixture = root;
        Path src = root.resolve("src/p");
        Files.createDirectories(src);
        write(src.resolve("Shape.java"), "package p;\npublic interface Shape {\n    double area();\n}\n");
        write(src.resolve("Square.java"), "package p;\npublic class Square implements Shape {\n"
                + "    private double side;\n    public double area() {\n        return side * side;\n    }\n}\n");
        write(src.resolve("Report.java"), "package p;\npublic class Report {\n"
                + "    public String describe(Shape s) {\n        return \"area \" + s.area();\n    }\n}\n");
        git(root, "init", "-q");
        git(root, "-c", "user.email=t@t", "-c", "user.name=t", "add", ".");
        git(root, "-c", "user.email=t@t", "-c", "user.name=t", "commit", "-q", "-m", "one");
        write(src.resolve("Circle.java"), "package p;\n/// A round shape.\npublic class Circle implements Shape {\n"
                + "    private double r;\n    /// The area, pi r squared.\n    public double area() {\n"
                + "        return Math.PI * r * r;\n    }\n    public double radius() {\n        return r;\n    }\n}\n");
        git(root, "add", "src/p/Circle.java");
        git(root, "-c", "user.email=t@t", "-c", "user.name=Ada", "commit", "-q", "-m",
                "Add Circle, a round shape\n\nThe first shape with a radius.");
        // The second change stays uncommitted: the working tree is a commit of its own.
        write(src.resolve("Report.java"), "package p;\npublic class Report {\n"
                + "    public String describe(Shape s) {\n        if (s == null) {\n            return \"none\";\n"
                + "        }\n        if (s instanceof Circle) {\n"
                + "            return \"circle \" + ((Circle) s).radius(); // a reader checks the radius\n"
                + "        }\n        return \"area: \" + s.area();\n    }\n}\n");
        // The first answer is held back until a view has been asked for.
        java.util.concurrent.CountDownLatch asked = new java.util.concurrent.CountDownLatch(1);
        ModelService model = new LocalModelService(root.toString(), "HEAD~1");
        CodeVisualizer.setService((ModelService) java.lang.reflect.Proxy.newProxyInstance(
                ModelService.class.getClassLoader(), new Class<?>[]{ModelService.class}, (proxy, method, args) -> {
                    if ("ask".equals(method.getName())) {
                        asked.await();
                    }
                    try {
                        return method.invoke(model, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        // The look the desktop app ships with, so the screenshots show what a user sees.
        System.setProperty("codename1.arg.desktop.themeMode", "native");
        com.codename1.impl.javase.JavaSEPort.setNativeTheme("/NativeTheme.res");
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            // The first-launch tour would cover every view these tests drive and shoot.
            com.codename1.io.Preferences.set("cv.tourShown", true);
            app = new CodeVisualizer();
            app.init(null);
            app.start();
            // As an assistant does that opens the window and asks for a view at once.
            app.go("queue", "", null, 0, 0);
        });
        asked.countDown();
        List<Object> trail = Data.list(waitFor("queue").get("trail"));
        for (int i = 0; i < 600 && trail.size() < 2; i++) {
            Thread.sleep(100);
            trail = Data.list(call("visualizer_state", "{}").get("trail"));
        }
        assertEquals(java.util.Arrays.asList("Summary", "Changed files"), trail, "Back leads to the first view");
        assertEquals("queue", call("visualizer_state", "{}").get("view"), "loading replaced the view asked for");
        call("visualizer_show", "{\"view\":\"summary\"}");
        Map<String, Object> state = waitFor("summary");
        assertEquals("summary", state.get("view"), "the app never finished starting: " + state + " summary "
                + callRaw("visualizer_model", "{\"request\":\"summary\"}"));
    }

    @Test
    void theModelToolAnswersTheBranchsChanges() throws Exception {
        Map<String, Object> diff = call("visualizer_model", "{\"request\":\"diff\"}");
        assertEquals(2, Data.maps(diff, "files").size(), String.valueOf(diff));
        for (Map<String, Object> f : Data.maps(diff, "files")) {
            assertEquals(Data.s(f, "p", "").endsWith("Circle.java") ? "A" : "M", Data.s(f, "ch"), String.valueOf(f));
        }
    }

    @Test
    void eachViewShowsWhatItNames() throws Exception {
        call("visualizer_show", "{\"view\":\"graph\"}");
        NodeGraph changes = find(center(), NodeGraph.class);
        assertNotNull(changes, "the home view is the change graph");
        assertEquals("modified", changes.getModel().getNode("p.Report").getStyleKey(), "Report changed");
        assertEquals("added", changes.getModel().getNode("p.Circle").getStyleKey(), "Circle is new");
        assertEquals("plain", changes.getModel().getNode("p.Shape").getStyleKey(), "Shape is unchanged context");
        Display.getInstance().callSeriallyAndWait(() -> changes.select(changes.getModel().getNode("p.Circle")));
        Label why = null;
        for (int i = 0; i < 100 && why == null; i++) {
            Thread.sleep(100);
            why = findLabelStarting(center(), "Add Circle, a round shape");
        }
        assertNotNull(why, "selecting a class shows the commit that wrote it");
        Button diffButton = findButton(center(), "Diff");
        assertNotNull(diffButton, "each changed method has its diff in place");
        press(diffButton);
        DiffView inline = null;
        for (int i = 0; i < 100 && inline == null; i++) {
            Thread.sleep(100);
            inline = find(center(), DiffView.class);
        }
        assertNotNull(inline, "the diff opens beside the graph");
        shot("graph-class");
        GraphEdge reportCircle = edgeById(changes, "p.Report>p.Circle");
        assertNotNull(reportCircle, "the new call is an arrow");
        assertTrue(reportCircle.getTooltip() != null && reportCircle.getTooltip().contains("a reader checks the radius"),
                "the arrow's tooltip quotes the comment at the call: " + reportCircle.getTooltip());
        Display.getInstance().callSeriallyAndWait(() -> changes.selectEdge(reportCircle));
        Label callNote = null;
        for (int i = 0; i < 100 && callNote == null; i++) {
            Thread.sleep(100);
            callNote = findLabelStarting(center(), "a reader checks the radius");
        }
        assertNotNull(callNote, "selecting an arrow shows the comment at each new call");
        assertNotNull(findLabelStarting(center(), "Uncommitted"), "and the commit that added it");
        shot("graph-edge");
        GraphEdge reportShape = edgeById(changes, "p.Report>p.Shape");
        assertNotNull(reportShape, "Report calls Shape");
        Display.getInstance().callSeriallyAndWait(() -> changes.selectEdge(reportShape));
        Thread.sleep(1500);
        assertEquals(changes, find(center(), NodeGraph.class), "the graph stays on screen");
        call("visualizer_show", "{\"view\":\"file\",\"target\":\"src/p/Circle.java\"}");
        Button signature = null;
        for (int i = 0; i < 100 && signature == null; i++) {
            Thread.sleep(100);
            signature = findButton(center(), "double area()");
        }
        assertNotNull(signature, "a new file opens on its outline");
        shot("outline");

        Map<String, Object> queue = call("visualizer_show", "{\"view\":\"queue\"}");
        assertEquals("queue", queue.get("view"));
        shot("queue");
        // The toolbar's mode switch really navigates, and the sidebar is gone.
        press((Button) findNamed(Display.getInstance().getCurrent(), "Graph"));
        assertEquals("graph", waitFor("graph").get("view"), "the Graph mode opens the change graph");
        press((Button) findNamed(Display.getInstance().getCurrent(), "Summary"));
        assertEquals("summary", waitFor("summary").get("view"), "the Summary mode opens the summary");
        com.codename1.ui.chart.Chart chart = null;
        for (int i = 0; i < 100 && chart == null; i++) {
            Thread.sleep(100);
            chart = find(center(), com.codename1.ui.chart.Chart.class);
        }
        shot("summary");
        assertNotNull(chart, "the summary charts the change: " + center());
        for (Button c : buttons(Display.getInstance().getCurrent())) {
            assertFalse("Changed files".equals(c.getText()), "no sidebar rows remain");
        }

        Map<String, Object> file = call("visualizer_show", "{\"view\":\"file\",\"target\":\"src/p/Report.java\","
                + "\"note\":\"the null guard\"}");
        assertEquals("file", file.get("view"), String.valueOf(file));
        assertEquals("the null guard", file.get("note"));
        DiffView diff = find(center(), DiffView.class);
        assertNotNull(diff, "a file opens as a diff");
        assertArrayEquals(new int[]{7, 1, 0}, diff.rowCounts(), "seven lines added, one removed, nothing folded");
        shot("file");

        Map<String, Object> method = call("visualizer_show", "{\"view\":\"method\",\"target\":\"p.Report#describe\"}");
        assertEquals("method", method.get("view"), String.valueOf(method));
        assertArrayEquals(new int[]{7, 1, 0}, find(center(), DiffView.class).rowCounts());

        Map<String, Object> flow = call("visualizer_show", "{\"view\":\"flow\",\"target\":\"p.Report#describe\"}");
        assertEquals("flow", flow.get("view"), String.valueOf(flow));
        boolean decision = false;
        boolean changed = false;
        for (GraphNode n : find(center(), NodeGraph.class).getModel().getNodes()) {
            decision |= GraphShapes.DECISION.equals(n.getShape());
            changed |= "added".equals(n.getStyleKey());
        }
        assertTrue(decision, "the if is a diamond");
        assertTrue(changed, "the added lines are marked");
        shot("flow");

        Map<String, Object> change = call("visualizer_show", "{\"view\":\"change\",\"target\":\"p.Report#describe\"}");
        assertEquals("change", change.get("view"), String.valueOf(change));
        List<NodeGraph> sides = new java.util.ArrayList<NodeGraph>();
        all(center(), NodeGraph.class, sides);
        assertEquals(2, sides.size(), "before and after side by side");
        assertTrue(styled(sides.get(0), "removed"), "the old return is red on the left");
        assertTrue(styled(sides.get(1), "added"), "the new guard is green on the right");
        assertFalse(styled(sides.get(0), "added"), "nothing is added to the old version");
        shot("change");

        Map<String, Object> calls = call("visualizer_show", "{\"view\":\"calls\",\"target\":\"p.Report#describe\"}");
        assertEquals("calls", calls.get("view"));
        NodeGraph cg = find(center(), NodeGraph.class);
        assertNotNull(cg.getModel().getNode("self"));
        String callees = cg.getModel().getNode("out0").getLabel() + " " + cg.getModel().getNode("out1").getLabel();
        assertTrue(callees.contains("Shape.area") && callees.contains("Circle.radius"), "the callees are on the right: "
                + callees);
        shot("calls");

        Map<String, Object> uml = call("visualizer_show", "{\"view\":\"type\",\"target\":\"p.Square\"}");
        assertNull(uml.get("warning"), String.valueOf(uml));
        NodeGraph g = find(center(), NodeGraph.class);
        assertTrue(g.getModel().getNode("self") instanceof UmlRenderer.UmlNode);
        assertEquals("Shape", g.getModel().getNode("up0").getLabel(), "the interface is above the box");
        shot("type");

        assertNotNull(findNamed(Display.getInstance().getCurrent(), "Back"), "the toolbar has a Back button");
        Map<String, Object> back = call("visualizer_back", "{}");
        assertEquals("calls", back.get("view"));
        List<Object> trail = Data.list(back, "trail");
        assertEquals("Report.describe", trail.get(trail.size() - 1), "back returns to the method: " + back);
        // The trail is shared by every test in this class, so only its end says anything here.
        assertFalse("Report.describe".equals(trail.get(trail.size() - 2)),
                "a method's tabs are one step of history: " + back);

        Map<String, Object> members = call("visualizer_show", "{\"view\":\"members\",\"target\":\"src/p/Report.java\"}");
        assertEquals("members", members.get("view"), String.valueOf(members));
        assertTrue(styled(find(center(), NodeGraph.class), "modified"), "describe is the changed member");
        shot("members");

        Map<String, Object> map = call("visualizer_show", "{\"view\":\"map\"}");
        assertEquals("map", map.get("view"));
        assertNotNull(find(center(), Chart.class), "the change map is a chart");
        Thread.sleep(1500);
        shot("map");

        Map<String, Object> light = call("visualizer_settings", "{\"theme\":\"light\",\"fontScale\":1.5}");
        assertEquals("light", light.get("theme"), String.valueOf(light));
        assertEquals(1.5, ((Number) light.get("fontScale")).doubleValue(), 0.001);
        call("visualizer_show", "{\"view\":\"file\",\"target\":\"src/p/Report.java\"}");
        shot("file-light-large");
        call("visualizer_settings", "{\"theme\":\"dark\",\"fontScale\":1.25}");
    }

    @Test
    void highlightsLeadWithTheMethodWhoseFlowChanged() throws Exception {
        Map<String, Object> h = call("visualizer_model", "{\"request\":\"highlights\"}");
        List<Map<String, Object>> items = Data.maps(h, "items");
        assertFalse(items.isEmpty(), String.valueOf(h));
        Map<String, Object> top = items.get(0);
        assertEquals("describe", Data.s(top, "n"), "Report.describe gained two decisions: " + h);
        assertEquals("flow", Data.s(top, "kind"));
        assertEquals("change", Data.s(top, "view"));
        assertEquals(2, Data.i(top, "da", 0));

        Map<String, Object> shown = call("visualizer_show", "{\"view\":\"highlights\"}");
        assertEquals("highlights", shown.get("view"), String.valueOf(shown));
        assertNotNull(findLabelStarting(center(), "HIGHLIGHT 1 OF"), "the strip counts the highlights");
        List<NodeGraph> graphs = new ArrayList<NodeGraph>();
        all(center(), NodeGraph.class, graphs);
        assertEquals(2, graphs.size(), "a changed flow shows its chart before and after");
        assertTrue(styled(graphs.get(1), "added"), "the new decisions are green on the right");
        // The shot resizes the form, which queues a refit; paint again once it has run.
        shot("highlights");
        Thread.sleep(800);
        shot("highlights");
    }

    @Test
    void approvingAChangeHidesItUntilShownAgain() throws Exception {
        Map<String, Object> d = call("visualizer_model", "{\"request\":\"diff\"}");
        Map<String, Object> describe = null;
        for (Map<String, Object> m : Data.maps(d, "methods")) {
            if ("describe".equals(Data.s(m, "n"))) {
                describe = m;
            }
        }
        assertNotNull(describe, String.valueOf(d));
        final String key = Data.s(describe, "k");
        final String fp = Data.s(describe, "h");
        assertEquals("p.Report#describe(Shape)", key);
        try {
            Display.getInstance().callSeriallyAndWait(() -> {
                app.approve(key, fp);
                if (!Approvals.isHiding()) {
                    app.toggleApproved();
                }
            });
            Thread.sleep(1500);
            Map<String, Object> hidden = call("visualizer_model", "{\"request\":\"highlights\"}");
            assertTrue(Data.maps(hidden, "items").isEmpty(), "the approved method is not a highlight: " + hidden);
            Map<String, Object> d2 = call("visualizer_model", "{\"request\":\"diff\"}");
            for (Map<String, Object> m : Data.maps(d2, "methods")) {
                assertFalse("describe".equals(Data.s(m, "n")), "approved: out of the diff");
            }
        } finally {
            Display.getInstance().callSeriallyAndWait(() -> {
                app.revoke(key);
                if (Approvals.isHiding()) {
                    app.toggleApproved();
                }
            });
            Thread.sleep(1500);
        }
        Map<String, Object> back = call("visualizer_model", "{\"request\":\"highlights\"}");
        assertFalse(Data.maps(back, "items").isEmpty(), "showing everything brings it back: " + back);
    }

    @Test
    void anApprovalOfOlderCodeComesBackChanged() throws Exception {
        Map<String, Object> d = call("visualizer_model", "{\"request\":\"diff\"}");
        Map<String, Object> describe = null;
        for (Map<String, Object> m : Data.maps(d, "methods")) {
            if ("describe".equals(Data.s(m, "n"))) {
                describe = m;
            }
        }
        assertNotNull(describe, String.valueOf(d));
        final Map<String, Object> item = describe;
        final String key = Data.s(describe, "k");
        final String stale = "0" + Data.s(describe, "h");
        final String[] text = new String[1];
        try {
            // Approved at a fingerprint the code no longer has: a later commit changed it.
            Display.getInstance().callSeriallyAndWait(() -> {
                app.approvals().approve(key, stale);
                text[0] = Approvals.button(app, item).getText();
            });
            assertTrue(text[0].startsWith("Changed Since Approval"), text[0]);
            Display.getInstance().callSeriallyAndWait(() -> {
                if (!Approvals.isHiding()) {
                    app.toggleApproved();
                }
            });
            Thread.sleep(1500);
            boolean listed = false;
            for (Map<String, Object> m : Data.maps(call("visualizer_model", "{\"request\":\"diff\"}"), "methods")) {
                listed |= "describe".equals(Data.s(m, "n"));
            }
            assertTrue(listed, "changed since approval: still listed while approved changes are hidden");
        } finally {
            Display.getInstance().callSeriallyAndWait(() -> {
                app.revoke(key);
                if (Approvals.isHiding()) {
                    app.toggleApproved();
                }
            });
            Thread.sleep(1500);
        }
    }

    @Test
    void anAssistantListensAndExplainsInPlace() throws Exception {
        Map<String, Object> none = call("visualizer_listen", "{\"timeoutSeconds\":1}");
        assertEquals("false", String.valueOf(none.get("asked")), String.valueOf(none));
        call("visualizer_show", "{\"view\":\"flow\",\"target\":\"p.Report#describe\"}");
        NodeGraph g = find(center(), NodeGraph.class);
        assertNotNull(g);
        final String nodeId = g.getModel().getNodes().get(1).getId();
        final String[] id = new String[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            Map<String, Object> element = new java.util.LinkedHashMap<String, Object>();
            element.put("type", "node");
            element.put("node", nodeId);
            id[0] = app.asker().submit(element, "Why is this check here?");
        });
        Map<String, Object> asked = call("visualizer_listen", "{\"timeoutSeconds\":5}");
        Map<String, Object> q = Data.map(asked, "question");
        assertNotNull(q, String.valueOf(asked));
        assertEquals(id[0], Data.s(q, "id"));
        assertEquals("Why is this check here?", Data.s(q, "question"));
        assertEquals(nodeId, Data.s(Data.map(q, "element"), "node"));
        Thread.sleep(400);
        String busy = workingText();
        assertNotNull(busy, "the window shows the question is being worked on");
        assertTrue(busy.contains("working on"), busy);

        Map<String, Object> shown = call("visualizer_explain", "{\"questionId\":\"" + id[0] + "\",\"text\":"
                + "\"A null shape has no area.\",\"steps\":[{\"text\":\"First the null check\"}],"
                + "\"diagram\":{\"nodes\":[{\"id\":\"a\",\"label\":\"caller\"},{\"id\":\"b\","
                + "\"label\":\"describe\",\"style\":\"modified\"}],\"edges\":[{\"from\":\"a\",\"to\":\"b\"}]}}");
        assertEquals("shown with 1 steps", Data.s(shown, "explained"), String.valueOf(shown));
        final boolean[] open = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> open[0] = app.asker().isExplaining());
        assertTrue(open[0], "the callout is on screen");
        assertNull(workingText(), "the answer clears the working indicator");
        Thread.sleep(800);
        shot("explain");
    }

    @Test
    void anAssistantPointsThingsOutWithCoachMarks() throws Exception {
        call("visualizer_show", "{\"view\":\"change\",\"target\":\"p.Report#describe\"}");
        NodeGraph g = find(center(), NodeGraph.class);
        assertNotNull(g);
        String nodeId = g.getModel().getNodes().get(1).getId();
        Map<String, Object> r = call("visualizer_coach", "{\"steps\":[{\"control\":\"Approved changes\","
                + "\"title\":\"Approvals\",\"text\":\"Hide what you approved\"},{\"node\":\"" + nodeId
                + "\",\"text\":\"This decision is new\"},{\"text\":\"The whole view\"}]}");
        assertEquals(3, Data.i(r, "coached", -1), String.valueOf(r));
        final boolean[] up = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> up[0] = Tour.isShowing());
        assertTrue(up[0], "the coach marks are on screen");
        Thread.sleep(600);
        shot("coach");
        Display.getInstance().callSeriallyAndWait(Tour::dismiss);
    }

    @Test
    void theTourVisitsTheToolbar() throws Exception {
        call("visualizer_show", "{\"view\":\"highlights\",\"target\":\"0\"}");
        final boolean[] up = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            Tour.show(app);
            up[0] = Tour.isShowing();
        });
        assertTrue(up[0]);
        Thread.sleep(600);
        shot("tour");
        Display.getInstance().callSeriallyAndWait(Tour::dismiss);
    }

    @Test
    void theFileDiffHoldsBothSides() throws Exception {
        Map<String, Object> fd = call("visualizer_model", "{\"request\":\"filediff src/p/Report.java\"}");
        int added = 0;
        int removed = 0;
        for (Object o : Data.list(fd, "lines")) {
            List<Object> l = Data.list(o);
            if ("+".equals(l.get(0))) {
                added++;
            } else if ("-".equals(l.get(0))) {
                removed++;
                assertTrue(String.valueOf(l.get(3)).contains("\"area \""), "the old line is the removed one");
            }
        }
        assertEquals(7, added, String.valueOf(fd));
        assertEquals(1, removed);
    }

    @Test
    void sourceOutsideTheRootIsRefused() {
        ModelService s = serviceOf();
        try {
            s.read("../../etc/passwd");
            throw new AssertionError("read outside the root");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
    }

    private static ModelService serviceOf() {
        try {
            java.lang.reflect.Field f = CodeVisualizer.class.getDeclaredField("service");
            f.setAccessible(true);
            return (ModelService) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String typeId(String q) throws Exception {
        Map<String, Object> t = Data.parse(callRaw("visualizer_model", "{\"request\":\"type " + q + "\"}"));
        return String.valueOf(Data.i(t, "id", -1));
    }

    /// The first component of type `type` in `c`, depth first, or null.
    private static <T> T find(Component c, Class<T> type) {
        if (type.isInstance(c)) {
            return type.cast(c);
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                T found = find(k, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// Writes what is on screen to target/screens/NAME.png, for a person to look at.
    private static <T> void all(Component c, Class<T> type, List<T> out) {
        if (type.isInstance(c)) {
            out.add(type.cast(c));
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                all(k, type, out);
            }
        }
    }

    private static boolean styled(NodeGraph g, String style) {
        for (GraphNode n : g.getModel().getNodes()) {
            if (style.equals(n.getStyleKey())) {
                return true;
            }
        }
        return false;
    }

    static void press(final Button b) throws Exception {
        Display.getInstance().callSeriallyAndWait(() -> {
            b.pressed();
            b.released();
        });
    }

    private static List<Button> buttons(Component c) {
        List<Button> bs = new java.util.ArrayList<Button>();
        all(c, Button.class, bs);
        return bs;
    }

    static Component findNamed(Component c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                Component f = findNamed(k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static String workingText() throws Exception {
        final String[] out = new String[1];
        final Component start = center();
        Display.getInstance().callSeriallyAndWait(() -> {
            Container root = start instanceof Container ? (Container) start : start.getParent();
            while (root.getParent() != null) {
                root = root.getParent();
            }
            out[0] = workingIn(root);
        });
        return out[0];
    }

    private static String workingIn(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button && "VizWorking".equals(k.getUIID())) {
                return ((Button) k).getText();
            }
            if (k instanceof Container) {
                String t = workingIn((Container) k);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    /// The first button under `c` whose text starts with `text`.
    static Button findButton(Component c, String text) {
        if (c instanceof Button && ((Button) c).getText() != null && ((Button) c).getText().startsWith(text)) {
            return (Button) c;
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                Button b = findButton(((Container) c).getComponentAt(i), text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    static void shot(String name) throws Exception {
        Path dir = new File("target/screens").toPath();
        Files.createDirectories(dir);
        final String file = dir.resolve(name + ".png").toString();
        Display.getInstance().callSeriallyAndWait(() -> {
            com.codename1.ui.Form f = Display.getInstance().getCurrent();
            f.setSize(new com.codename1.ui.geom.Dimension(1600, 1000));
            f.layoutContainer();
            f.revalidate();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(1600, 1000, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            try (java.io.OutputStream o = new java.io.FileOutputStream(file)) {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1f);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static Component center() throws Exception {
        final Component[] c = new Component[1];
        Display.getInstance().callSeriallyAndWait(() -> c[0] = app.getCurrentCenter());
        return c[0];
    }

    private static Map<String, Object> waitFor(String view) throws Exception {
        long deadline = System.currentTimeMillis() + 60000;
        Map<String, Object> s = call("visualizer_state", "{}");
        while (!view.equals(s.get("view")) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
            s = call("visualizer_state", "{}");
        }
        return s;
    }

    static Map<String, Object> call(String tool, String args) throws Exception {
        return Data.parse(callRaw(tool, args));
    }

    /// The text a tool answered, unwrapped from the JSON-RPC result.
    static String callRaw(String tool, String args) throws Exception {
        String response = MCP.getServer().handleMessage("{\"jsonrpc\":\"2.0\",\"id\":" + (++requestId)
                + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + args + "}}");
        Map<String, Object> r = Data.parse(response);
        Map<String, Object> result = Data.map(r, "result");
        assertNotNull(result, response);
        return Data.s(Data.maps(result, "content").get(0), "text", "{}");
    }

    static void write(Path p, String text) throws IOException {
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    private static Label findLabelStarting(Component c, String prefix) {
        if (c instanceof Label && ((Label) c).getText() != null && ((Label) c).getText().contains(prefix)) {
            return (Label) c;
        }
        if (c instanceof com.codename1.components.SpanLabel
                && ((com.codename1.components.SpanLabel) c).getText().contains(prefix)) {
            return new Label(((com.codename1.components.SpanLabel) c).getText());
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                Label l = findLabelStarting(((Container) c).getComponentAt(i), prefix);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    static void git(Path root, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(new File(root.toString())).inheritIO();
        // The user's own git config (commit signing, hook templates) must not reach the fixture.
        pb.environment().put("GIT_CONFIG_GLOBAL", File.separatorChar == '\\' ? "NUL" : "/dev/null");
        pb.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        Process p = pb.start();
        assertEquals(0, p.waitFor());
    }

    private static com.codename1.graph.GraphEdge edgeById(com.codename1.ui.graph.NodeGraph g, String id) {
        for (com.codename1.graph.GraphEdge e : g.getModel().getEdges()) {
            if (id.equals(e.getId())) {
                return e;
            }
        }
        return null;
    }
}
