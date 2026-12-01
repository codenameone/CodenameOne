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
package com.codenameone.examples.gallery.workshop;

import com.codename1.components.SpanLabel;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.Solver;
import com.codename1.gaming.platformer.TiledImport;
import com.codename1.gaming.platformer.view.PlatformModels;
import com.codename1.gaming.platformer.view.SheetImport;
import com.codename1.gpu.GltfScene;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Tabs;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameView;
import com.codenameone.examples.gallery.Games;
import com.codenameone.examples.gallery.GalleryForm;
import com.codenameone.examples.gallery.Res;
import com.codenameone.examples.gallery.cliffside.Cliffside;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The engine's tools at work, one page each, every page live: a sprite
/// sheet from Aseprite becoming an animated character, a map drawn in Tiled
/// becoming a level the solver then plays, a glTF model standing in for a
/// sprite, a level with no art at all drawn by `ProceduralArt`, one recorded
/// run drawn in 2D and in 2.5D side by side, and a race against a ghost.
public final class WorkshopForm {
    /// Page names, in order; tests select pages by these.
    public static final String[] PAGES = {"sheet", "tiled", "gltf", "code", "compare", "ghost"};
    private static final String[] TITLES = {"Sheet", "Tiled", "glTF", "Code", "2.5D", "Ghost"};

    /// A small room with a ledge, to watch a character move about in.
    private static final String ROOM = "{\"name\":\"Room\",\"tileSize\":16,\"tiles\":["
            + "\"######################\","
            + "\"#....................#\","
            + "\"#....................#\","
            + "\"#....................#\","
            + "\"#.......=====........#\","
            + "\"#....................#\","
            + "\"#....................#\","
            + "\"#....................#\","
            + "\"######################\"],"
            + "\"spawn\":[4,7],\"goal\":[19,1,1,1],\"abilities\":[\"move\",\"jump\",\"crouch\"]}";

    /// The art-in-code room: every kind of tile ProceduralArt draws --
    /// ground, slopes, a one-way ledge, a ladder, spikes -- and coins.
    private static final String SHOWCASE = "{\"name\":\"Showcase\",\"tileSize\":16,\"tiles\":["
            + "\"##############################\","
            + "\"#............................#\","
            + "\"#............................#\","
            + "\"#.....====.........H.........#\","
            + "\"#..................H.........#\","
            + "\"#..................H.........#\","
            + "\"#........../##\\....H.........#\","
            + "\"#........./####\\...H...^^^...#\","
            + "\"##############################\"],"
            + "\"spawn\":[3,7],\"goal\":[27,1,1,1],\"abilities\":[\"move\",\"jump\",\"crouch\"],"
            + "\"entities\":[{\"type\":\"coin\",\"at\":[12,4]},{\"type\":\"coin\",\"at\":[23,5]},"
            + "{\"type\":\"coin\",\"at\":[24,4]},{\"type\":\"coin\",\"at\":[25,5]},"
            + "{\"type\":\"coin\",\"at\":[7,2]}]}";

    /// Paces the showcase room end to end, jumping the spikes both ways.
    static int pace(GameView v, int[] state) {
        com.codename1.gaming.platformer.Actor p = v.getWorld().getPlayer();
        if (p == null) {
            return 0;
        }
        com.codename1.gaming.platformer.Body b = p.getBody();
        int col = ((b.x + b.w / 2) >> 16) / 16;
        if (state[0] == 0 && col >= 27) {
            state[0] = 1;
        } else if (state[0] == 1 && col <= 2) {
            state[0] = 0;
        }
        boolean right = state[0] == 0;
        if (state[1] > 0) {
            state[1]--;
        } else if (right ? col == 21 : col == 27) {
            state[1] = 20;
        }
        return (right ? Input.RIGHT : Input.LEFT) | (state[1] > 0 ? Input.JUMP : 0);
    }

    private WorkshopForm() {
    }

    /// Opens the Workshop on its first page.
    public static void show() {
        new Workshop().form.show();
    }

    /// Walks, runs, jumps, crouches and comes back, round and round.
    static int tour(int tick) {
        int t = tick % 600;
        if (t < 80) {
            return Input.RIGHT;
        }
        if (t < 130) {
            return Input.RIGHT | Input.RUN;
        }
        if (t >= 160 && t < 178) {
            return Input.JUMP;
        }
        if (t >= 230 && t < 270) {
            return Input.DOWN;
        }
        if (t >= 300 && t < 380) {
            return Input.LEFT;
        }
        if (t >= 380 && t < 430) {
            return Input.LEFT | Input.RUN;
        }
        if (t >= 430 && t < 448) {
            return Input.LEFT | Input.JUMP;
        }
        if (t >= 448 && t < 500) {
            return Input.LEFT;
        }
        return 0;
    }

    static String state(GameView v) {
        Actor p = v.getWorld().getPlayer();
        return p == null ? "" : p.getState().name();
    }

    /// One open Workshop: its pages and the views running in them.
    static final class Workshop implements GameView.Host {
        final Form form;
        final Tabs tabs = new Tabs();
        final Container[] stages = new Container[PAGES.length];
        final List<GameView> running = new ArrayList<GameView>();
        int current = -1;

        Workshop() {
            form = new Form("Workshop", new BorderLayout());
            form.setName("workshop");
            form.setUIID("GalleryForm");
            form.setScrollable(false);
            form.getToolbar().setBackCommand("", e -> close());
            for (int i = 0; i < PAGES.length; i++) {
                stages[i] = new Container(new BorderLayout());
                stages[i].setName("page-" + PAGES[i]);
                tabs.addTab(TITLES[i], stages[i]);
            }
            // A selected tab whose label does not fit scrolls it like a
            // ticker, which on a phone slid the title out of sight.
            for (int i = 0; i < tabs.getTabCount(); i++) {
                Component tab = tabs.getTabsContainer().getComponentAt(i);
                if (tab instanceof Label) {
                    ((Label) tab).setTickerEnabled(false);
                }
            }
            tabs.setName("workshopTabs");
            tabs.setSwipeActivated(false);
            tabs.addSelectionListener((was, now) -> open(now));
            form.add(BorderLayout.CENTER, tabs);
            form.addShowListener(e -> {
                if (current < 0) {
                    // After the first layout: text measured before the page has
                    // a width wraps to one line and loses the rest.
                    CN.callSerially(() -> open(0));
                }
            });
        }

        void close() {
            stopAll();
            GalleryForm.show();
        }

        void stopAll() {
            for (int i = 0; i < running.size(); i++) {
                running.get(i).stop();
            }
            running.clear();
        }

        /// Builds page `i` afresh and starts its views; the others stop.
        void open(int i) {
            stopAll();
            for (int k = 0; k < stages.length; k++) {
                stages[k].removeAll();
            }
            current = i;
            Container page = stages[i];
            switch (i) {
                case 0:
                    sheet(page);
                    break;
                case 1:
                    tiled(page);
                    break;
                case 2:
                    gltf(page);
                    break;
                case 3:
                    code(page);
                    break;
                case 4:
                    compare(page);
                    break;
                default:
                    ghost(page);
                    break;
            }
            form.revalidate();
            for (int k = 0; k < running.size(); k++) {
                running.get(k).start();
            }
        }

        @Override
        public void hudChanged(GameView view) {
            Object hud = view.getClientProperty("hud");
            if (hud instanceof Label) {
                Label l = (Label) hud;
                String text = view.getGame().hud(view.getWorld());
                if (!text.equals(l.getText())) {
                    l.setText(text);
                    // The bar sizes to its text: lay it out again or a longer
                    // line is cut short.
                    l.getParent().getParent().revalidateLater();
                }
            }
        }

        @Override
        public void finished(GameView view) {
            // Every page loops: the run ends, the page starts again.
            if (view.getClientProperty("follower") != null) {
                return;
            }
            final int page = current;
            CN.setTimeout(1500, () -> {
                if (current == page && form == CN.getCurrentForm()) {
                    open(page);
                }
            });
        }

        /// A view with a HUD line over it.
        Container stage(Game g, String label) {
            GameView v = new GameView(g, 1);
            v.setHost(this);
            v.setName("stage-" + g.id());
            running.add(v);
            return over(v, label);
        }

        Container over(GameView v, String label) {
            Container c = new Container(new LayeredLayout());
            c.add(v);
            Container top = new Container(BoxLayout.y(), "HudBar");
            if (label != null) {
                top.add(new Label(label, "HudTitle"));
            }
            Label hud = new Label(v.getGame().hud(v.getWorld()), "HudText");
            v.putClientProperty("hud", hud);
            top.add(hud);
            c.add(top);
            ((LayeredLayout) c.getLayout()).setInsets(top, "1mm auto auto 1mm");
            return c;
        }

        /// Lays a page out: what it shows, the source it came from, the
        /// live result. Wide screens put the source beside the result.
        void page(Container page, String heading, String text, Component source, Component result) {
            Container head = BoxLayout.encloseY(new Label(heading, "CardTitle"), new SpanLabel(text, "CardText"));
            head.setUIID("WorkshopHead");
            page.add(BorderLayout.NORTH, head);
            boolean wide = CN.getDisplayWidth() > CN.getDisplayHeight();
            Container body = new Container(new BorderLayout());
            if (source != null) {
                source.setUIID("WorkshopSource");
                // Wide: a fixed third of the width, since the source's own
                // preferred width (a long line of text) would squeeze the
                // stage out. Tall: at most a quarter of the height, scrolling, so
                // the stage keeps the rest.
                final boolean across = wide;
                Container side = new Container(BoxLayout.y()) {
                    @Override
                    protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                        com.codename1.ui.geom.Dimension d = super.calcPreferredSize();
                        return across
                                ? new com.codename1.ui.geom.Dimension(CN.getDisplayWidth() / 3, d.getHeight())
                                : new com.codename1.ui.geom.Dimension(d.getWidth(),
                                        Math.min(d.getHeight(), CN.getDisplayHeight() / 4));
                    }
                };
                side.setScrollableY(true);
                side.add(source);
                body.add(wide ? BorderLayout.WEST : BorderLayout.SOUTH, side);
            }
            body.add(BorderLayout.CENTER, result);
            page.add(BorderLayout.CENTER, body);
        }

        // ---- the pages ----

        void sheet(Container page) {
            Image img = Res.image("hd_hero");
            String json = Res.text("/hd_hero.json");
            SheetImport imp = SheetImport.read(img, json);
            StringBuilder tags = new StringBuilder();
            for (Map.Entry<String, ?> e : imp.getClips().entrySet()) {
                tags.append(tags.length() == 0 ? "" : ", ").append(e.getKey());
            }
            Container src = BoxLayout.encloseY(new Label("hd_hero.png + hd_hero.json", "Mono"),
                    new Label(img.scaledHeight(CN.convertToPixels(18))),
                    new SpanLabel("Aseprite tags: " + tags, "CardText"));
            Stage s = new Stage("ws-sheet", "hd", LevelData.parse(ROOM), null, 7)
                    .script((v, t) -> tour(t))
                    .hud(v -> "state " + state(v));
            page(page, "Import a sprite sheet",
                    "SheetImport reads Aseprite's export. Each tag names the state it animates, "
                    + "so the character moves with no code per animation.",
                    src, stage(s, "SheetImport"));
        }

        void tiled(final Container page) {
            String tmj = Res.text("/ws_map.tmj");
            final LevelData level = LevelData.parse(TiledImport.toLevelJson(tmj));
            StringBuilder rows = new StringBuilder();
            String[] tiles = level.getTiles();
            for (int r = 0; r < tiles.length; r++) {
                rows.append(tiles[r]).append('\n');
            }
            Object ents = level.getJson().get("entities");
            int count = ents instanceof List ? ((List<?>) ents).size() : 0;
            Component src = BoxLayout.encloseY(new Label("ws_map.tmj  (Tiled 1.10)", "Mono"),
                    new SpanLabel("collision, decor and things layers; " + count
                            + " objects read as entities", "CardText"),
                    new SpanLabel(rows.toString(), "MonoSmall"));
            final Container result = new Container(new BorderLayout());
            final Label wait = new Label("The solver is finding a way through the imported map...", "CardText");
            result.add(BorderLayout.CENTER, wait);
            page(page, "Import a Tiled map",
                    "TiledImport reads a map saved by Tiled: tile properties set collision, objects become "
                    + "coins, enemies, the spawn and the goal. The engine's solver then proves it can be finished.",
                    src, result);
            final int mine = current;
            CN.startThread(() -> {
                Solver solver = new Solver(level, 1, 7);
                solver.setMaxTicks(4000);
                final InputLog route = solver.solve(6000000L);
                CN.callSerially(() -> {
                    if (current != mine || route == null) {
                        if (route == null) {
                            wait.setText("The solver found no way through this map.");
                        }
                        return;
                    }
                    final int[] in = route.toArray();
                    Stage s = new Stage("ws-tiled", "hd", level, null, 9)
                            .script((v, t) -> t < in.length ? in[t] : 0)
                            .hud(v -> "solver's route, " + in.length / 60 + "." + (in.length % 60) * 10 / 60 + "s");
                    result.removeAll();
                    result.add(BorderLayout.CENTER, stage(s, "TiledImport + Solver"));
                    result.revalidate();
                    running.get(running.size() - 1).start();
                });
            }, "workshop-solver").start();
        }

        void gltf(Container page) {
            final Cliffside cliff = new Cliffside();
            final PlatformModels models = cliff.models();
            GltfScene knight = cliff.scene("knight");
            byte[] bytes = Res.bytes("/model_knight.glb");
            StringBuilder clips = new StringBuilder();
            int n = knight == null ? 0 : knight.getAnimationCount();
            for (int i = 0; i < n; i++) {
                clips.append(i == 0 ? "" : ", ").append(knight.getAnimation(i).getName());
            }
            Component src = BoxLayout.encloseY(new Label("model_knight.glb", "Mono"),
                    new SpanLabel((bytes == null ? 0 : bytes.length / 1024) + " KB, skinned, " + n
                            + " clips: " + clips, "CardText"));
            Stage s = new Stage("ws-gltf", "cs", LevelData.parse(ROOM), cliff.art(), 6.5)
                    .setup(v -> {
                        v.setDepth(true);
                        v.setDepthLook(40f, 0.32f, 1.6f);
                        cliff.dressDepth(v);
                        v.setModels(models);
                    })
                    .script((v, t) -> tour(t))
                    .hud(v -> {
                        Actor p = v.getWorld().getPlayer();
                        return p == null ? "" : "clip " + models.clip(p);
                    });
            page(page, "Import a glTF model",
                    "PlatformModels draws an actor as a skinned glTF model, turned to face where it moves "
                    + "and cross-fading to the clip its state asks for.",
                    src, stage(s, "glTF actor"));
        }

        void code(Container page) {
            final CodeArt art = new CodeArt();
            Container swatches = new Container(new GridLayout(1, CodeArt.PALETTES.length));
            for (int i = 0; i < CodeArt.PALETTES.length; i++) {
                Label sw = new Label(" ", "Swatch");
                sw.getAllStyles().setBgColor(CodeArt.PALETTES[i][0]);
                sw.getAllStyles().setBgTransparency(255);
                swatches.add(sw);
            }
            Component src = BoxLayout.encloseY(new Label("ProceduralArt", "Mono"),
                    new SpanLabel("No image files: tiles, the hero, coins and the goal are drawn by code, "
                            + "and setPalette re-colours them while the level runs.", "CardText"), swatches);
            final int[] pacing = new int[2];
            // Every six seconds the palette eases into the next over half a
            // second, re-colouring the running level as it goes.
            Stage s = new Stage("ws-code", "none", LevelData.parse(SHOWCASE), art, 7)
                    .script((v, t) -> {
                        int k = t % 360;
                        if (t == 0 || k < 30 && k % 3 == 0) {
                            int from = t / 360 + CodeArt.PALETTES.length - 1;
                            float mix = t < 360 ? 1f : (k + 3) / 30f;
                            v.setClearColor(0xff000000 | art.blend(from, from + 1, mix));
                            v.refreshTiles();
                        }
                        return pace(v, pacing);
                    })
                    .hud(v -> "palette " + (v.getWorld().getTick() / 360 % CodeArt.PALETTES.length + 1)
                            + " of " + CodeArt.PALETTES.length);
            page(page, "Art in code",
                    "A level is playable before anyone draws anything.", src, stage(s, "ProceduralArt"));
        }

        void compare(Container page) {
            Game flat = new Cliffside(true);
            Game deep = new Cliffside(false);
            GameView a = new GameView(flat, 1);
            GameView b = new GameView(deep, 1);
            a.setDemo(flat.demo());
            b.setDemo(deep.demo());
            a.setHost(this);
            // The 2.5D side needs the host too, or its HUD never moves past
            // the first tick; the 2D side alone restarts the page.
            b.setHost(this);
            b.putClientProperty("follower", Boolean.TRUE);
            running.add(a);
            running.add(b);
            boolean wide = CN.getDisplayWidth() > CN.getDisplayHeight() * 2;
            Container both = new Container(wide ? new GridLayout(1, 2) : new GridLayout(2, 1));
            both.add(over(a, "2D")).add(over(b, "2.5D"));
            page(page, "One run, 2D and 2.5D",
                    "The same level and the same recorded input, stepped by the same simulation: "
                    + "only the view differs.", null, both);
        }

        void ghost(Container page) {
            Game g = Games.byId("hollowdeep");
            InputLog best = g.demo()[0];
            InputLog late = new InputLog();
            for (int i = 0; i < 40; i++) {
                late.add(0);
            }
            for (int i = 0; i < best.length(); i++) {
                late.add(best.get(i));
            }
            GameView v = new GameView(g, 1);
            v.setDemo(new InputLog[] {late});
            v.addGhost(g.createWorld(1), best.toArray(), 110);
            v.setHost(this);
            running.add(v);
            page(page, "Race a ghost",
                    "A run is a list of inputs, so any run replays exactly: the ghost is the best run, "
                    + "replayed in its own world beside this one.", null, over(v, "Ghost: the best run"));
        }
    }
}
