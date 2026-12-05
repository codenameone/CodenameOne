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

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.ledge.api.PlayerDto;
import com.codenameone.examples.ledge.engage.Ads;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.net.Session;
import com.codenameone.examples.ledge.play.LedgeView;

/// The first screen: a shipped level playing itself behind the menu (the
/// solver's own run, replayed), the name, the way into the map and today's
/// challenge, and the way to everything else.
public final class HomeForm extends Form {
    private final Container layers;
    private LedgeView attract;
    private int demo;

    public HomeForm() {
        super(new BorderLayout());
        setName("home");
        setUIID("PlayForm");
        setScrollable(false);
        getToolbar().setVisible(false);
        layers = new Container(new LayeredLayout());
        demo = (int) (System.currentTimeMillis() / 1000 % LevelPack.IDS.length);
        attract = attract(demo);
        layers.add(attract);

        PlayerDto me = Session.user();
        Container menu = new Container(BoxLayout.y(), "Card");
        menu.setName("menu");
        Label title = new Label("LEDGE", "Logo");
        menu.add(FlowLayout.encloseCenter(title));
        menu.add(FlowLayout.encloseCenter(new Label(me == null ? "Run. Jump. Climb higher."
                : "Hello, " + me.displayName(), "CardText")));
        menu.add(go("Play", "Button", "play", e -> WorldMapForm.show()));
        menu.add(go("Daily challenge", "Secondary", "playDaily", e -> Runs.play(Runs.DAILY)));
        Label stars = new Label(Runs.totalStars() + " / " + LevelPack.IDS.length * 3, "Muted");
        stars.setName("totalStars");
        FontImage.setMaterialIcon(stars, FontImage.MATERIAL_STAR, Ui.iconMm(3));
        String coins = me == null ? "" : "    " + me.coins() + " coins";
        stars.setText(stars.getText() + coins);
        menu.add(FlowLayout.encloseCenter(stars));

        Container tools = new Container(new GridLayout(1, 6), "Container");
        tools.add(tool(FontImage.MATERIAL_LEADERBOARD, "boards", e -> LeaderboardForm.show()));
        tools.add(tool(FontImage.MATERIAL_STOREFRONT, "shop", e -> ShopForm.show()));
        tools.add(tool(FontImage.MATERIAL_EMOJI_EVENTS, "achievements", e -> AchievementsForm.show()));
        tools.add(tool(FontImage.MATERIAL_GROUP, "friends", e -> FriendsForm.show()));
        tools.add(tool(FontImage.MATERIAL_ARCHITECTURE, "editor", e -> EditorForm.open()));
        tools.add(tool(FontImage.MATERIAL_SETTINGS, "settings", e -> SettingsForm.show()));
        menu.add(tools);
        if (me == null) {
            menu.add(Ui.button("Sign in for the boards", "Plain", "signIn", e -> SignInForm.show()));
        } else if (me.admin()) {
            menu.add(Ui.button("Console", "Plain", "console", e -> Nav.adminConsole()));
        }

        Container front = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER));
        front.add(BorderLayout.CENTER, menu);
        Component banner = Ads.banner(Ui.adFree());
        if (banner != null) {
            front.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(banner));
        }
        layers.add(front);
        add(BorderLayout.CENTER, layers);
        addShowListener(e -> attract.start());
    }

    /// The level behind the menu. It replays the solver's log with the seed
    /// the log was recorded under, then moves on to the next level.
    private LedgeView attract(int index) {
        LedgeView v = new LedgeView(index, 1);
        v.setName("attract");
        v.setFocusable(false);
        v.setAutopilot(LevelPack.demo(index));
        v.setHost(new LedgeView.Host() {
            @Override
            public void hudChanged(LedgeView view) {
                // The menu shows no HUD.
            }

            @Override
            public void finished(LedgeView view) {
                next();
            }
        });
        return v;
    }

    private void next() {
        if (getComponentForm() == null || attract.getParent() == null) {
            return;
        }
        attract.stop();
        demo = (demo + 1) % LevelPack.IDS.length;
        LedgeView fresh = attract(demo);
        layers.replace(attract, fresh, null);
        attract = fresh;
        attract.start();
    }

    private Button go(String text, String uiid, String name, final ActionListener<ActionEvent> action) {
        Button b = new Button(text, uiid);
        b.setName(name);
        b.addActionListener(e -> {
            attract.stop();
            action.actionPerformed(e);
        });
        return b;
    }

    private Button tool(char icon, final String name, final ActionListener<ActionEvent> go) {
        Button b = new Button("", "HudButton");
        b.setName(name);
        FontImage.setMaterialIcon(b, icon, 4.5f);
        b.addActionListener(e -> {
            attract.stop();
            if (Session.user() == null && !"settings".equals(name) && !"editor".equals(name)) {
                SignInForm.show();
            } else {
                go.actionPerformed(e);
            }
        });
        return b;
    }
}
