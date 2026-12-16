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
package com.codenameone.examples.tells.ui;

import com.codename1.appkit.Net;
import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.tells.api.FriendDto;
import com.codenameone.examples.tells.api.InviteDto;
import com.codenameone.examples.tells.net.Api;
import com.codenameone.examples.tells.net.Session;
import com.codenameone.examples.tells.net.TableSocket;
import com.codenameone.examples.tells.net.Voice;
import com.codenameone.examples.tells.play.Hud;
import com.codenameone.examples.tells.play.OnlineDriver;
import com.codenameone.examples.tells.play.Sfx;
import com.codenameone.examples.tells.play.TableView;
import com.codenameone.examples.tells.play.Venue;
import com.codenameone.examples.tells.poker.ActionType;
import java.util.List;
import java.util.Map;

/// Online play: the battle royale and private tables with friends.
///
/// One [TableSocket] carries the whole visit. It opens with a ticket from
/// the REST API, then the server speaks in frames: `lobby` while the royale
/// fills, `room` while a private table gathers, `start` when the cards come
/// out, `state` for every change at the table, `chat` and `emote` from the
/// people there, and `finished` with your place. Every frame arrives on the
/// EDT, and this class sends each to whichever screen is showing.
public final class OnlineForm implements TableSocket.Listener {
    /// The throwables, by the id the server relays and the splat color.
    static final String[] EMOTES = {"tomato", "chicken", "rose"};
    private static final int[] EMOTE_COLORS = {0xe5484d, 0xf2c94c, 0xd96aa7};

    private final TableSocket socket = new TableSocket(this);
    /// Voice with the people at the table, handshaken over the same socket.
    private final Voice voice = new Voice((seat, kind, data) ->
            socket.send("signal", "seat", Integer.valueOf(seat), "kind", kind, "data", data));
    private final String joinCode;
    private final boolean royale;
    private Form waiting;
    private Container people;
    private SpanLabel status;
    private Container hostTools;
    private Table table;
    private boolean leaving;

    private OnlineForm(boolean royale, String joinCode) {
        this.royale = royale;
        this.joinCode = joinCode;
    }

    /// Queues for the next battle royale.
    public static void royale() {
        new OnlineForm(true, null).connect();
    }

    /// A private table: joins `code`, or with none offers to open one.
    public static void friends(String code) {
        new OnlineForm(false, code).connect();
    }

    private void connect() {
        showWaiting();
        Api.play().ticket(Net.to(t -> Ui.later(() -> socket.open(t.ticket())), (status, message) -> {
            Ui.failed(status, message);
            Nav.home();
        }));
    }

    // ---- the waiting room ---------------------------------------------------

    private void showWaiting() {
        waiting = Ui.form(royale ? "Battle royale" : "Private table", "online");
        Ui.back(waiting, this::leave);
        Container sheet = new Container(BoxLayout.y(), "Sheet");
        sheet.add(new Label(royale ? "BATTLE ROYALE" : "PRIVATE TABLE", "Eyebrow"));
        sheet.add(new Label(royale ? "Finding a table" : "Your table", "SheetTitle"));
        status = new SpanLabel("Connecting...", "SheetNote");
        status.setName("onlineStatus");
        status.setTextBlockAlign(Component.CENTER);
        sheet.add(status);
        people = new Container(BoxLayout.y());
        people.setName("people");
        sheet.add(people);
        hostTools = new Container(BoxLayout.y());
        sheet.add(hostTools);
        if (!royale && joinCode == null) {
            Button open = new Button("Open a table", "SheetPrimary");
            open.setName("openTable");
            open.addActionListener(e -> socket.send("open"));
            TextField code = new TextField("", "Table code", 8, TextField.ANY);
            code.setName("tableCode");
            code.setUIID("TextField");
            Button join = new Button("Join", "SheetSecondary");
            join.setName("joinTable");
            join.addActionListener(e -> {
                String c = code.getText().trim();
                if (c.length() > 0) {
                    socket.send("join", "code", c);
                }
            });
            hostTools.add(open).add(new Label("or join a friend's", "StatLabel")).add(code).add(join);
            // Nothing can be sent until the server says ready: a tap before
            // then went nowhere, and the sheet waited for a code forever.
            open.setEnabled(false);
            join.setEnabled(false);
        }
        waiting.add(sheet);
        waiting.show();
    }

    private void lobby(Map<String, Object> f) {
        List<Object> names = TableSocket.list(f.get("players"));
        long left = TableSocket.num(f.get("startsIn"));
        status.setText(names.size() + " of " + TableSocket.num(f.get("field"))
                + (left > 0 ? "  -  bots fill in " + Math.max(1, (left + 999) / 1000) + "s" : ""));
        listPeople(names);
    }

    private void room(Map<String, Object> f) {
        final String code = TableSocket.str(f.get("code"));
        boolean host = TableSocket.bool(f.get("host"));
        listPeople(TableSocket.list(f.get("players")));
        status.setText(host ? "Share the code. Bots take the empty seats." : "Waiting for the host to deal");
        hostTools.removeAll();
        Label big = new Label(code, "RoomCode");
        big.setName("roomCode");
        hostTools.add(FlowLayout.encloseCenter(big));
        hostTools.add(FlowLayout.encloseCenter(new Label("TABLE CODE", "StatLabel")));
        if (host) {
            Button start = new Button("Deal the cards", "SheetPrimary");
            start.setName("startTable");
            start.addActionListener(e -> socket.send("start"));
            Button invite = new Button("Invite friends", "SheetSecondary");
            invite.setName("inviteFriends");
            invite.addActionListener(e -> invite(code));
            hostTools.add(start).add(invite);
        }
        waiting.revalidate();
    }

    private void listPeople(List<Object> names) {
        people.removeAll();
        for (Object n : names) {
            people.add(new Label(TableSocket.str(n), "StatRow"));
        }
        waiting.revalidate();
    }

    /// Pushes the code to every friend; each gets a notification that opens
    /// this table.
    private void invite(final String code) {
        Api.friends().friends(Net.to(rows -> Ui.later(() -> {
            if (rows == null || rows.isEmpty()) {
                Ui.toast("Add friends first, from the lobby");
                return;
            }
            for (FriendDto friend : rows) {
                Api.play().invite(new InviteDto(friend.username(), code), Net.to(sent -> {
                }, Ui::failed));
            }
            Ui.toast("Invited " + rows.size() + (rows.size() == 1 ? " friend" : " friends"));
        }), Ui::failed));
    }

    private void leave() {
        leaving = true;
        voice.close();
        if (table != null) {
            table.view.stop();
        }
        socket.close();
        Nav.home();
    }

    // ---- frames ---------------------------------------------------------------

    @Override
    public void frame(Map<String, Object> f) {
        String type = TableSocket.str(f.get("type"));
        if ("ready".equals(type)) {
            if (royale) {
                socket.send("queue");
            } else if (joinCode != null) {
                socket.send("join", "code", joinCode);
            } else {
                status.setText("Open a table, or join one with its code");
                for (int i = 0; i < hostTools.getComponentCount(); i++) {
                    hostTools.getComponentAt(i).setEnabled(true);
                }
                // The note was laid out for "Connecting..."; without this
                // the longer text is cut to its first line's width.
                waiting.revalidate();
            }
        } else if ("lobby".equals(type)) {
            lobby(f);
        } else if ("room".equals(type)) {
            room(f);
        } else if ("start".equals(type)) {
            if (table == null) {
                table = new Table();
                table.show();
            }
        } else if ("state".equals(type) || "moved".equals(type)) {
            if (table == null) {
                table = new Table();
                table.show();
            }
            if ("state".equals(type)) {
                table.driver.state(f);
                table.top();
                // The first frame says which seat is ours; voice can start.
                voice.start(table.driver.serverSeat(0));
            }
        } else if ("signal".equals(type)) {
            voice.signal(TableSocket.num(f.get("seat")), TableSocket.str(f.get("kind")), TableSocket.str(f.get("data")));
        } else if ("chat".equals(type)) {
            if (table != null) {
                table.view.speak(table.driver.viewSeat(TableSocket.num(f.get("seat"))), TableSocket.str(f.get("text")));
            }
        } else if ("emote".equals(type)) {
            if (table != null) {
                table.emote(f);
            }
        } else if ("finished".equals(type)) {
            if (table != null) {
                table.finished(TableSocket.num(f.get("place")), TableSocket.num(f.get("field")),
                        TableSocket.num(f.get("coins")));
            }
        } else if ("error".equals(type)) {
            Ui.toast(TableSocket.str(f.get("message")));
        }
    }

    @Override
    public void closed(String why) {
        if (leaving) {
            return;
        }
        voice.close();
        Ui.toast("Lost the table" + (why == null || why.length() == 0 ? "" : ": " + why));
        if (table != null) {
            table.view.stop();
        }
        Nav.home();
    }

    // ---- the table ------------------------------------------------------------

    /// The table online: the same view and HUD as a game on the phone, the
    /// server's frames driving them, a row of quick lines and throwables.
    final class Table extends Form implements OnlineDriver.Screen {
        final TableView view;
        final Hud hud;
        final OnlineDriver driver;
        private final PlayForm.ActionBar bar;
        private final Container layers;
        private Container controls;

        Table() {
            super(new BorderLayout());
            setName("onlinePlay");
            setUIID("Form");
            setScrollable(false);
            getToolbar().setVisible(false);
            view = new TableView(royale ? Venue.forMode(0, 3) : Venue.BACK_ROOM, Ui.me() == null ? null : Ui.me().cardBack());
            hud = new Hud(view);
            driver = new OnlineDriver(view, this);
            view.setFrameListener(() -> CN.callSerially(hud::repaint));
            bar = new PlayForm.ActionBar() {
                @Override
                protected boolean send(ActionType type, int raiseTo) {
                    // The server takes the enum's own name, exactly.
                    socket.send("act", "action", type.name(), "amount", Integer.valueOf(raiseTo));
                    return true;
                }
            };
            Button exit = new Button("", "HudButton");
            exit.setName("leaveTable");
            FontImage.setMaterialIcon(exit, FontImage.MATERIAL_CLOSE, 4);
            exit.addActionListener(e -> leave());
            // Quick lines and throwables, as round icons: words would not fit
            // six across on a phone.
            Container talk = new Container(new FlowLayout(Component.CENTER));
            talk.setName("talk");
            String[] lines = {"Nice hand", "Bluff!", "GG"};
            char[] lineIcons = {FontImage.MATERIAL_THUMB_UP, FontImage.MATERIAL_VISIBILITY,
                FontImage.MATERIAL_SENTIMENT_VERY_SATISFIED};
            for (int i = 0; i < lines.length; i++) {
                final String line = lines[i];
                Button b = new Button("", "HudButton");
                b.setName("say-" + i);
                FontImage.setMaterialIcon(b, lineIcons[i], 3.4f);
                b.addActionListener(e -> socket.send("chat", "text", line));
                talk.add(b);
            }
            char[] icons = {FontImage.MATERIAL_SPORTS_BASEBALL, FontImage.MATERIAL_EGG, FontImage.MATERIAL_LOCAL_FLORIST};
            for (int i = 0; i < EMOTES.length; i++) {
                final String id = EMOTES[i];
                Button b = new Button("", "HudButton");
                b.setName("emote-" + id);
                FontImage.setMaterialIcon(b, icons[i], 3.4f);
                b.addActionListener(e -> socket.send("emote", "id", id, "at", Integer.valueOf(target())));
                talk.add(b);
            }
            layers = new Container(new LayeredLayout());
            layers.add(view).add(hud);
            Container corner = new Container(new FlowLayout(Component.RIGHT));
            if (Voice.available()) {
                final Button mic = new Button("", "HudButton");
                mic.setName("mic");
                FontImage.setMaterialIcon(mic, FontImage.MATERIAL_MIC, 4);
                mic.addActionListener(e -> {
                    voice.setMuted(!voice.isMuted());
                    FontImage.setMaterialIcon(mic, voice.isMuted() ? FontImage.MATERIAL_MIC_OFF
                            : FontImage.MATERIAL_MIC, 4);
                });
                corner.add(mic);
            }
            corner.add(exit);
            layers.add(BorderLayout.north(corner));
            // The controls get their own band under the table rather than
            // floating over it: laid over the view they covered your own seat
            // plate, and the camera framed the table as if they were not there.
            add(BorderLayout.CENTER, layers);
            controls = Ui.capped(BoxLayout.encloseY(bar, talk), 130);
            if (CN.isDesktop()) {
                layers.add(BorderLayout.south(controls));
            } else {
                add(BorderLayout.SOUTH, controls);
            }
            hud.banner(royale ? "Battle royale" : "Private table");
            addShowListener(e -> view.start());
        }

        /// The server seat of whoever acted last, or the one across the table:
        /// someone to throw a tomato at.
        private int target() {
            for (int v = 1; v < TableView.SEATS; v++) {
                if (view.seats[v].present && view.seats[v].turn) {
                    return driver.serverSeat(v);
                }
            }
            return driver.serverSeat(3);
        }

        void top() {
            hud.setTop("Blinds " + driver.smallBlind + "/" + driver.bigBlind
                    + (royale ? "   " + driver.left + " of " + driver.field + " left" : ""));
        }

        void emote(Map<String, Object> f) {
            String id = TableSocket.str(f.get("id"));
            int color = EMOTE_COLORS[0];
            for (int i = 0; i < EMOTES.length; i++) {
                if (EMOTES[i].equals(id)) {
                    color = EMOTE_COLORS[i];
                }
            }
            int from = driver.viewSeat(TableSocket.num(f.get("seat")));
            int at = driver.viewSeat(TableSocket.num(f.get("at")));
            if (from >= 0 && at >= 0) {
                view.splat(from, at, color);
            }
        }

        @Override
        public void yourTurn(int toCall, boolean canRaise, int minRaise, int maxRaise, int pot, int stack, int already) {
            bar.show(toCall, canRaise, minRaise, maxRaise, pot, stack, already);
            Sfx.play(Sfx.CHIP);
        }

        @Override
        public void notYourTurn() {
            bar.hide();
        }

        void finished(int place, int field, int coins) {
            bar.hide();
            Container card = new Container(BoxLayout.y(), "Sheet");
            card.add(new Label(royale ? "BATTLE ROYALE" : "PRIVATE TABLE", "Eyebrow"));
            card.add(new Label(place == 1 ? "Last one standing" : "Out in " + ordinal(place), "SheetTitle"));
            card.add(new Label("#" + place, "ResultNumber"));
            card.add(new Label("of " + field, "ResultUnit"));
            Label pill = new Label(coins > 0 ? "+" + coins + " coins" : "No coins this time", coins > 0 ? "DeltaUp" : "DeltaEven");
            card.add(FlowLayout.encloseCenter(pill));
            SpanLabel note = new SpanLabel(place == 1 ? "Every chip at the table is yours."
                    : "The table plays on without you.", "SheetNote");
            note.setTextBlockAlign(CENTER);
            card.add(note);
            Button again = new Button(royale ? "Queue again" : "Back to the room", "SheetPrimary");
            again.setName("again");
            again.addActionListener(e -> {
                leaving = true;
                voice.close();
                view.stop();
                socket.close();
                if (royale) {
                    royale();
                } else {
                    friends(null);
                }
            });
            Button home = new Button("Back to lobby", "SheetLink");
            home.setName("menuFromResult");
            home.addActionListener(e -> leave());
            card.add(again).add(home);
            if (!CN.isDesktop() && controls != null) {
                // The game is over: the result sheet gets the bar's band too.
                controls.setHidden(true);
                revalidate();
            }
            Container scrim = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim");
            scrim.add(BorderLayout.CENTER, card);
            layers.add(scrim);
            layers.revalidate();
            card.setY(card.getY() + CN.convertToPixels(24));
            scrim.animateLayout(380);
            Session.refreshUser(() -> {
            }, (s, m) -> {
            });
        }
    }

    static String ordinal(int n) {
        int mod = n % 100;
        String suffix = mod >= 11 && mod <= 13 ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th";
        return n + suffix;
    }
}
