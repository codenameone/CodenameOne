/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.ledge.ui;

import com.codename1.appkit.Net;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.io.Storage;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.ledge.api.GenerateDto;
import com.codenameone.examples.ledge.levels.LevelGenerator;
import com.codenameone.examples.ledge.levels.LevelSketch;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.net.Api;
import com.codenameone.examples.ledge.net.Session;
import com.codenameone.examples.ledge.play.LedgeArt;
import com.codenameone.examples.ledge.play.LedgeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/// The level editor. A level is a sketch -- sixteen rows of characters under a
/// JSON header, the format the shipped levels are written in -- painted with
/// the game's own art, play-tested in the real view, and proven finishable by
/// the same solver the server trusts. A description typed in becomes a level
/// through the server's model; offline, the piece generator makes one.
public final class EditorForm extends Form {
    static final String STORE = "ledge-editor.sketch";
    static final long BUDGET = 20_000_000L;
    static final String TILES = "#=/\\H^~.";
    static final String[] THEMES = {"meadow", "cavern", "foundry", "sky", "forge"};

    private String header;
    private final List<StringBuilder> rows = new ArrayList<StringBuilder>();
    private char brush = '#';
    private boolean painting = true;
    private PlatformWorld world;
    private LedgeArt art;
    private String proof;
    private final Canvas canvas = new Canvas();
    private final com.codename1.components.SpanLabel status = Ui.text("", "EditorStatus");
    private final Container palette = new Container(BoxLayout.x());
    private Button modeButton;
    private Button watchButton;
    private int generation;
    private final java.util.Map<String, Image> icons = new java.util.HashMap<String, Image>();

    private EditorForm(String sketch) {
        super("Level editor", new BorderLayout());
        setName("editor");
        setUIID("Form");
        getToolbar().setUIID("Toolbar");
        getToolbar().getTitleComponent().setUIID("Title");
        setTitle(Ui.caps("Level editor"));
        setScrollable(false);
        Ui.back(this, () -> {
            save();
            Nav.home();
        });
        load(sketch);
        canvas.setName("editorCanvas");
        palette.setScrollableX(true);
        palette.setName("palette");
        buildPalette();

        modeButton = tool(FontImage.MATERIAL_BRUSH, "Paint", "mode", e -> setPainting(!painting));
        Button theme = tool(FontImage.MATERIAL_PALETTE, "World", "theme", e -> nextTheme());
        Button wider = tool(FontImage.MATERIAL_ADD_BOX, "Wider", "wider", e -> widen(10));
        Button surprise = tool(FontImage.MATERIAL_CASINO, "Dice", "surprise", e -> surprise());
        Button ai = tool(FontImage.MATERIAL_AUTO_AWESOME, "Ask AI", "describe", e -> describe());
        Button check = tool(FontImage.MATERIAL_VERIFIED, "Check", "check", e -> check());
        watchButton = tool(FontImage.MATERIAL_SMART_DISPLAY, "Watch", "watch", e -> play(true));
        watchButton.setEnabled(false);
        Button play = tool(FontImage.MATERIAL_PLAY_ARROW, "Play", "playTest", e -> play(false));
        // Eight labelled tools in one row clip their labels on a phone; two
        // rows of four there.
        boolean roomy = CN.getDisplayWidth() >= CN.convertToPixels(100);
        Container actions = new Container(roomy ? new GridLayout(1, 8) : new GridLayout(2, 4));
        actions.addAll(modeButton, theme, wider, surprise, ai, check, watchButton, play);

        status.setName("editorStatus");
        Container south = BoxLayout.encloseY(palette, actions, status);
        south.setUIID("EditorBar");
        add(BorderLayout.CENTER, canvas);
        add(BorderLayout.SOUTH, south);
        rebuild();
        say("Paint with the brushes; Check proves the level can be won");
    }

    /// Opens the editor on the level left in it last time, or a fresh one.
    public static void open() {
        String saved = null;
        try {
            Object o = Storage.getInstance().readObject(STORE);
            saved = o instanceof String ? (String) o : null;
        } catch (RuntimeException e) {
            saved = null;
        }
        new EditorForm(saved != null ? saved : blank()).show();
    }

    /// A short field of grass with the start and the goal on it.
    static String blank() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"name\": \"My level\", \"theme\": \"meadow\", \"par\": 45, \"health\": 3, \"tuning\": {\"maxJumps\": 2},\n ")
                .append("\"abilities\": [\"move\", \"jump\", \"crouch\", \"dash\", \"walljump\", \"ladder\"]}\n---\n");
        int width = 60;
        for (int r = 0; r < LevelGenerator.ROWS; r++) {
            for (int c = 0; c < width; c++) {
                char ch = '.';
                if (r >= LevelGenerator.ROWS - 2) {
                    ch = '#';
                } else if (r == LevelGenerator.ROWS - 3 && c == 2) {
                    ch = 'S';
                } else if (r == LevelGenerator.ROWS - 3 && c == width - 4) {
                    ch = 'X';
                }
                sb.append(ch);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private void load(String sketch) {
        String text = sketch.replace("\r\n", "\n");
        int cut = text.indexOf("\n---\n");
        if (cut < 0) {
            text = blank();
            cut = text.indexOf("\n---\n");
        }
        header = text.substring(0, cut);
        rows.clear();
        String body = text.substring(cut + 5);
        int start = 0;
        while (start < body.length() && rows.size() < LevelGenerator.ROWS) {
            int nl = body.indexOf('\n', start);
            rows.add(new StringBuilder(nl < 0 ? body.substring(start) : body.substring(start, nl)));
            start = nl < 0 ? body.length() : nl + 1;
        }
        int width = 0;
        for (StringBuilder r : rows) {
            width = Math.max(width, r.length());
        }
        while (rows.size() < LevelGenerator.ROWS) {
            rows.add(new StringBuilder());
        }
        for (StringBuilder r : rows) {
            while (r.length() < width) {
                r.append('.');
            }
        }
        proof = null;
        if (watchButton != null) {
            watchButton.setEnabled(false);
        }
        canvas.scroll = 0;
    }

    /// The sketch as text.
    String sketch() {
        StringBuilder sb = new StringBuilder(header).append("\n---\n");
        for (StringBuilder r : rows) {
            sb.append(r).append('\n');
        }
        return sb.toString();
    }

    String theme() {
        String key = "\"theme\": \"";
        int at = header.indexOf(key);
        if (at < 0) {
            return "meadow";
        }
        int end = header.indexOf('"', at + key.length());
        String t = end < 0 ? "meadow" : header.substring(at + key.length(), end);
        for (String known : THEMES) {
            if (known.equals(t)) {
                return t;
            }
        }
        return "meadow";
    }

    private void nextTheme() {
        String now = theme();
        int i = 0;
        while (i < THEMES.length && !THEMES[i].equals(now)) {
            i++;
        }
        String next = THEMES[(i + 1) % THEMES.length];
        String key = "\"theme\": \"";
        int at = header.indexOf(key);
        if (at < 0) {
            header = header.substring(0, 1) + key + next + "\", " + header.substring(1);
        } else {
            int end = header.indexOf('"', at + key.length());
            header = header.substring(0, at + key.length()) + next + header.substring(end);
        }
        art = null;
        buildPalette();
        edited();
        say("World: " + Ui.caps(next) + ("sky".equals(next) ? " (2.5D)" : ""));
    }

    private void setPainting(boolean on) {
        painting = on;
        modeButton.setText(on ? "Paint" : "Pan");
        FontImage.setMaterialIcon(modeButton, on ? FontImage.MATERIAL_BRUSH : FontImage.MATERIAL_PAN_TOOL, 3.5f);
        modeButton.getParent().revalidate();
    }

    private void widen(int cols) {
        for (int r = 0; r < rows.size(); r++) {
            StringBuilder row = rows.get(r);
            char fill = r >= rows.size() - 2 ? '#' : '.';
            for (int i = 0; i < cols; i++) {
                row.append(fill);
            }
        }
        edited();
    }

    /// Puts the brush at a cell. Only one start and one goal may exist, so
    /// painting either moves it.
    void put(int c, int r) {
        if (r < 0 || r >= rows.size() || c < 0 || c >= rows.get(r).length() || rows.get(r).charAt(c) == brush) {
            return;
        }
        if (brush == 'S' || brush == 'X') {
            for (StringBuilder row : rows) {
                for (int i = 0; i < row.length(); i++) {
                    if (row.charAt(i) == brush) {
                        row.setCharAt(i, '.');
                    }
                }
            }
        }
        rows.get(r).setCharAt(c, brush);
        edited();
    }

    private void edited() {
        proof = null;
        watchButton.setEnabled(false);
        rebuild();
        canvas.repaint();
    }

    /// Recompiles the sketch into a world for drawing. A sketch the compiler
    /// refuses keeps the last world on screen and says why.
    private void rebuild() {
        try {
            world = LevelData.parse(LevelSketch.compile(sketch())).createWorld(7);
        } catch (RuntimeException e) {
            say("Not a level yet: " + e.getMessage());
        }
    }

    private LedgeArt art() {
        if (art == null) {
            art = new LedgeArt(theme());
        }
        return art;
    }

    private void buildPalette() {
        palette.removeAll();
        String all = TILES + LevelSketch.THINGS;
        for (int i = 0; i < all.length(); i++) {
            final char ch = all.charAt(i);
            Button b = new Button("", ch == brush ? "BrushOn" : "Brush");
            b.setName("brush-" + (int) ch);
            Image icon = icon(ch);
            if (icon != null) {
                b.setIcon(icon);
            } else if (ch == '.') {
                FontImage.setMaterialIcon(b, FontImage.MATERIAL_BACKSPACE, Ui.iconMm(4.5f));
            } else {
                b.setText(String.valueOf(ch));
            }
            b.addActionListener(e -> {
                brush = ch;
                setPainting(true);
                for (int k = 0; k < palette.getComponentCount(); k++) {
                    Component other = palette.getComponentAt(k);
                    other.setUIID(other == b ? "BrushOn" : "Brush");
                }
                palette.repaint();
            });
            palette.add(b);
        }
        palette.revalidate();
    }

    /// A brush's picture: the game's art for that tile, or for the thing the
    /// letter places, read out of a one-cell level holding just it.
    private Image icon(char ch) {
        String key = theme() + ch;
        if (!icons.containsKey(key)) {
            icons.put(key, drawIcon(ch));
        }
        return icons.get(key);
    }

    private Image drawIcon(char ch) {
        int size = Ui.mm(7);
        Image img = null;
        LedgeArt a = art();
        int t = TILES.indexOf(ch);
        if (t >= 0) {
            int[] cells = {1, 25, 16, 17, 26, 27, 29};
            img = t < cells.length ? a.cell(cells[t]) : null;
        } else {
            try {
                StringBuilder sb = new StringBuilder(header).append("\n---\n");
                String marks = ch == 'S' ? "S...X" : ch == 'X' ? "S...X" : "S." + ch + ".X";
                // A full-height level: a tall thing such as a gate reaches
                // up from its cell, and in a four-row probe it reached past
                // the top and the level was refused.
                for (int r = 0; r < 13; r++) {
                    sb.append("......\n");
                }
                sb.append(marks).append(".\n######\n######\n");
                PlatformWorld w = LevelData.parse(LevelSketch.compile(sb.toString())).createWorld(1);
                if (ch == 'S') {
                    img = a.sheet(w.getPlayer()).getFrame(0);
                } else if (ch == 'X') {
                    img = a.goal(1, 1, 0);
                } else {
                    for (LevelEntity e : w.getEntities()) {
                        Image ei = a.entity(e, 0);
                        if (ei != null) {
                            img = ei;
                            break;
                        }
                    }
                    if (img == null) {
                        for (Actor actor : w.getActors()) {
                            if (actor != w.getPlayer()) {
                                img = a.sheet(actor).getFrame(0);
                                break;
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                com.codename1.io.Log.p("Editor: no icon for '" + ch + "': " + e);
                img = null;
            }
        }
        return img == null ? null : img.scaled(size, size);
    }

    private Button tool(char icon, String text, String name, com.codename1.ui.events.ActionListener<com.codename1.ui.events.ActionEvent> go) {
        Button b = new Button(text, "EditorTool");
        b.setName(name);
        b.setTextPosition(Component.BOTTOM);
        FontImage.setMaterialIcon(b, icon, 3.5f);
        b.addActionListener(go);
        return b;
    }

    void say(String text) {
        status.setText(text);
        if (status.getParent() != null) {
            status.getParent().revalidate();
        }
    }

    /// Runs the solver off the EDT; a later edit makes its answer stale, and a
    /// stale answer is dropped.
    private void check() {
        final String sk = sketch();
        final int mine = ++generation;
        say("Looking for a way through...");
        CN.startThread(() -> {
            final InputLog run = LevelGenerator.check(sk, BUDGET);
            CN.callSerially(() -> {
                if (mine != generation || !sk.equals(sketch())) {
                    return;
                }
                if (run == null) {
                    say("No way through was found; open a gap or lower a wall");
                    return;
                }
                proof = run.encode();
                watchButton.setEnabled(true);
                say("It can be won: " + Scoring.time(run.length()) + " for the solver. Watch shows how");
            });
        }, "solver").start();
    }

    private void play(boolean watch) {
        save();
        LevelData level;
        try {
            level = LevelData.parse(LevelSketch.compile(sketch()));
        } catch (RuntimeException e) {
            say("Not a level yet: " + e.getMessage());
            return;
        }
        final String keep = sketch();
        LedgeView view = new LedgeView(level, theme(), "sky".equals(theme()), 7);
        if (watch && proof != null) {
            view.setAutopilot(proof);
        }
        PlayForm.test(view, watch ? "The solver's run" : "Play-test", () -> new EditorForm(keep).showBack()).show();
    }

    private void surprise() {
        generateOffline("", new Random().nextInt(1 << 30));
    }

    private void generateOffline(final String words, final long seed) {
        final int mine = ++generation;
        say("Building a level...");
        CN.startThread(() -> {
            final String sk = LevelGenerator.solvable(words, seed, BUDGET);
            CN.callSerially(() -> {
                if (mine != generation) {
                    return;
                }
                if (sk == null) {
                    say("Nothing finishable came out of that; try again");
                    return;
                }
                adopt(sk, "A new level, already proven finishable");
            });
        }, "generator").start();
    }

    private void adopt(String sk, String message) {
        load(sk);
        art = null;
        buildPalette();
        rebuild();
        canvas.repaint();
        save();
        say(message);
    }

    private void describe() {
        final TextField field = new TextField("", "A long cave with ladders and spikes", 40, TextField.ANY);
        field.setName("describeField");
        // Built by hand rather than with Dialog.show(title, component, ...),
        // which gave the field no height: the request was typed into a
        // field nobody could see.
        final Dialog dialog = new Dialog("Describe a level", new BorderLayout());
        field.setUIID("TextField");
        Dimension pref = field.getPreferredSize();
        field.setPreferredH(Math.max(pref.getHeight(), CN.convertToPixels(9)));
        final boolean[] made = new boolean[1];
        Button make = new Button("Make it", "DialogAction");
        make.setName("describeMake");
        make.addActionListener(e -> {
            made[0] = true;
            dialog.dispose();
        });
        Button cancel = new Button("Cancel", "DialogAction");
        cancel.addActionListener(e -> dialog.dispose());
        dialog.add(BorderLayout.CENTER, BoxLayout.encloseY(
                new com.codename1.components.SpanLabel("Say what to build; the solver proves it before you get it.", "DialogBody"), field));
        dialog.add(BorderLayout.SOUTH, GridLayout.encloseIn(2, cancel, make));
        // Margins rather than show(): a packed dialog shrinks to the title
        // and clips both actions on a phone.
        int side = CN.getDisplayWidth() / 12;
        int h = dialog.getDialogComponent().getPreferredH() + dialog.getTitleComponent().getPreferredH()
                + CN.convertToPixels(14);
        int top = Math.max(0, (CN.getDisplayHeight() - h) / 2);
        dialog.show(top, top, side, side);
        if (!made[0]) {
            return;
        }
        final String words = field.getText();
        final long seed = new Random().nextInt(1 << 30);
        if (Session.user() == null) {
            generateOffline(words, seed);
            return;
        }
        final int mine = ++generation;
        say("Asking for a level...");
        Api.levels().generate(new GenerateDto(words, seed), Net.to(dto -> Ui.later(() -> {
            if (mine == generation) {
                adopt(dto.sketch(), dto.note() != null ? dto.note()
                        : "ai".equals(dto.source()) ? "Drawn by the model and proven finishable"
                        : "Built from your words and proven finishable");
            }
        }), (status, message) -> Ui.later(() -> {
            if (mine == generation) {
                generateOffline(words, seed);
            }
        })));
    }

    private void save() {
        Storage.getInstance().writeObject(STORE, sketch());
    }

    /// The level, drawn cell by cell with the world's art; drag to paint or
    /// pan.
    final class Canvas extends Component {
        int scroll;
        private int lastX;

        Canvas() {
            setFocusable(true);
            setUIID("EditorCanvas");
        }

        int cell() {
            return Math.max(8, getHeight() / LevelGenerator.ROWS);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.getDisplayWidth(), CN.convertToPixels(6) * LevelGenerator.ROWS);
        }

        @Override
        public void paint(Graphics g) {
            int x0 = getX();
            int y0 = getY();
            int ts = cell();
            g.setColor(sky());
            g.fillRect(x0, y0, getWidth(), getHeight());
            int cols = rows.isEmpty() ? 0 : rows.get(0).length();
            int first = Math.max(0, scroll / ts);
            int last = Math.min(cols - 1, (scroll + getWidth()) / ts + 1);
            LedgeArt a = art();
            TileGrid grid = world == null ? null : world.getGrid();
            g.setColor(0x26ffffff & 0xffffff);
            g.setAlpha(40);
            for (int c = first; c <= last; c++) {
                g.drawLine(x0 + c * ts - scroll, y0, x0 + c * ts - scroll, y0 + ts * LevelGenerator.ROWS);
            }
            for (int r = 0; r <= LevelGenerator.ROWS; r++) {
                g.drawLine(x0, y0 + r * ts, x0 + getWidth(), y0 + r * ts);
            }
            g.setAlpha(255);
            if (grid != null) {
                for (int r = 0; r < grid.getRows(); r++) {
                    for (int c = first; c <= last && c < grid.getCols(); c++) {
                        Image img = a.tile(grid, c, r);
                        if (img != null) {
                            g.drawImage(img, x0 + c * ts - scroll, y0 + r * ts, ts, ts);
                        }
                    }
                }
                double k = ts / (double) (grid.getTileSize() >> 16);
                int[] goal = world.getGoal();
                Image gi = a.goal(goal[2], goal[3], 0);
                if (gi != null) {
                    sprite(g, gi, goal[0], goal[1], goal[2], goal[3], k);
                }
                for (LevelEntity e : world.getEntities()) {
                    Image ei = a.entity(e, 0);
                    if (ei != null) {
                        sprite(g, ei, e.x, e.y, e.w, e.h, k);
                    }
                }
                for (Actor actor : world.getActors()) {
                    com.codename1.gaming.platformer.Body b = actor.getBody();
                    sprite(g, a.sheet(actor).getFrame(0), b.x, b.y, b.w, b.h, k);
                }
            }
        }

        /// Draws art over a fixed-point box: as wide as it is tall, standing on
        /// the box's bottom edge and centred on it, as the game draws it.
        private void sprite(Graphics g, Image img, int fx, int fy, int fw, int fh, double k) {
            double w = (fw >> 16) * k;
            double h = (fh >> 16) * k;
            double size = Math.max(w, h) * 1.15;
            int x = (int) (getX() + (fx >> 16) * k + w / 2 - size / 2) - scroll;
            int y = (int) (getY() + (fy >> 16) * k + h - size);
            g.drawImage(img, x, y, (int) size, (int) size);
        }

        private int sky() {
            String t = theme();
            if ("cavern".equals(t)) {
                return 0x2b2540;
            }
            if ("foundry".equals(t)) {
                return 0x3a3236;
            }
            if ("forge".equals(t)) {
                return 0x40201c;
            }
            if ("sky".equals(t)) {
                return 0x9fd4f2;
            }
            return 0xa8dcf0;
        }

        private void touch(int x, int y) {
            int ts = cell();
            put((x - getAbsoluteX() + scroll) / ts, (y - getAbsoluteY()) / ts);
        }

        @Override
        public void pointerPressed(int x, int y) {
            lastX = x;
            if (painting) {
                touch(x, y);
            }
        }

        @Override
        public void pointerDragged(int x, int y) {
            if (painting) {
                touch(x, y);
            } else {
                int cols = rows.isEmpty() ? 0 : rows.get(0).length();
                int max = Math.max(0, cols * cell() - getWidth());
                scroll = Math.max(0, Math.min(max, scroll + lastX - x));
                lastX = x;
                repaint();
            }
        }
    }
}
