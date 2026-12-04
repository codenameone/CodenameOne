/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

package com.codename1.gaming.platformer.view;

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.io.JSONParser;
import com.codename1.ui.Image;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Imports a character drawn in [Aseprite](https://www.aseprite.org) (or any
/// tool that writes its sheet format, such as LibreSprite or TexturePacker's
/// "JSON (Array)") as a `SpriteSheet` and an `ActorAnimator`, so hand-drawn
/// art drops into a `PlatformArt` without any code per animation.
///
/// Export with **File > Export Sprite Sheet**: any layout, **trim off**, and
/// **JSON Data** with tags. Name each tag after the state it animates --
/// `idle`, `walk`, `run`, `jump`, `fall`, `crouch`, `crawl`, `climb`, `wall`,
/// `dash`, `glide`, `jetpack`, `swim`, `grip`, `push`, `hurt` or `dead`
/// (the `MovementState` names work too). Frame durations become the clip's
/// speed; a tag set to ping-pong plays forwards then back; `jump`, `hurt`
/// and `dead` play once, everything else loops. States with no tag fall back
/// as `ActorAnimator` always does (run to walk, fall to jump, ...).
///
/// ```java
/// import com.codename1.gaming.platformer.view.*;
/// import com.codename1.io.Util;
///
/// Image sheetImage = Image.createImage(Display.getInstance().getResourceAsStream(null, "/hero.png"));
/// String jsonText = Util.readToString(Display.getInstance().getResourceAsStream(null, "/hero.json"));
/// SheetImport hero = SheetImport.read(sheetImage, jsonText);
/// // a PlatformArt then answers sheet(actor) with hero.getSheet()
/// // and animator(actor) with hero.getAnimator()
/// ```
public final class SheetImport {
    private final SpriteSheet sheet;
    private final ActorAnimator animator = new ActorAnimator();
    private final Map<String, ActorAnimator.Clip> clips = new LinkedHashMap<String, ActorAnimator.Clip>();

    private SheetImport(SpriteSheet sheet) {
        this.sheet = sheet;
    }

    /// Reads a sheet and its JSON.
    ///
    /// #### Parameters
    ///
    /// - `image`: the exported sheet image
    /// - `json`: the exported JSON
    ///
    /// #### Returns
    ///
    /// the sheet, its animator and its clips by tag name
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a trimmed sheet, frames of different
    ///   sizes, or JSON that is not a sprite sheet
    @SuppressWarnings("unchecked")
    public static SheetImport read(Image image, String json) {
        Map<String, Object> root;
        try {
            root = new JSONParser().parseJSON(new InputStreamReader(
                    new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a sprite sheet's JSON: " + e.getMessage()); // NOPMD PreserveStackTrace - CLDC has no cause constructor; the message carries it
        }
        Object framesObj = root == null ? null : root.get("frames");
        List<Object> frames;
        if (framesObj instanceof List) {
            frames = (List<Object>) framesObj;
        } else if (framesObj instanceof Map) {
            // The "Hash" layout: frames keyed by name, in file order.
            frames = new java.util.ArrayList<Object>(((Map<String, Object>) framesObj).values());
        } else {
            throw new IllegalArgumentException("Not a sprite sheet's JSON: no frames");
        }
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("The sheet has no frames");
        }
        int fw = -1;
        int fh = -1;
        int[] index = new int[frames.size()];
        int[] durations = new int[frames.size()];
        for (int i = 0; i < frames.size(); i++) {
            Map<String, Object> f = (Map<String, Object>) frames.get(i);
            if (Boolean.TRUE.equals(f.get("trimmed")) || "true".equals(String.valueOf(f.get("trimmed")))
                    || Boolean.TRUE.equals(f.get("rotated")) || "true".equals(String.valueOf(f.get("rotated")))) {
                throw new IllegalArgumentException("Export the sheet with trimming and rotation off");
            }
            Map<String, Object> r = (Map<String, Object>) f.get("frame");
            int x = num(r.get("x"));
            int y = num(r.get("y"));
            int w = num(r.get("w"));
            int h = num(r.get("h"));
            if (fw < 0) {
                fw = w;
                fh = h;
            } else if (w != fw || h != fh) {
                throw new IllegalArgumentException("Every frame must be the same size");
            }
            if (x % fw != 0 || y % fh != 0) {
                throw new IllegalArgumentException("Frames must sit on a grid; export without padding");
            }
            int cols = image.getWidth() / fw;
            index[i] = (y / fh) * cols + x / fw;
            durations[i] = f.get("duration") == null ? 100 : num(f.get("duration"));
        }
        SheetImport out = new SheetImport(new SpriteSheet(image, fw, fh));
        Map<String, Object> meta = (Map<String, Object>) root.get("meta");
        List<Object> tags = meta == null ? null : (List<Object>) meta.get("frameTags");
        if (tags == null || tags.isEmpty()) {
            int[] all = new int[index.length];
            System.arraycopy(index, 0, all, 0, index.length);
            ActorAnimator.Clip c = new ActorAnimator.Clip(all, ticks(durations, 0, index.length - 1), true);
            out.clips.put("idle", c);
            out.animator.set(MovementState.IDLE, c);
            return out;
        }
        for (int t = 0; t < tags.size(); t++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            Map<String, Object> tag = (Map<String, Object>) tags.get(t);
            String name = String.valueOf(tag.get("name"));
            int from = Math.max(0, num(tag.get("from")));
            int to = Math.min(index.length - 1, num(tag.get("to")));
            if (to < from) {
                continue;
            }
            String dir = String.valueOf(tag.get("direction"));
            int n = to - from + 1;
            int[] seq;
            if ("pingpong".equalsIgnoreCase(dir) && n > 2) {
                seq = new int[n * 2 - 2];
                for (int i = 0; i < n; i++) {
                    seq[i] = index[from + i];
                }
                for (int i = 1; i < n - 1; i++) {
                    seq[n - 1 + i] = index[to - i];
                }
            } else {
                seq = new int[n];
                boolean reverse = "reverse".equalsIgnoreCase(dir);
                for (int i = 0; i < n; i++) {
                    seq[i] = index[reverse ? to - i : from + i];
                }
            }
            MovementState state = stateFor(name);
            boolean once = state == MovementState.JUMPING || state == MovementState.HURT
                    || state == MovementState.DEAD;
            ActorAnimator.Clip c = new ActorAnimator.Clip(seq, ticks(durations, from, to), !once);
            out.clips.put(name, c);
            if (state != null) {
                out.animator.set(state, c);
            }
        }
        return out;
    }

    /// The tag name's state, or null for a tag that is no state (an attack,
    /// a victory pose), which is still in `getClips()`.
    ///
    /// #### Parameters
    ///
    /// - `tag`: a tag name
    ///
    /// #### Returns
    ///
    /// the state, or null
    public static MovementState stateFor(String tag) {
        String t = tag.trim();
        String[][] names = {
            {"idle", "IDLE"}, {"walk", "WALKING"}, {"run", "RUNNING"}, {"crouch", "CROUCHING"},
            {"crawl", "CRAWLING"}, {"jump", "JUMPING"}, {"fall", "FALLING"}, {"wall", "WALL_CLINGING"},
            {"dash", "DASHING"}, {"climb", "CLIMBING"}, {"jetpack", "JETPACKING"}, {"glide", "GLIDING"},
            {"swim", "SWIMMING"}, {"grip", "GRIPPING"}, {"push", "PUSHING"}, {"hurt", "HURT"},
            {"dead", "DEAD"}, {"death", "DEAD"}, {"die", "DEAD"},
        };
        for (int i = 0; i < names.length; i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            if (t.equalsIgnoreCase(names[i][0]) || t.equalsIgnoreCase(names[i][1])) {
                MovementState[] all = MovementState.values();
                for (int k = 0; k < all.length; k++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
                    if (all[k].name().equals(names[i][1])) {
                        return all[k];
                    }
                }
            }
        }
        return null;
    }

    private static int ticks(int[] durations, int from, int to) {
        long sum = 0;
        for (int i = from; i <= to; i++) {
            sum += durations[i];
        }
        long avg = sum / (to - from + 1);
        return (int) Math.max(1, (avg * 60 + 500) / 1000);
    }

    private static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    /// The sheet, cut into frames.
    ///
    /// #### Returns
    ///
    /// the sheet
    public SpriteSheet getSheet() {
        return sheet;
    }

    /// The animator, with a clip for every tag that names a state.
    ///
    /// #### Returns
    ///
    /// the animator
    public ActorAnimator getAnimator() {
        return animator;
    }

    /// Every clip by tag name, including tags that are not states.
    ///
    /// #### Returns
    ///
    /// the live map
    public Map<String, ActorAnimator.Clip> getClips() {
        return clips;
    }
}
