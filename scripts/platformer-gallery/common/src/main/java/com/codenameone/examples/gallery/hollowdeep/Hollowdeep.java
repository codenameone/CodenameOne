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
package com.codenameone.examples.gallery.hollowdeep;

import com.codename1.gaming.TouchControls;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.EntityFactory;
import com.codename1.gaming.platformer.GameRules;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.LevelJson;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WeaponAbility;
import com.codename1.gaming.platformer.DashAbility;
import com.codename1.ui.Component;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameView;
import com.codenameone.examples.gallery.Res;
import java.util.List;
import java.util.Map;

/// A Metroidvania: one connected map of rooms, read from `hd_level.json`.
/// The way out is in sight from the first room and out of reach; each relic
/// -- a gun, a dash, a second jump -- opens the next part of the map.
///
/// What it shows of the engine: an `EntityFactory` adding a game's own
/// entity (`Relic`), `GameRules`-style counters (relics found), enemies
/// whose defeat opens a gate (`"opens"`), an aimed gun (`WeaponAbility`,
/// eight-way), swimming and ladders, and the camera locked to the room the
/// hero is in (`PlatformCamera.setBounds`), with a minimap of the rooms seen.
public class Hollowdeep extends Game {
    /// The counter holding the relics found.
    public static final int RELICS = 0;

    private LevelData level;
    private int[][] rooms;
    private boolean[] seen;
    private int room = -1;

    @Override
    public String id() {
        return "hollowdeep";
    }

    @Override
    public String title() {
        return "Hollowdeep";
    }

    @Override
    public String tagline() {
        return "Explore a buried ruin. Each relic opens a way you could not take before.";
    }

    @Override
    public String[] features() {
        return new String[] {"Metroidvania", "Room camera", "Minimap", "Aimed gun", "Custom entity"};
    }

    @Override
    public boolean usesDash() {
        return true;
    }

    @Override
    public boolean usesFire() {
        return true;
    }

    @Override
    public String prefix() {
        return "hd";
    }

    @Override
    public PlatformWorld createWorld(long seed) {
        if (level == null) {
            level = LevelData.parse(Res.text("/hd_level.json"));
            List<Object> list = LevelJson.list(level.getJson(), "rooms");
            rooms = new int[list.size()][];
            for (int i = 0; i < rooms.length; i++) {
                rooms[i] = new int[4];
                Object o = list.get(i);
                if (o instanceof List) {
                    List<?> r = (List<?>) o;
                    for (int k = 0; k < 4 && k < r.size(); k++) {
                        // LevelJson reads every number as 16.16 fixed point.
                        rooms[i][k] = r.get(k) instanceof Number ? ((Number) r.get(k)).intValue() >> 16 : 0;
                    }
                }
            }
        }
        seen = new boolean[rooms.length];
        room = -1;
        PlatformWorld w = level.createWorld(seed, new EntityFactory() {
            @Override
            public LevelEntity create(String id, String type, int x, int y, int tileSize, Map<String, Object> spec) {
                if ("relic".equals(type)) {
                    return new Relic(id, LevelJson.str(spec, "name", "dash"), x, y, tileSize);
                }
                return null;
            }
        });
        w.setRules(new SealedPortal());
        return w;
    }

    /// The portal out stays sealed until all three relics are found, so the
    /// map cannot be finished by a shortcut that skips one.
    public static final class SealedPortal extends GameRules {
        @Override
        public boolean reachesGoal(PlatformWorld world, Actor actor) {
            return world.isPlayer(actor) && world.getCounter(RELICS) >= 3;
        }
    }

    /// The rooms, as tile rectangles `{col, row, cols, rows}`.
    public int[][] getRooms() {
        return rooms;
    }

    /// Whether the hero has been in room `i`.
    public boolean isSeen(int i) {
        return seen != null && i < seen.length && seen[i];
    }

    /// The room the hero is in, or -1.
    public int getRoom() {
        return room;
    }

    @Override
    public double visibleRows() {
        return 12;
    }

    @Override
    public void onTick(GameView view) {
        PlatformWorld w = view.getWorld();
        Actor p = w.getPlayer();
        if (p == null) {
            return;
        }
        Body b = p.getBody();
        int ts = w.getGrid().getTileSize();
        int col = (b.x + b.w / 2) / ts;
        int row = (b.y + b.h / 2) / ts;
        for (int i = 0; i < rooms.length; i++) {
            int[] r = rooms[i];
            if (col >= r[0] && col < r[0] + r[2] && row >= r[1] && row < r[1] + r[3] && i != room) {
                room = i;
                seen[i] = true;
                double px = ts >> 16;
                view.getPlatformCamera().setBounds(r[0] * px, r[1] * px, (r[0] + r[2]) * px, (r[1] + r[3]) * px);
            }
        }
    }

    @Override
    public void touchControls(GameView view, TouchControls tc, float unit) {
        tc.addJoystick(unit * 1.15f, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5f);
        tc.addButton(' ', unit * 0.85f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.45f, unit * 0.5f)
                .setLabel("JUMP");
        tc.addButton('x', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.6f, unit * 2.25f)
                .setLabel("FIRE");
        tc.addButton('z', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 2.4f, unit * 0.35f)
                .setLabel("DASH");
    }

    @Override
    public String hud(PlatformWorld w) {
        Actor p = w.getPlayer();
        int hp = p != null && p.getHealth() != null ? p.getHealth().getCurrent() : 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            sb.append(i < hp ? '|' : '.');
        }
        String gear = (p != null && p.getAbility(WeaponAbility.class) != null ? " GUN" : "")
                + (p != null && p.getAbility(DashAbility.class) != null ? " DASH" : "");
        return "HP " + sb + "   Relics " + w.getCounter(RELICS) + "/3" + gear + "   Shards " + w.getCoins();
    }

    @Override
    public Component overlay(GameView view) {
        return new Minimap(this, view);
    }

    @Override
    public String finishTitle(PlatformWorld w) {
        return w.isComplete() ? "Out of the deep" : "Lost in the dark";
    }

    @Override
    public String finishLine(PlatformWorld w) {
        int s = w.getTick() / 60;
        return w.getCounter(RELICS) + " relics, " + w.getCoins() + " shards, " + (s / 60) + ":"
                + (s % 60 < 10 ? "0" : "") + (s % 60);
    }
}
