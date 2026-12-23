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

import com.codename1.components.InteractionDialog;
import com.codename1.components.SpanLabel;
import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.ContextMenu;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.graph.arrange.LayeredArrangement;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Asking an assistant about what is on screen. The Ask button arms a pick: the next click
/// on a chart box, a line of code or any text names the element, and a short question about
/// it goes to the assistant listening through `visualizer_listen`, with the element, the
/// view and the code around it. The answer (`visualizer_explain`) comes back in place: a
/// callout at the element, optionally a walk through several steps, each moving to and
/// pulsing the box or line it is about, and optionally a small diagram of its own.
///
/// Everything here runs on the EDT; the MCP handlers reach it through
/// `callSeriallyAndWait`.
final class Ask {
    /// How long after its last poll an assistant still counts as listening. An open
    /// `visualizer_listen` polls every 150 ms, so this is "a listen call is open now";
    /// a listen that timed out or an assistant that went away stops counting at once.
    private static final long LISTENING_MS = 3000L;
    /// How long a question the assistant took may go unanswered before it is queued again,
    /// for the next listener, instead of spinning forever.
    private static final int ANSWER_MS = 3 * 60 * 1000;
    private static final int PULSES = 6;
    /// The Ask button's name, which the tour and `visualizer_coach` point at.
    static final String NAME = "Ask about an element";

    private final CodeVisualizer app;
    private final List<Map<String, Object>> pending = new ArrayList<Map<String, Object>>();
    private final Map<String, Map<String, Object>> asked = new LinkedHashMap<String, Map<String, Object>>();
    private boolean armed;
    private long listenerSeen;
    /// Questions an assistant took and has not answered yet.
    private final List<Map<String, Object>> inFlight = new ArrayList<Map<String, Object>>();
    private boolean working;
    private int nextId = 1;
    private Button button;
    private InteractionDialog callout;

    Ask(CodeVisualizer app) {
        this.app = app;
    }

    /// The toolbar button that arms a pick.
    Button button() {
        button = new Button("", "VizTool");
        button.setMaterialIcon(com.codename1.ui.FontImage.MATERIAL_CONTACT_SUPPORT, 4);
        button.setName(NAME);
        button.setTooltip("Ask the assistant: click here, then click a box, a line of code or any text. "
                + "Or right-click anything and choose Explain This");
        button.addActionListener(e -> setArmed(!armed));
        return button;
    }

    /// Listens on `f` for the click that picks an element while armed.
    void install(Form f) {
        f.addPointerPressedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (armed && !inButton(e.getX(), e.getY())) {
                    e.consume();
                }
            }
        });
        f.addPointerReleasedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (armed && !inButton(e.getX(), e.getY())) {
                    e.consume();
                    setArmed(false);
                    final int x = e.getX();
                    final int y = e.getY();
                    // Out of the pointer dispatch first: the form finishes its release before
                    // anything opens over it.
                    CN.callSerially(() -> askAbout(elementAt(x, y), x, y));
                }
            }
        });
        // Right click, control click or a finger's long press: explain this, or ask about it. A mouse
        // button held still is the start of a drag, or a slow click, and goes on as one.
        f.addContextMenuListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                e.consume();
                if (isHeldButton(e.getPointerEvent())) {
                    return;
                }
                final int x = e.getX();
                final int y = e.getY();
                CN.callSerially(() -> menu(x, y));
            }
        });
    }

    private static boolean isHeldButton(PointerEvent p) {
        return p != null && p.isMouse() && p.isPrimaryButton() && !p.isControlDown();
    }

    private void menu(int x, int y) {
        Map<String, Object> element = elementAt(x, y);
        Command explain = new Command("Explain This");
        Command question = new Command("Ask About This...");
        Command picked = ContextMenu.show(CN.getCurrentForm(), x, y, explain, question);
        if (picked == explain) {
            submit(element, "Explain this.");
        } else if (picked == question) {
            askAbout(element, x, y);
        }
    }

    private boolean inButton(int x, int y) {
        return button != null && button.containsOrOwns(x, y);
    }

    private void setArmed(boolean on) {
        armed = on;
        if (button != null) {
            button.setUIID(on ? "VizToolOn" : "VizTool");
            button.getParent().revalidate();
        }
        app.setStatusNote(on ? "Click what you want to ask about" : null);
    }

    // ------------------------------------------------------------------ picking

    /// What is at `x, y` (absolute) as the context of a question, selecting a chart box or
    /// marking a line of code on the way so the person sees what they pointed at.
    Map<String, Object> elementAt(int x, int y) {
        Form f = CN.getCurrentForm();
        Component c = f == null ? null : f.getComponentAt(x, y);
        Map<String, Object> element = new LinkedHashMap<String, Object>();
        for (Component p = c; p != null; p = p.getParent()) {
            if (p instanceof NodeGraph) {
                NodeGraph g = (NodeGraph) p;
                GraphNode n = g.nodeAt(x - g.getAbsoluteX(), y - g.getAbsoluteY());
                if (n != null) {
                    g.select(n);
                    element.put("type", "node");
                    element.put("node", n.getId());
                    element.put("label", n.getLabel());
                    if (n.getTooltip() != null) {
                        element.put("text", n.getTooltip());
                    }
                    if (n.getDescription() != null) {
                        element.put("detail", n.getDescription());
                    }
                    if (n.getUserData() instanceof Place) {
                        Place pl = (Place) n.getUserData();
                        element.put("opens", pl.kind);
                        element.put("target", pl.arg);
                        if (pl.line > 0) {
                            element.put("line", Integer.valueOf(pl.line));
                        }
                    }
                } else {
                    element.put("type", "chart");
                }
                break;
            }
            if (p instanceof ScreenCompare) {
                element.putAll(((ScreenCompare) p).describe(x - p.getAbsoluteX(), y - p.getAbsoluteY()));
                break;
            }
            if (p instanceof DiffView) {
                String[] text = new String[1];
                int[] at = ((DiffView) p).lineAt(y, text);
                if (at != null) {
                    element.put("type", "line");
                    element.put("line", Integer.valueOf(at[0]));
                    if (at[1] > 0) {
                        element.put("oldLine", Integer.valueOf(at[1]));
                    }
                    element.put("text", text[0]);
                    if (at[0] > 0) {
                        ((DiffView) p).focus(at[0], at[0]);
                    }
                }
                break;
            }
            String t = textOf(p);
            if (t != null && t.trim().length() > 0) {
                element.put("type", "text");
                element.put("text", t);
                break;
            }
        }
        if (element.isEmpty()) {
            element.put("type", "view");
        }
        return element;
    }

    private static String textOf(Component c) {
        if (c instanceof SpanLabel) {
            return ((SpanLabel) c).getText();
        }
        if (c instanceof Label) {
            return ((Label) c).getText();
        }
        if (c instanceof TextArea) {
            return ((TextArea) c).getText();
        }
        return null;
    }

    /// A small popover at `x, y` with a question field; Enter or Ask sends it.
    private void askAbout(final Map<String, Object> element, int x, int y) {
        closeCallout();
        String name = Data.s(element, "label", Data.s(element, "text", "this view"));
        if (name.length() > 80) {
            name = name.substring(0, 77) + "...";
        }
        final TextArea q = new TextArea("", 6, 60);
        q.setHint("What would you like to know?");
        q.setName("Question");
        Container body = BoxLayout.encloseY(new SpanLabel("About: " + name.trim(), "VizMeta"), q);
        if (!isListening()) {
            body.add(new SpanLabel("No assistant is listening yet. Ask your coding assistant in this project to "
                    + "\"listen to the Code Visualizer\"; the question waits for it.", "VizMeta"));
        }
        Theme.applyScale(body);
        // A span label asks for its whole text on one line; held to the question's
        // width it wraps instead of stretching the window past the screen.
        int w = q.getPreferredW();
        for (int i = 0; i < body.getComponentCount(); i++) {
            Component c = body.getComponentAt(i);
            if (c instanceof SpanLabel) {
                c.setPreferredW(w);
            }
        }
        Command send = new Command("Ask");
        Command cancel = new Command("Cancel");
        Dialog d = new Dialog("Ask the Assistant", new BorderLayout());
        d.add(BorderLayout.CENTER, body);
        d.placeButtonCommands(new Command[]{cancel, send});
        // Cmd-Enter (Ctrl-Enter) in the question sends it.
        d.setDefaultCommand(send);
        Command r = d.showDialog();
        String text = q.getText().trim();
        if (r == send && text.length() > 0) {
            submit(element, text);
        }
    }

    /// Queues `text` as a question about `element` for the listening assistant.
    String submit(Map<String, Object> element, String text) {
        Map<String, Object> question = new LinkedHashMap<String, Object>();
        String id = "q" + nextId++;
        question.put("id", id);
        question.put("question", text);
        question.put("element", element);
        Place p = app.current();
        if (p != null) {
            question.put("view", p.kind);
            question.put("target", p.arg);
            question.put("title", p.title);
            if (p.line > 0 && !p.removed) {
                question.put("viewLine", Integer.valueOf(p.line));
            }
        }
        pending.add(question);
        asked.put(id, question);
        working(isListening() ? "Asking the assistant..." : "Waiting for an assistant to connect...");
        return id;
    }

    /// Shows that a question is out until the assistant answers it.
    ///
    /// A status with a spinner, not a note: the answer can take a while, and a window that
    /// shows nothing after Ask reads as a button that did not work.
    private void working(String message) {
        working = true;
        app.setWorking(message + "  (click to hide)", true, this::doneWorking);
        if (!isListening()) {
            // Nobody is connected: after a while say how to connect one rather than spin.
            UITimer.timer(20000, false, app.form(), () -> {
                if (working && !isListening()) {
                    app.setWorking("No assistant connected: ask your coding assistant in this project to "
                            + "\"listen to the Code Visualizer\". Your question is waiting.  (click to hide)", false,
                            this::doneWorking);
                }
            });
        }
    }

    private void doneWorking() {
        working = false;
        app.setWorking(null, false, null);
    }

    /// Whether an explanation is showing.
    boolean isExplaining() {
        return callout != null;
    }

    // ------------------------------------------------------------------ the assistant's side

    /// Marks an assistant as listening and hands it the oldest unanswered question, or null.
    Map<String, Object> take() {
        listenerSeen = System.currentTimeMillis();
        if (pending.isEmpty()) {
            return null;
        }
        final Map<String, Object> q = pending.remove(0);
        inFlight.add(q);
        // The question is in the assistant's hands now; say so instead of still waiting.
        CN.callSerially(() -> {
            working("The assistant is working on your question...");
            UITimer.timer(ANSWER_MS, false, app.form(), () -> {
                if (inFlight.remove(q)) {
                    // Taken and never answered: the listen reply was lost or the assistant
                    // gave up. Queue it again rather than leave it gone.
                    pending.add(0, q);
                    app.setWorking("The assistant did not answer. Your question is waiting for the next one."
                            + "  (click to hide)", false, this::doneWorking);
                }
            });
        });
        return q;
    }

    boolean isListening() {
        return listenerSeen > 0 && System.currentTimeMillis() - listenerSeen < LISTENING_MS;
    }

    /// Shows an explanation: `text` at the element of question `questionId` (or at
    /// `anchor`), then each of `steps` in turn, and `diagram` under the text.
    String explain(Map<String, Object> spec) {
        Map<String, Object> q = asked.get(Data.s(spec, "questionId", ""));
        if (q != null) {
            // Answered, however late: no longer out, and not to be handed out again.
            inFlight.remove(q);
            pending.remove(q);
        }
        // Other questions may still be waiting or out; the spinner stays for them.
        if (inFlight.isEmpty() && pending.isEmpty()) {
            doneWorking();
        }
        Map<String, Object> fallback = q == null ? Data.map(spec, "anchor") : Data.map(q, "element");
        final List<Map<String, Object>> cards = new ArrayList<Map<String, Object>>();
        Map<String, Object> first = new LinkedHashMap<String, Object>();
        first.put("text", Data.s(spec, "text", ""));
        if (fallback != null) {
            first.putAll(anchorOf(fallback));
        }
        if (spec.get("diagram") instanceof Map) {
            first.put("diagram", spec.get("diagram"));
        }
        cards.add(first);
        for (Map<String, Object> s : Data.maps(spec, "steps")) {
            Map<String, Object> card = new LinkedHashMap<String, Object>(s);
            if (!card.containsKey("node") && !card.containsKey("line") && fallback != null) {
                card.putAll(anchorOf(fallback));
            }
            cards.add(card);
        }
        app.setStatusNote(null);
        show(cards, 0);
        return cards.size() == 1 ? "shown" : "shown with " + (cards.size() - 1) + " steps";
    }

    private static Map<String, Object> anchorOf(Map<String, Object> element) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        if (element.get("node") != null) {
            a.put("node", element.get("node"));
        } else if (element.get("line") != null) {
            a.put("line", element.get("line"));
        }
        return a;
    }

    private void show(final List<Map<String, Object>> cards, final int index) {
        closeCallout();
        final Map<String, Object> card = cards.get(index);
        final Rectangle at = locate(card);
        InteractionDialog d = new InteractionDialog(new BorderLayout());
        d.setUIID("VizCallout");
        d.setDialogUIID("VizCalloutBody");
        Container body = new Container(BoxLayout.y());
        if (cards.size() > 1) {
            body.add(new Label(index == 0 ? "THE ASSISTANT" : "STEP " + index + " OF " + (cards.size() - 1),
                    "VizSection"));
        }
        body.add(new SpanLabel(Data.s(card, "text", ""), "VizDetailText"));
        if (card.get("diagram") instanceof Map) {
            body.add(diagram(Data.map(card, "diagram")));
        }
        Container nav = new Container(new FlowLayout(Component.RIGHT));
        if (index > 0) {
            Button back = new Button("Back", "VizAction");
            back.addActionListener(e -> show(cards, index - 1));
            nav.add(back);
        }
        if (index < cards.size() - 1) {
            Button next = new Button(index == 0 ? "Walk Through" : "Next", "VizAction");
            next.addActionListener(e -> show(cards, index + 1));
            nav.add(next);
        }
        Button close = new Button("Close", "VizAction");
        close.addActionListener(e -> closeCallout());
        nav.add(close);
        body.add(nav);
        d.add(BorderLayout.CENTER, body);
        Theme.applyScale(d);
        callout = d;
        if (at != null) {
            d.showPopupDialog(at);
        } else {
            Form f = CN.getCurrentForm();
            d.showPopupDialog(new Rectangle(f.getWidth() / 2, f.getHeight() / 3, 1, 1));
        }
    }

    void closeCallout() {
        if (callout != null) {
            callout.dispose();
            callout = null;
        }
    }

    /// Moves to and pulses the card's node or line, and answers its bounds on screen.
    private Rectangle locate(Map<String, Object> card) {
        Component center = app.getCurrentCenter();
        if (center == null) {
            return null;
        }
        String node = Data.s(card, "node");
        if (node != null) {
            List<NodeGraph> graphs = new ArrayList<NodeGraph>();
            collect(center, NodeGraph.class, graphs);
            for (final NodeGraph g : graphs) {
                final GraphNode n = g.getModel().getNode(node);
                if (n != null) {
                    g.centerOn(n);
                    pulse(g, n);
                    int x = g.getAbsoluteX() + g.worldToScreenX(n.getX());
                    int y = g.getAbsoluteY() + g.worldToScreenY(n.getY());
                    return new Rectangle(x, y, Math.max(1, g.worldToScreenLength(n.getWidth())),
                            Math.max(1, g.worldToScreenLength(n.getHeight())));
                }
            }
        }
        int line = Data.i(card, "line", 0);
        if (line > 0) {
            List<DiffView> views = new ArrayList<DiffView>();
            collect(center, DiffView.class, views);
            for (DiffView v : views) {
                if (v.textOf(line) != null) {
                    v.focus(line, line);
                    v.scrollToFocus();
                    return v.rowBounds(line);
                }
            }
        }
        return null;
    }

    private static void pulse(final NodeGraph g, final GraphNode n) {
        final int[] left = {PULSES};
        final UITimer[] t = new UITimer[1];
        t[0] = UITimer.timer(220, true, CN.getCurrentForm(), () -> {
            left[0]--;
            if (left[0] % 2 == 0) {
                g.select(n);
            } else {
                g.select(null);
            }
            if (left[0] <= 0) {
                g.select(n);
                t[0].cancel();
            }
        });
    }

    /// A small diagram of the assistant's own: `nodes` of `{id, label, style}` and `edges`
    /// of `{from, to, label}`, left to right.
    private Component diagram(Map<String, Object> spec) {
        DefaultGraphModel model = new DefaultGraphModel();
        for (Map<String, Object> n : Data.maps(spec, "nodes")) {
            String label = Data.s(n, "label", Data.s(n, "id", "?"));
            GraphNode g = new GraphNode(Data.s(n, "id", label), Data.shortName(label, 34));
            g.setSize(220, 56);
            g.setStyleKey(Data.s(n, "style", "plain"));
            Diagrams.tip(g, label);
            model.addNode(g);
        }
        int k = 0;
        for (Map<String, Object> e : Data.maps(spec, "edges")) {
            GraphNode from = model.getNode(Data.s(e, "from", ""));
            GraphNode to = model.getNode(Data.s(e, "to", ""));
            if (from != null && to != null) {
                GraphEdge edge = new GraphEdge("e" + k++, from.getId(), to.getId());
                if (Data.s(e, "label") != null) {
                    edge.setLabel(Data.s(e, "label"));
                }
                model.addEdge(edge);
            }
        }
        LayeredArrangement a = new LayeredArrangement();
        a.setDirection(LayeredArrangement.LEFT_TO_RIGHT);
        a.arrange(model).apply(model);
        final NodeGraph g = Diagrams.fitted(model);
        Container box = new Container(new BorderLayout()) {
            @Override
            protected Dimension calcPreferredSize() {
                return new Dimension(Theme.px(110), Theme.px(55));
            }
        };
        box.add(BorderLayout.CENTER, g);
        return box;
    }

    private static <T> void collect(Component c, Class<T> type, List<T> out) {
        if (type.isInstance(c)) {
            out.add(type.cast(c));
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                collect(k.getComponentAt(i), type, out);
            }
        }
    }
}
