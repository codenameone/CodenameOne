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
package com.codenameone.examples.skirmish;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.TokenStore;
import com.codename1.python.runtime.Gil;
import com.codename1.python.runtime.JavaBridge;
import com.codename1.python.runtime.Py;
import com.codename1.python.runtime.PyModule;
import com.codename1.python.runtime.PyPeer;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Tabs;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.skirmish.api.PlayerDto;
import com.codenameone.examples.skirmish.api.RewardDto;
import com.codenameone.examples.skirmish.rules.Arena;
import com.codenameone.examples.skirmish.rules.Cards;
import com.codenameone.examples.skirmish.rules.Deck;
import com.codenameone.examples.skirmish.rules.Match;
import com.codenameone.examples.skirmish.rules.Replay;
import com.codenameone.examples.skirmish.rules.Unit;
import com.codenameone.examples.skirmish.rules.forge.Samples;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/// The Python edition's journey: every screen the Java edition's end-to-end
/// tests reach, against the real server, each shot written as
/// `python-<name>.png` to `skirmish.shots.dir`. The application is the
/// transpiled Python, started the way its entry class starts it; this test
/// presses what a person would, and reaches into the app only where the Java
/// tests do (the battle's view and driver, the finishing sweep, the result
/// and replay screens), through the Python runtime under its lock.
///
/// `run-python-e2e.sh` runs it twice on Linux, the second time with the
/// simulator as a desktop window (`skirmish.e2e.desktop`), where the admin
/// console is a side bar and a page.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "skirmish-demo";
    private static final String PLAYER = "player@skirmish.example";
    private static final String RIVAL = "rival@skirmish.example";
    private static final String ADMIN = "admin@skirmish.example";
    private static final String TROOP = "squire";
    private static final String RANGED = "twin-archers";
    private static final String SPELL = "fire-orb";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 1200000;
    }

    @Override
    public boolean runTest() throws Exception {
        python(() -> {
            Py.call(module("skirmish.engage.telemetry", "allow"), JavaBridge.toPy(Boolean.FALSE));
            Py.call(module("skirmish.battle.sfx", "setMuted"), JavaBridge.toPy(Boolean.TRUE));
            Py.call(module("skirmish.appconfig", "setMode"), "player");
        });
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        until(() -> isForm("signin") || isForm("home"), 30000, "the first screen");
        if ("true".equals(System.getProperty("skirmish.e2e.desktop"))) {
            reset();
            desktop();
            return true;
        }
        reset();
        account();
        reset();
        friends();
        reset();
        online();
        reset();
        admin();
        reset();
        practice();
        reset();
        shop();
        reset();
        tutorial();
        reset();
        forge();
        return true;
    }

    // ---- the flows, one per Java end-to-end test --------------------------

    private void account() {
        shot("signin");
        click("registerButton");
        waitForForm("register");
        String stamp = String.valueOf(System.currentTimeMillis() % 100000);
        type("displayName", "Ironclad");
        type("email", "new" + stamp + "@skirmish.example");
        type("password", "a-long-password");
        shot("register-name");
        click("createButton");
        waitForForm("home");
        // A new player is taken straight into the training battle.
        waitForForm("battle");
        until(() -> has("coachSkip"), 20000, "the mentor");
        shot("tutorial-first-visit");
        click("coachSkip");
        waitForForm("home");
        PlayerDto user = user();
        assertEqual("Ironclad", user.displayName());
        assertEqual(Deck.SIZE, user.deck().size(), "a new player starts with a full deck");
        shot("home");
        click("deckButton");
        waitForForm("deck");
        final String first = user().deck().get(0);
        click("deck-" + first);
        assertFalse(((Button) findByName("saveDeck")).isEnabled(), "a deck of seven cards cannot be saved");
        click("deck-" + first);
        shot("deck");
        click("saveDeck");
        waitFor(1500);
        python(() -> Py.call(module("skirmish.ui.settingsform", "show")));
        waitForForm("settings");
        shot("settings");
        click("signOut");
        waitForForm("signin");
        assertNull(user());
    }

    private void friends() {
        signIn(PLAYER);
        click("friendsButton");
        waitForForm("friends");
        until(() -> has("inviteCode") && has("inviteButton"), 20000, "the invite code");
        shot("friends");
    }

    private void forge() {
        signIn(PLAYER);
        click("forgeButton");
        waitForForm("forge");
        until(() -> has("pack-" + Samples.OFFICIAL_ID), 20000, "the official pack");
        shot("forge-home");
        click("pack-" + Samples.OFFICIAL_ID);
        waitForForm("pack");
        until(() -> has("mission-hold-the-ford"), 20000, "the campaign");
        shot("forge-pack");
        python(() -> Py.call(module("skirmish.forge.packeditor", "create"), "Frost Pass"));
        waitForForm("packEditor");
        shot("forge-editor");
        click("addArena");
        waitForForm("arenaEditor");
        shot("forge-arena");
        click("arenaDone");
        waitForForm("packEditor");
        click("addCard");
        waitForForm("cardEditor");
        shot("forge-card");
        click("cardDone");
        waitForForm("packEditor");
        click("mission-first-mission");
        waitForForm("missionEditor");
        shot("forge-mission-editor");
        // The campaign's first mission and its story: last, because it is the
        // step that needs a null array argument (see python/GAPS.md).
        python(() -> Py.call(module("skirmish.forge.forgehome", "show")));
        waitForForm("forge");
        click("pack-" + Samples.OFFICIAL_ID);
        waitForForm("pack");
        click("mission-hold-the-ford");
        until(() -> has("mission-next"), 30000, "the first line of the story");
        shot("forge-mission-story");
    }

    private void online() {
        signIn(RIVAL);
        click("battleButton");
        waitForForm("battle");
        arena();
        final Object[] d = new Object[1];
        python(() -> d[0] = driver());
        assertEqual("OnlineDriver", call(() -> Py.typeOf(d[0]).name), "an online battle");
        until(() -> matchOf(d[0]) != null, 30000, "the match");
        final Match m = matchOf(d[0]);
        final int me = meOf(d[0]);
        untilAdvancing(() -> m.tick() > 100, () -> m.tick(), 10000, "server ticks");
        untilAdvancing(() -> m.player(me).wholeElixir() >= 7, () -> m.tick(), 10000, "elixir");
        touch("card0");
        Component view = arena();
        touch(view.getAbsoluteX() + view.getWidth() * 2 / 3, view.getAbsoluteY() + view.getHeight() * 3 / 4);
        until(() -> m.player(me).wholeElixir() < 7, 10000, "the card to be accepted");
        click("emote-GG");
        waitFor(1500);
        shot("online-battle");
        python(() -> {
            Object dr = driver();
            Object v = viewObject();
            Py.call(Py.getattr(dr, "leave"));
            Py.call(Py.getattr(v, "stop"));
            Py.call(Py.getattr(dr, "dispose"));
            Py.call(module("skirmish.ui.nav", "home"));
        });
        waitForForm("home");
    }

    private void admin() {
        signIn(ADMIN);
        assertTrue(user().admin());
        click("adminButton");
        waitForForm("admin");
        until(() -> has("stat-Open flags"), 20000, "the numbers");
        shot("admin-overview");
        tab(8);
        until(() -> has("promoteTitle"), 20000, "the Promote tab");
        shot("admin-promote");
        tab(1);
        until(() -> findFlag() != null, 20000, "a flag in the queue");
        shot("admin-flags");
        touch(findFlag());
        waitForForm("adminPlayer");
        until(() -> has("act-SUSPEND"), 20000, "the actions");
        shot("admin-player");
    }

    private void practice() {
        signIn(PLAYER);
        click("practiceButton");
        waitForForm("battle");
        final Component view = arena();
        final Object[] d = new Object[1];
        python(() -> d[0] = driver());
        final Match m = matchOf(d[0]);
        until(() -> m.player(0).wholeElixir() >= 7, 30000, "elixir");
        touch("card0");
        until(() -> selected() != null, 5000, "the card to be chosen");
        touch(view.getAbsoluteX() + view.getWidth() / 3, view.getAbsoluteY() + view.getHeight() * 3 / 4);
        until(() -> mine(m) > 0, 10000, "a unit of ours on the field");
        waitFor(2500);
        shot("battle");
        // The finishing camera sweep, halfway and landed.
        python(() -> Py.call(Py.getattr(viewObject(), "previewFinale"), JavaBridge.toPy(Long.valueOf(0))));
        waitFor(1700);
        shot("finale-sweep");
        until(() -> !call(() -> Py.isTrue(Py.call(Py.getattr(viewObject(), "finaleRunning")))), 5000,
                "the camera to land");
        waitFor(300);
        shot("finale");
        // The replay is what was played so far, run again by the same rules.
        final String replay = call(() -> (String) JavaBridge.toJava(Py.call(Py.getattr(d[0], "replay"))));
        python(() -> {
            Py.call(Py.getattr(viewObject(), "stop"));
            Py.call(module("skirmish.ui.replayform", "show"), JavaBridge.toPy(Replay.decode(replay)), "You",
                    "Training Bot", JavaBridge.toPy(Long.valueOf(0)), Py.NONE);
        });
        waitForForm("replay");
        waitFor(3000);
        shot("replay");
        python(() -> {
            Object outcome = Py.call(module("skirmish.ui.resultform", "Outcome"), "online", l(1), l(3), l(1),
                    l(31), l(25), Py.NONE, replay, "You", "Training Bot", l(0));
            Py.call(module("skirmish.ui.resultform", "show"), outcome);
        });
        waitForForm("result");
        shot("result");
    }

    private void shop() {
        signIn(PLAYER);
        final int gems = user().gems();
        click("shopButton");
        waitForForm("shop");
        until(() -> has("buy-gems-80"), 20000, "the shop items");
        shot("shop");
        click("buy-gems-80");
        until(() -> user().gems() == gems + 80, 20000, "the gems to arrive");
        waitForForm("shop");
        until(() -> has("buy-arena-frost"), 20000, "the shop items");
        click("buy-arena-frost");
        until(() -> user().owned().contains("arena-frost"), 20000, "the arena to be owned");
    }

    private void tutorial() {
        signIn(PLAYER);
        until(() -> has("quest-win-1") || has("chests"), 20000, "the progress on the home screen");
        shot("home");
        click("tutorialButton");
        waitForForm("battle");
        arena();
        final Object[] d = new Object[1];
        python(() -> d[0] = driver());
        until(() -> has("coachNext"), 20000, "the mentor");
        shot("tutorial-welcome");
        click("coachNext");
        waitFor(300);
        shot("tutorial-towers");
        click("coachNext");
        waitFor(300);
        click("coachNext");
        // Pick the squire: the finger is on it.
        waitFor(600);
        shot("tutorial-pick");
        touch("card" + slot(d[0], TROOP));
        until(() -> TROOP.equals(selected()), 5000, "the squire to be picked");
        waitFor(900);
        shot("tutorial-drag");
        place(Arena.CLASSIC.laneX(0), 21 * Arena.TILE);
        until(() -> !matchOf(d[0]).units().isEmpty() && has("coachText"), 5000, "the squire placed");
        // The defence step waits for elixir and for the enemy.
        until(() -> slot(d[0], RANGED) >= 0 && isPicking(d[0], RANGED), 30000, "the defence step");
        shot("tutorial-defend");
        touch("card" + slot(d[0], RANGED));
        until(() -> RANGED.equals(selected()), 5000, "the archers to be picked");
        place(Arena.CLASSIC.laneX(0), 24 * Arena.TILE);
        until(() -> isPicking(d[0], SPELL), 40000, "the spell step");
        touch("card" + slot(d[0], SPELL));
        until(() -> SPELL.equals(selected()), 5000, "the orb to be picked");
        waitFor(900);
        shot("tutorial-spell");
        place(Arena.CLASSIC.laneX(0), Arena.CLASSIC.mirrorY(Arena.CLASSIC.princessY()));
        until(() -> has("coachNext"), 10000, "the last word");
        click("coachNext");
        waitFor(2500);
        shot("tutorial-free");
        python(() -> Py.call(Py.getattr(viewObject(), "stop")));
        // Not through python(): the popup is modal and would hold the call
        // forever.
        CN.callSerially(() -> {
            Gil.enter();
            try {
                Py.call(module("skirmish.ui.rewards", "show"),
                        JavaBridge.toPy(new RewardDto("Training complete", 100, 15, 150, 2, 2, true,
                                Arrays.asList("Recruit"))),
                        module("skirmish.ui.nav", "home"));
            } finally {
                Gil.exit();
            }
        });
        until(() -> has("collectReward"), 10000, "the reward");
        shot("reward-levelup");
        click("collectReward");
        waitForForm("home");
    }

    /// The simulator as a desktop window, where the admin console is a side
    /// bar and the Promote tab is shown.
    private void desktop() {
        signIn(ADMIN);
        click("adminButton");
        waitForForm("admin");
        until(() -> has("stat-Open flags") && has("chartPlayers"), 20000, "the numbers and the charts");
        waitFor(800);
        shot("desktop-admin-overview");
        reveal("chartGems");
        shot("desktop-admin-reports");
        tab(6);
        until(() -> has("queryRun"), 20000, "the query tool");
        click("queryRun");
        until(() -> has("queryCount"), 20000, "the players the query found");
        shot("desktop-admin-query");
        tab(7);
        until(() -> has("pipeline-Win back"), 20000, "the pipelines");
        shot("desktop-admin-pipelines");
        click("pipelineEdit-Win back");
        until(() -> has("pipelineSave"), 20000, "the pipeline editor");
        click("pipelineCountButton");
        waitFor(1500);
        shot("desktop-admin-pipeline-edit");
        click("pipelineCancel");
        tab(8);
        until(() -> has("promoteTitle"), 20000, "the Promote tab");
        shot("desktop-admin-promote");
        type("promoteTitle", "Season two is here");
        type("promoteBody", "New arena, new cards. Come and battle!");
        type("promoteCampaign", "season-two");
        reveal("promoteTitle");
        click("promoteCount");
        waitFor(1500);
        shot("desktop-admin-broadcast");
        // Send asks first; the shot is the question, and the answer is no.
        click("promoteSend");
        until(() -> Display.getInstance().getCurrent() instanceof Dialog, 20000, "the confirmation");
        shot("desktop-admin-broadcast-confirm");
        CN.callSeriallyAndWait(() -> ((Dialog) Display.getInstance().getCurrent()).dispose());
        waitForForm("admin");
        reveal("spotlightText");
        type("spotlightText", "Season two: the Frost Arena is open");
        click("spotlightSave");
        waitFor(1500);
        reveal("linkCampaign");
        click("linkMake");
        waitFor(1500);
        shot("desktop-admin-spotlight");
        python(() -> Py.call(module("skirmish.ui.nav", "home")));
        waitForForm("home");
        until(() -> has("spotlight"), 20000, "the spotlight banner");
        shot("desktop-home-spotlight");
    }

    // ---- reaching into the Python app --------------------------------------

    /// Runs `work` on the EDT holding the Python runtime's lock, as the
    /// application's own callbacks run.
    private void python(final Runnable work) {
        CN.callSeriallyAndWait(() -> {
            Gil.enter();
            try {
                work.run();
            } finally {
                Gil.exit();
            }
        });
    }

    private <T> T call(final Supplier<T> work) {
        final Object[] out = new Object[1];
        python(() -> out[0] = work.get());
        @SuppressWarnings("unchecked")
        T t = (T) out[0];
        return t;
    }

    private static Object module(String name, String global) {
        return PyModule.load(name).getGlobal(global);
    }

    private static Object l(int v) {
        return JavaBridge.toPy(Long.valueOf(v));
    }

    /// The battle screen's view, as the Python object behind its peer.
    private Object viewObject() {
        Component c = findByName("arena");
        if (!(c instanceof PyPeer)) {
            throw new RuntimeException("no battle on screen");
        }
        return ((PyPeer) c).cn1Python();
    }

    private Object driver() {
        return Py.call(Py.getattr(viewObject(), "driver"));
    }

    private Match matchOf(Object driver) {
        return call(() -> (Match) JavaBridge.toJava(Py.call(Py.getattr(driver, "match"))));
    }

    private int meOf(Object driver) {
        return call(() -> ((Number) JavaBridge.toJava(Py.call(Py.getattr(driver, "me")))).intValue());
    }

    private String selected() {
        return call(() -> {
            Object s = Py.call(Py.getattr(viewObject(), "selected"));
            return s == Py.NONE ? null : (String) JavaBridge.toJava(s);
        });
    }

    private PlayerDto user() {
        return call(() -> {
            Object u = Py.call(module("skirmish.net.session", "user"));
            return u == Py.NONE ? null : (PlayerDto) JavaBridge.toJava(u);
        });
    }

    private Component arena() {
        until(() -> findByName("arena") instanceof PyPeer, 20000, "the arena");
        return findByName("arena");
    }

    private int slot(Object driver, String card) {
        Match m = matchOf(driver);
        for (int i = 0; i < Deck.HAND; i++) {
            if (card.equals(m.player(0).hand(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean isPicking(Object driver, String card) {
        Match m = matchOf(driver);
        return has("coachText") && slot(driver, card) >= 0 && m.player(0).wholeElixir() >= Cards.get(card).cost
                && m.tick() > 0 && call(() -> Py.isTrue(Py.call(Py.getattr(driver, "isPaused"))));
    }

    private void place(final int ax, final int ay) {
        until(() -> screenPoint(ax, ay) != null, 5000, "the field on screen");
        int[] p = screenPoint(ax, ay);
        touch(p[0], p[1]);
    }

    private int[] screenPoint(final int ax, final int ay) {
        return this.<int[]>call(() -> {
            Object r = Py.call(Py.getattr(viewObject(), "screenPoint"), l(ax), l(ay));
            if (r == Py.NONE) {
                return null;
            }
            List<?> xs = (List<?>) JavaBridge.toJavaList(r);
            Number px = (Number) xs.get(0);
            Number py = (Number) xs.get(1);
            return new int[] {px.intValue(), py.intValue()};
        });
    }

    private static int mine(Match m) {
        int n = 0;
        List<Unit> units = m.units();
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (u.owner() == 0 && !u.card().isStructure()) {
                n++;
            }
        }
        return n;
    }

    /// A fresh session on the sign-in screen, as each Java test begins.
    private void reset() {
        python(() -> {
            Py.call(module("skirmish.net.session", "useStore"), new MemoryStore());
            Py.call(module("skirmish.net.session", "start"), Py.call(module("skirmish.appconfig", "serverUrl")));
            Py.call(module("skirmish.ui.nav", "launch"));
        });
        waitForForm("signin");
    }

    // ---- pressing ----------------------------------------------------------

    private void signIn(String email) {
        type("email", email);
        type("password", PASSWORD);
        click("signInButton");
        until(() -> user() != null, 30000, "the sign-in");
        waitForForm("home");
    }

    private void tab(final int index) {
        CN.callSeriallyAndWait(() -> ((Tabs) findByName("adminTabs")).setSelectedIndex(index));
        waitFor(600);
    }

    private void reveal(final String name) {
        CN.callSeriallyAndWait(() -> {
            Component c = findByName(name);
            c.getComponentForm().scrollComponentToVisible(c);
        });
        waitFor(600);
    }

    private boolean has(String name) {
        return findByName(name) != null;
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
    }

    private void touch(final int x, final int y) {
        CN.callSeriallyAndWait(() -> {
            Form f = Display.getInstance().getCurrent();
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
        });
    }

    /// A real touch on a named component, scrolled into view first.
    private void touch(String name) {
        until(() -> findByName(name) != null, 20000, name);
        CN.callSeriallyAndWait(() -> {
            Component k = findByName(name);
            if (k.getComponentForm() != null) {
                k.getComponentForm().scrollComponentToVisible(k);
            }
        });
        waitFor(600);
        Component c = findByName(name);
        touch(c.getAbsoluteX() + c.getWidth() / 2, c.getAbsoluteY() + c.getHeight() / 2);
    }

    private String findFlag() {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : findFlag(f);
    }

    private static String findFlag(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k.getName() != null && k.getName().startsWith("flag-")) {
                return k.getName();
            }
            if (k instanceof Container) {
                String inner = findFlag((Container) k);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    /// Presses a button, or taps anything else by that name -- a list row is
    /// a `MultiButton`, which is a container holding its button.
    private void click(final String name) {
        until(() -> findByName(name) != null, 20000, "a component called " + name);
        if (!(findByName(name) instanceof Button)) {
            touch(name);
            return;
        }
        CN.callSeriallyAndWait(() -> {
            Button b = (Button) findByName(name);
            if (b.getComponentForm() != null) {
                b.getComponentForm().scrollComponentToVisible(b);
            }
            b.pressed();
            b.released();
        });
        waitFor(300);
    }

    private boolean isForm(String name) {
        Form f = Display.getInstance().getCurrent();
        return f != null && name.equals(f.getName());
    }

    private void waitForForm(final String name) {
        until(() -> isForm(name), 30000, "the " + name + " screen");
        waitFor(150);
    }

    private interface Check {
        boolean ok();
    }

    private interface Counter {
        int value();
    }

    private void until(Check check, int millis, String what) {
        long deadline = System.currentTimeMillis() + millis;
        while (!check.ok()) {
            if (System.currentTimeMillis() > deadline) {
                Form f = Display.getInstance().getCurrent();
                shot("timed-out-" + (f == null ? "no-form" : f.getName()));
                throw new RuntimeException("Timed out waiting for " + what + " (on "
                        + (f == null ? "no form" : f.getName()) + ")");
            }
            waitFor(100);
        }
    }

    /// Waits for `check` while `progress` keeps moving: how long it may stand
    /// still, not a budget for the whole wait.
    private void untilAdvancing(Check check, Counter progress, int stallMillis, String what) {
        int last = progress.value();
        long deadline = System.currentTimeMillis() + stallMillis;
        while (!check.ok()) {
            int now = progress.value();
            if (now != last) {
                last = now;
                deadline = System.currentTimeMillis() + stallMillis;
            } else if (System.currentTimeMillis() > deadline) {
                shot("stalled");
                throw new RuntimeException("Stalled waiting for " + what + " at " + now);
            }
            waitFor(100);
        }
    }

    private void shot(final String name) {
        final String dir = System.getProperty("skirmish.shots.dir");
        if (dir == null || dir.length() == 0) {
            return;
        }
        waitFor(1200);
        final Image[] captured = new Image[1];
        CN.callSeriallyAndWait(() -> captured[0] = Display.getInstance().captureScreen());
        if (captured[0] == null) {
            return;
        }
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
        FileSystemStorage files = FileSystemStorage.getInstance();
        try {
            files.mkdir(out);
            try (OutputStream png = files.openOutputStream(out + "/python-" + name + ".png")) {
                ImageIO.getImageIO().save(captured[0], png, ImageIO.FORMAT_PNG, 1f);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    /// Keeps the tokens in memory, so every flow signs in afresh.
    static final class MemoryStore implements TokenStore {
        private OidcTokens kept;

        @Override
        public AsyncResource<OidcTokens> load(String key) {
            AsyncResource<OidcTokens> out = new AsyncResource<OidcTokens>();
            out.complete(kept);
            return out;
        }

        @Override
        public AsyncResource<Boolean> save(String key, OidcTokens tokens) {
            kept = tokens;
            AsyncResource<Boolean> out = new AsyncResource<Boolean>();
            out.complete(Boolean.TRUE);
            return out;
        }

        @Override
        public AsyncResource<Boolean> clear(String key) {
            kept = null;
            AsyncResource<Boolean> out = new AsyncResource<Boolean>();
            out.complete(Boolean.TRUE);
            return out;
        }
    }
}
