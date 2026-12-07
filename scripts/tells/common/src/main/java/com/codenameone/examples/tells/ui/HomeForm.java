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

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.tells.api.PlayerDto;
import com.codenameone.examples.tells.engage.Ads;
import com.codenameone.examples.tells.net.Session;
import com.codenameone.examples.tells.play.Hud;
import com.codenameone.examples.tells.play.LocalDriver;
import com.codenameone.examples.tells.play.Table;
import com.codenameone.examples.tells.play.TableView;
import com.codenameone.examples.tells.play.Venue;
import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.HoldemHand;
import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;

/// The lobby: a table of characters playing among themselves behind the
/// menu, the ways to play, and -- for a player who signed in -- their bests,
/// their coins and the way to everything else.
public final class HomeForm extends Form {
    private TableView attract;

    public HomeForm() {
        super(new BorderLayout());
        setName("home");
        setScrollable(false);
        getToolbar().setVisible(false);
        attract = attractTable();

        PlayerDto me = Session.user();
        Container menu = new Container(BoxLayout.y(), "Card");
        menu.setName("menu");
        menu.add(new Label("Tells", "CardTitle"));
        menu.add(new Label(me == null ? "Keep a straight face." : "Evening, " + me.displayName(), "CardText"));
        menu.add(online("Battle royale", "Button", "playRoyale", () -> OnlineForm.royale()));
        menu.add(online("Table with friends", "Secondary", "playFriends", () -> OnlineForm.friends(null)));
        menu.add(play("Cash game", Table.SOLO, "Secondary", "playSolo"));
        menu.add(play("Poker face trainer", Table.TRAINER, "Secondary", "playTrainer"));
        menu.add(play("Daily table", Table.DAILY, "Secondary", "playDaily"));
        if (me != null) {
            menu.add(new Label("Best " + Hud.format(me.bestSolo()) + " chips   " + me.coins() + " coins", "Muted"));
        }

        Container tools = new Container(new GridLayout(1, 5), "Container");
        tools.add(tool(FontImage.MATERIAL_LEADERBOARD, "boards", e -> LeaderboardForm.show()));
        tools.add(tool(FontImage.MATERIAL_STOREFRONT, "shop", e -> ShopForm.show()));
        tools.add(tool(FontImage.MATERIAL_EMOJI_EVENTS, "achievements", e -> AchievementsForm.show()));
        tools.add(tool(FontImage.MATERIAL_GROUP, "friends", e -> FriendsForm.show()));
        tools.add(tool(FontImage.MATERIAL_SETTINGS, "settings", e -> SettingsForm.show()));
        menu.add(tools);
        if (me == null) {
            menu.add(Ui.button("Sign in to play online", "Plain", "signIn", e -> SignInForm.show()));
        } else if (me.admin()) {
            menu.add(Ui.button("Console", "Plain", "console", e -> Nav.adminConsole()));
        }

        // The menu sits low, where a thumb reaches it, and leaves the top of
        // the screen to the table playing behind it.
        Container front = new Container(new BorderLayout());
        front.add(BorderLayout.SOUTH, Ui.capped(menu, 110));
        Component banner = Ads.banner(Ui.adFree());
        if (banner != null) {
            front.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(banner));
        }
        Container layers = new Container(new LayeredLayout());
        layers.add(attract).add(front);
        add(BorderLayout.CENTER, layers);
        addShowListener(e -> attract.start());
    }

    /// However the lobby is left -- a menu button, a sign-out, an invitation
    /// link -- its table stops; showing it again starts it again.
    @Override
    protected void deinitialize() {
        attract.stop();
        super.deinitialize();
    }

    /// The lobby's table: five characters and a bot in your chair, playing
    /// forever, dealt again whenever somebody takes it all.
    private static TableView attractTable() {
        final TableView v = new TableView(Venue.BACK_ROOM, null);
        final Runnable[] deal = new Runnable[1];
        deal[0] = () -> {
            Table t = new Table(Table.SOLO, System.currentTimeMillis());
            t.setAutopilot(new Bot(Personality.SHARK, new SeededRandom(t.seed ^ 77)));
            new LocalDriver(t, v, new LocalDriver.Screen() {
                @Override
                public void yourTurn(HoldemHand hand) {
                }

                @Override
                public void handOver(HoldemHand hand) {
                }

                @Override
                public void sessionOver(Table table) {
                    v.post(deal[0]);
                }
            });
        };
        deal[0].run();
        return v;
    }

    /// Online play needs an account: a guest is sent to sign in.
    private Button online(String name, String uiid, String id, Runnable go) {
        Button b = new Button(name, uiid);
        b.setName(id);
        b.addActionListener(e -> {
            attract.stop();
            if (Session.user() == null) {
                SignInForm.show();
            } else {
                go.run();
            }
        });
        return b;
    }

    private Button play(String name, int mode, String uiid, String id) {
        Button b = new Button(name, uiid);
        b.setName(id);
        b.addActionListener(e -> {
            attract.stop();
            Runs.play(mode);
        });
        return b;
    }

    private Button tool(char icon, String name, com.codename1.ui.events.ActionListener<com.codename1.ui.events.ActionEvent> go) {
        Button b = new Button("", "HudButton");
        b.setName(name);
        FontImage.setMaterialIcon(b, icon, 4.5f);
        b.addActionListener(e -> {
            attract.stop();
            if (Session.user() == null && !"settings".equals(name)) {
                SignInForm.show();
            } else {
                go.actionPerformed(e);
            }
        });
        return b;
    }

    /// The day's seed for a guest, the same for everyone on the same UTC day.
    /// A signed-in player gets the server's, which an admin can override.
    static long dailySeed() {
        return System.currentTimeMillis() / 86400000L * 2654435761L + 17;
    }
}
