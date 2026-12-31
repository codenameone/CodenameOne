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
package com.codenameone.examples.tells.play;

import com.codename1.gaming.GameView;
import com.codename1.gaming.Model;
import com.codename1.gaming.ParticleEmitter;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Material;
import com.codename1.gpu.Matrix4;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PostProcess;
import com.codename1.gpu.Primitives;
import com.codename1.gpu.RenderState;
import com.codename1.gpu.Texture;
import com.codename1.ui.Image;
import com.codenameone.examples.tells.poker.Card;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The table in 3D: felt, chips, cards that arc out of the dealer's hand and
/// flip over, the characters sitting around it, the venue's wall behind, and
/// Cigar Sal's smoke drifting across the whole thing.
///
/// The view knows nothing about poker rules. It is told what to show --
/// [#dealHole], [#dealBoard], [#bet], [#reveal], [#award] and so on -- by
/// whoever runs the game: [Table] on this phone, or the server through the
/// online driver. Commands may come from any thread; they are queued and
/// applied at the start of the next frame, on the render thread.
///
/// Seat 0 is always the player, at the near edge of the table. The text
/// over the scene -- names, stacks, speech bubbles -- is the [Hud]'s, which
/// reads [#seats] and asks [#project] where things are on screen.
public class TableView extends GameView {
    public static final int SEATS = 6;
    static final float CARD_W = 0.62f;
    static final float CARD_H = 0.87f;
    private static final float FOV = 46f;
    private static final float ELEVATION = 44f;
    /// The transparent margin round every card picture, in texture pixels.
    private static final int CARD_PAD = 8;
    private static final float CARD_PAD_W = (Paint.CARD_W + CARD_PAD * 2f) / Paint.CARD_W;
    private static final float CARD_PAD_H = (Paint.CARD_H + CARD_PAD * 2f) / Paint.CARD_H;
    private static final float RAIL = 0.17f;

    /// Something that moves the game on once a frame, on the render thread.
    public interface Ticker {
        void tick(float dt);
    }

    /// What the [Hud] shows at a seat. Written on the render thread, read on
    /// the EDT: a frame-old name or stack is fine.
    public static final class SeatView {
        public volatile String name;
        public volatile Cast.Character who;
        public volatile int chips;
        public volatile int bet;
        public volatile String status;
        public volatile boolean present;
        public volatile boolean folded;
        public volatile boolean turn;
        public volatile boolean dealer;
        public volatile boolean away;
        public volatile String bubble;
        public volatile float bubbleLeft;
        /// Where the seat's name plate goes, in view pixels.
        public volatile float plateX;
        public volatile float plateY;
        /// Where its bet pile is, in view pixels.
        public volatile float betX;
        public volatile float betY;
    }

    public final SeatView[] seats = new SeatView[SEATS];
    public volatile int pot;
    public volatile float potX;
    public volatile float potY;
    /// The hand the board shows at a showdown, for the HUD's center line.
    public volatile String headline;
    public volatile float headlineLeft;

    private final Venue venue;
    private final String backStyle;
    private final List<Runnable> queue = new ArrayList<Runnable>();
    private Ticker ticker;
    private Runnable frameListener;

    // ---- the world ---------------------------------------------------------
    private GraphicsDevice device;
    private Mesh quad;
    private Mesh disc;
    private Material backMaterial;
    private final Map<Integer, Material> faces = new HashMap<Integer, Material>();
    private final Material[] chipMaterials = new Material[4];
    private Model felt;
    private Model rail;
    private Model apron;
    private float builtA;
    private Model wall;
    private Model floor;
    private Model button;
    private final Model[] portraits = new Model[SEATS];
    private final Image[] portraitImages = new Image[SEATS];
    private final Cast.Character[] portraitOf = new Cast.Character[SEATS];
    private ParticleEmitter smoke;
    private ParticleEmitter ember;
    private ParticleEmitter dust;
    private ParticleEmitter coins;
    private float rx = 3.2f;
    private float rz = 2.2f;
    private float time;
    private float puff;
    private int smoker = -1;
    private final float[] viewProj = new float[16];
    private int buttonSeat = -1;

    private final List<CardBody> cards = new ArrayList<CardBody>();
    private final List<CardBody> spare = new ArrayList<CardBody>();
    private final ChipPile[] bets = new ChipPile[SEATS];
    private ChipPile potPile;
    private final List<Flight> flights = new ArrayList<Flight>();
    private float dealClock;

    /// A card on the table. Its place is a seat-relative spot that is turned
    /// into world space every frame, so a rotation of the phone moves it.
    final class CardBody {
        /// The back, and the face glued to it back to back: two quads, each
        /// culled from behind, so whichever side faces the camera is the one
        /// drawn and a flip never swaps a texture mid-turn.
        Model model;
        Model front;
        Card card;
        /// -1 for the board, else the seat it belongs to.
        int seat;
        int index;
        float fromX;
        float fromY;
        float fromZ;
        float t = 1;
        float delay;
        float flight = 0.35f;
        float flip;
        float flipTarget;
        float spin;
        boolean mucked;
        float fade = 1;
    }

    /// A pile of chips: up to a dozen discs, stacked.
    final class ChipPile {
        final List<Model> discs = new ArrayList<Model>();
        int amount;

        void set(int amount) {
            this.amount = amount;
            int n = amount <= 0 ? 0 : Math.min(12, 1 + (int) (com.codename1.util.MathUtil.log(amount / 5.0 + 1) * 2.2));
            while (discs.size() < n) {
                Model m = new Model(disc, chipMaterials[discs.size() % chipMaterials.length]);
                m.setScale(0.17f, 0.04f, 0.17f);
                addModel(m);
                discs.add(m);
            }
            while (discs.size() > n) {
                removeModel(discs.remove(discs.size() - 1));
            }
        }

        void place(float x, float z) {
            for (int i = 0; i < discs.size(); i++) {
                // Two columns once it is tall, so a big pot looks big.
                float ox = i >= 7 ? 0.2f : 0;
                int level = i >= 7 ? i - 7 : i;
                discs.get(i).setPosition(x + ox, 0.03f + level * 0.045f, z);
            }
        }
    }

    /// Chips in the air between two places.
    final class Flight {
        final List<Model> discs = new ArrayList<Model>();
        float x0;
        float z0;
        float x1;
        float z1;
        float t;
        float delay;
        Runnable landed;
    }

    public TableView(Venue venue, String backStyle) {
        this.venue = venue;
        this.backStyle = backStyle;
        for (int i = 0; i < SEATS; i++) {
            seats[i] = new SeatView();
        }
        setClearColor(0xff000000 | venue.floor);
        getCamera().setPerspective(FOV, 0.1f, 120f);
    }

    public Venue getVenue() {
        return venue;
    }

    /// The game this view shows, moved on once a frame.
    public void setTicker(Ticker ticker) {
        this.ticker = ticker;
    }

    /// Called after every frame, on the render thread; the HUD repaints from it.
    public void setFrameListener(Runnable frameListener) {
        this.frameListener = frameListener;
    }

    // ---- commands ----------------------------------------------------------

    /// Queues a change for the next frame.
    public void post(Runnable r) {
        synchronized (queue) {
            queue.add(r);
        }
    }

    /// Sits a character at a seat, or empties it with null.
    public void seat(final int seat, final String name, final Cast.Character who, final int chips) {
        post(() -> {
            SeatView s = seats[seat];
            s.name = name;
            s.who = who;
            s.chips = chips;
            s.present = name != null;
            s.folded = false;
            s.status = null;
            if (seat != 0) {
                setPortrait(seat, name == null ? null : who);
            }
        });
    }

    /// Clears the last hand away and marks the dealer.
    public void newHand(final int dealer, final int[] stacks) {
        post(() -> {
            for (CardBody c : cards) {
                c.mucked = true; // NOPMD LateCallback - the table plays its queue in order
            }
            for (int i = 0; i < SEATS; i++) {
                SeatView s = seats[i];
                s.folded = false;
                s.status = null;
                s.bet = 0;
                s.turn = false;
                s.dealer = i == dealer;
                if (stacks != null && i < stacks.length) {
                    s.chips = stacks[i];
                }
                if (bets[i] != null) {
                    bets[i].set(0);
                }
            }
            if (potPile != null) {
                potPile.set(0);
            }
            pot = 0; // NOPMD LateCallback - the table plays its queue in order
            headline = null;
            buttonSeat = dealer;
            dealClock = 0.25f;
        });
    }

    /// Deals one hole card to a seat. `card` is null for one dealt face down
    /// to somebody else.
    public void dealHole(final int seat, final int index, final Card card) {
        post(() -> {
            CardBody b = newCard(card, seat, index);
            b.delay = dealClock; // NOPMD LateCallback - the table plays its queue in order
            dealClock += 0.09f;
            if (seat == 0 && card != null) {
                // Yours turn over as they land.
                b.flipTarget = 180; // NOPMD LateCallback - the table plays its queue in order
            }
            Sfx.later(Sfx.DEAL, b.delay);
        });
    }

    /// Deals board cards, face up, after sweeping the bets into the pot.
    public void dealBoard(final Card[] dealt) {
        post(() -> {
            sweepNow();
            int have = 0;
            for (CardBody c : cards) {
                if (c.seat < 0 && !c.mucked) {
                    have++;
                }
            }
            float delay = 0.35f;
            for (int i = 0; i < dealt.length; i++) {
                CardBody b = newCard(dealt[i], -1, have + i);
                b.delay = delay; // NOPMD LateCallback - the table plays its queue in order
                b.flipTarget = 180; // NOPMD LateCallback - the table plays its queue in order
                b.flight = 0.4f; // NOPMD LateCallback - the table plays its queue in order
                delay += 0.16f;
                Sfx.later(Sfx.SNAP, b.delay);
            }
        });
    }

    /// A seat put `amount` more chips in. `status` is what the HUD says
    /// (CALL, RAISE 200, ALL IN).
    public void bet(final int seat, final int amount, final String status) {
        post(() -> {
            SeatView s = seats[seat];
            s.status = status;
            if (amount <= 0) {
                return;
            }
            s.chips = Math.max(0, s.chips - amount);
            s.bet += amount;
            final int total = s.bet;
            fly(seatX(seat, 0.98f), seatZ(seat, 0.98f), seatX(seat, 0.62f), seatZ(seat, 0.62f), 0,
                    () -> bets[seat].set(total));
            Sfx.play(Sfx.CHIP);
        });
    }

    /// A seat checked or folded: no chips move.
    public void say(final int seat, final String status, final boolean folded) {
        post(() -> {
            SeatView s = seats[seat];
            s.status = status;
            if (folded) {
                s.folded = true;
                for (CardBody c : cards) {
                    if (c.seat == seat && !c.mucked) {
                        muck(c);
                    }
                }
            }
        });
    }

    /// Corrects a seat's stack and presence from the server, between hands.
    public void sync(final int seat, final int chips, final boolean away) {
        post(() -> {
            seats[seat].chips = chips;
            seats[seat].away = away;
        });
    }

    /// Whose turn it is, or -1.
    public void turn(final int seat) {
        post(() -> {
            for (int i = 0; i < SEATS; i++) {
                seats[i].turn = i == seat;
            }
        });
    }

    /// A seat's cards turn over at a showdown.
    public void reveal(final int seat, final Card[] shown) {
        post(() -> {
            int k = 0;
            for (CardBody c : cards) {
                if (c.seat == seat && !c.mucked && k < shown.length) {
                    c.card = shown[c.index < shown.length ? c.index : k];
                    c.flipTarget = 180;
                    k++;
                }
            }
            Sfx.play(Sfx.SNAP);
        });
    }

    /// The pot, or a share of it, goes to a seat.
    public void award(final int seat, final int amount, final String line) {
        post(() -> {
            sweepNow();
            if (line != null) {
                headline = line; // NOPMD LateCallback - the table plays its queue in order
                headlineLeft = 2.6f; // NOPMD LateCallback - the table plays its queue in order
            }
            final SeatView s = seats[seat];
            final int left = Math.max(0, pot - amount);
            fly(0, potZ(), seatX(seat, 0.98f), seatZ(seat, 0.98f), 0.25f, () -> {
                s.chips += amount;
                pot = left; // NOPMD LateCallback - the table plays its queue in order
                potPile.set(left);
                if (seat == 0) {
                    celebrate(amount);
                }
            });
            Sfx.later(Sfx.BELL, 0.25f);
        });
    }

    /// A speech bubble over a seat.
    public void speak(final int seat, final String line) {
        post(() -> {
            seats[seat].bubble = line; // NOPMD LateCallback - the table plays its queue in order
            seats[seat].bubbleLeft = 3.2f + line.length() * 0.04f; // NOPMD LateCallback - the table plays its queue in order
        });
    }

    /// A line across the middle of the table for a while.
    public void announce(final String line) {
        post(() -> {
            headline = line; // NOPMD LateCallback - the table plays its queue in order
            headlineLeft = 2.4f; // NOPMD LateCallback - the table plays its queue in order
        });
    }

    /// A thrown emote: a burst of colour from one seat landing on another.
    public void splat(final int from, final int at, final int color) {
        post(() -> {
            if (coins == null) {
                return;
            }
            float x = portraitX(at);
            float z = portraitZ(at);
            coins.setColor(0xff000000 | color);
            coins.burst(x, at == 0 ? 0.6f : 1.0f, z, 26);
            Sfx.play(Sfx.SPLAT);
        });
    }

    // ---- the frame ---------------------------------------------------------

    @Override
    protected void onSetup(GraphicsDevice device) {
        this.device = device;
        quad = Primitives.quad(device, 1f);
        disc = ChipMesh.create(40);
        backMaterial = cardMaterial(Paint.back(backStyle));
        // Every face is painted now, not at its first flip, so a turn never
        // waits on a paint and an upload.
        for (int id = 0; id < 52; id++) {
            face(Card.of(id));
        }
        // Ivory, oxblood, navy and black clay, each with its edge inserts.
        int[] chipColors = {0xe6e0d2, 0x8a1d2a, 0x1e3a68, 0x17191e};
        for (int i = 0; i < chipColors.length; i++) {
            chipMaterials[i] = new Material(Material.Type.PBR).setColor(0xffffffff).setRoughness(0.42f)
                    .setTexture(device.createTexture(Paint.chip(chipColors[i])))
                    .setRenderState(RenderState.opaque().setCullMode(RenderState.CullMode.NONE));
        }
        // One warm lamp over the table, everything else falling to dark:
        // soft shadows under the rail, the cards and the chips, the tone
        // mapped and graded the way a photograph of a card room is.
        getLight().setDirection(-0.18f, -1f, -0.42f).setColor(0xfff6e2c0).setAmbientColor(0xff2a2e36)
                .setShadows(true).setShadowMap(2048, 7f).setShadowStyle(0.62f, 0.0015f).setShadowSoftness(2.2f);
        getLight().setShadowCenter(0, 0, 0.4f);
        getEnvironment().setHemisphere(0xff4a4236, 0xff0c0d10).setToneMapping(true).setExposure(0.95f);
        setPostProcess(new PostProcess().setFxaa(true).setBloom(0.86f, 0.32f)
                .setGrade(1.1f, 0.82f, 0xff07090d, 0xfffff1dc).setVignette(0.62f).setGrain(0.018f));
        floor = new Model(quad, new Material(Material.Type.PBR).setColor(0xffffffff).setRoughness(0.9f)
                .setTexture(device.createTexture(Paint.floor(venue, 256, 256))).setReceiveShadows(true));
        floor.getMaterial().setCastShadows(false);
        addModel(floor);
        wall = new Model(quad, textured(Paint.wall(venue, 1024, 384)));
        addModel(wall);
        button = new Model(disc, new Material(Material.Type.PBR).setColor(0xffffffff).setRoughness(0.35f)
                .setTexture(device.createTexture(Paint.dealer()))
                .setRenderState(RenderState.opaque().setCullMode(RenderState.CullMode.NONE)));
        button.setScale(0.16f, 0.03f, 0.16f);
        addModel(button);
        for (int i = 0; i < SEATS; i++) {
            bets[i] = new ChipPile();
        }
        potPile = new ChipPile();
        smoke = new ParticleEmitter(device, 160).setColor(0x70c8c4bc).setAdditive(false)
                .setSpeed(0.05f, 0.18f).setLifetime(2.6f, 4.2f).setSize(0.08f, 1.1f)
                .setGravity(-0.12f).setDrag(0.4f).setDirection(0.35f, 1f, 0.25f, 30f);
        smoke.addTo(this);
        ember = new ParticleEmitter(device, 24).setColor(0xffff7a2a).setAdditive(true)
                .setSpeed(0.02f, 0.08f).setLifetime(0.2f, 0.4f).setSize(0.07f, 0.02f).setGravity(-0.2f);
        ember.addTo(this);
        dust = new ParticleEmitter(device, 90).setColor(0x30fff0c0).setAdditive(true)
                .setSpeed(0.01f, 0.05f).setLifetime(5f, 8f).setSize(0.03f, 0.05f).setGravity(-0.01f);
        dust.addTo(this);
        coins = new ParticleEmitter(device, 160).setColor(0xffffd34a).setAdditive(false)
                .setSpeed(1.4f, 3.2f).setLifetime(0.9f, 1.6f).setSize(0.12f, 0.08f).setGravity(5f)
                .setDirection(0f, 1f, 0f, 40f);
        coins.addTo(this);
    }

    @Override
    protected void update(double deltaSeconds) {
        float dt = (float) Math.min(0.1, deltaSeconds);
        time += dt;
        if (ticker != null) {
            ticker.tick(dt);
        }
        drain();
        Sfx.tick(dt);
        if (device == null) {
            return;
        }
        layout();
        animateCards(dt);
        animateFlights(dt);
        atmosphere(dt);
        for (int i = 0; i < SEATS; i++) {
            SeatView s = seats[i];
            if (s.bubbleLeft > 0) {
                s.bubbleLeft -= dt;
                if (s.bubbleLeft <= 0) {
                    s.bubble = null;
                }
            }
        }
        if (headlineLeft > 0) {
            headlineLeft -= dt;
            if (headlineLeft <= 0) {
                headline = null;
            }
        }
        if (frameListener != null) {
            frameListener.run();
        }
    }

    private void drain() {
        List<Runnable> now;
        synchronized (queue) {
            if (queue.isEmpty()) {
                return;
            }
            now = new ArrayList<Runnable>(queue);
            queue.clear();
        }
        if (device == null) {
            // Not set up yet: try again next frame.
            synchronized (queue) {
                queue.addAll(0, now);
            }
            return;
        }
        for (Runnable r : now) {
            r.run();
        }
    }

    /// Shapes the table to the screen -- a tall oval on a phone held upright,
    /// a wide one on its side -- and backs the camera off until it all fits.
    private void layout() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        float aspect = (float) w / h;
        // The table keeps a real table's proportions whatever the screen:
        // held upright, its long side runs away from you, and perspective
        // does the rest. The room fills what is left.
        if (aspect < 1) {
            rx = 1.75f;
            rz = 3.0f;
        } else {
            rx = 3.0f;
            rz = 1.7f;
        }
        if (builtA != rx) {
            buildTable();
        }
        double half = Math.tan(Math.toRadians(FOV / 2));
        // Wide, the seats beside the table must fit too, not only the table.
        float distW = (float) ((rx + (aspect < 1 ? 0.75f : 1.6f)) / (aspect * half));
        float distH = (float) ((rz * 0.95f + 0.6f) / half);
        float dist = Math.max(distW, distH);
        double el = Math.toRadians(ELEVATION);
        float tz = 0.35f;
        float ex = 0;
        float ey = (float) (Math.sin(el) * dist);
        float ez = tz + (float) (Math.cos(el) * dist);
        getCamera().setPosition(ex, ey, ez).setTarget(0, 0, tz);
        float[] proj = Matrix4.perspective((float) Math.toRadians(FOV), aspect, 0.1f, 120f);
        float[] view = Matrix4.lookAt(ex, ey, ez, 0, 0, tz, 0, 1, 0);
        Matrix4.multiply(proj, view, viewProj);

        floor.setPosition(0, -0.75f, 0).setRotation(-90, 0, 0).setScale(40, 40, 1);
        // The wall stands behind the far seats, leaning toward the camera so
        // its sign reads.
        // The camera looks down at the table, so the top of the screen meets
        // the wall low down: it stands close behind the far seats, short,
        // with its sign where that view reaches.
        float wallZ = -rz - 1.5f;
        float wallH = 3.6f;
        wall.setPosition(0, -0.35f, wallZ).setRotation(-6, 0, 0).setScale(wallH * 3.2f, wallH, 1);
        if (buttonSeat >= 0) {
            button.setVisible(true);
            button.setPosition(seatX(buttonSeat, 0.78f) + 0.32f, 0.04f, seatZ(buttonSeat, 0.78f));
        } else {
            button.setVisible(false);
        }
        for (int i = 0; i < SEATS; i++) {
            if (portraits[i] != null) {
                float bob = seats[i].turn ? (float) Math.sin(time * 6) * 0.03f : 0;
                // Stood on its edge, leaning back toward the lamp and you.
                portraits[i].setPosition(portraitX(i), 0.62f + bob, portraitZ(i))
                        .setRotation(90 - ELEVATION * 0.6f, 0, 0).setScale(tokenSize(), 0.05f, tokenSize());
                portraits[i].setVisible(seats[i].present && !seats[i].away);
            }
            bets[i].place(seatX(i, 0.62f), seatZ(i, 0.62f));
            // Your plate sits on the rail; everyone else's hangs under their
            // medallion like a name badge (the Hud aligns its top here).
            float[] plate = i == 0 ? project(seatX(0, 1.12f), 0, seatZ(0, 1.12f))
                    : project(portraitX(i), 0.2f, portraitZ(i));
            seats[i].plateX = plate[0];
            seats[i].plateY = plate[1];
            float[] b = project(seatX(i, 0.62f), 0, seatZ(i, 0.62f) + 0.22f);
            seats[i].betX = b[0];
            seats[i].betY = b[1];
        }
        potPile.place(0, potZ());
        float[] p = project(0.0f, 0, potZ() + 0.3f);
        potX = p[0];
        potY = p[1];
    }

    private void animateCards(float dt) {
        for (int i = cards.size() - 1; i >= 0; i--) {
            CardBody c = cards.get(i);
            if (c.delay > 0) {
                c.delay -= dt;
                c.model.setVisible(false);
                c.front.setVisible(false);
                continue;
            }
            c.model.setVisible(true);
            c.front.setVisible(true);
            if (c.t < 1) {
                c.t = Math.min(1, c.t + dt / c.flight);
            }
            if (c.flip != c.flipTarget && c.t > 0.75f) {
                // Ease out: quick off the felt, settling softly at the end.
                float diff = c.flipTarget - c.flip;
                float step = Math.max(dt * 90, Math.abs(diff) * Math.min(1, dt * 9));
                c.flip = diff > 0 ? Math.min(c.flipTarget, c.flip + step) : Math.max(c.flipTarget, c.flip - step);
            }
            if (c.mucked) {
                c.fade -= dt * 2.4f;
                if (c.fade <= 0) {
                    removeModel(c.model);
                    removeModel(c.front);
                    cards.remove(i);
                    c.model = null;
                    c.front = null;
                    spare.add(c);
                    continue;
                }
            }
            place(c);
        }
    }

    /// Puts a card where it is in its flight: an arc from the dealer up and
    /// over to its spot, spinning flat, lifting as it turns over.
    private void place(CardBody c) {
        float tx;
        float tz;
        float ty = 0.02f + c.index * 0.002f;
        float tilt = 0;
        float scale = 1;
        float yaw;
        if (c.seat < 0) {
            tx = (c.index - 2) * (CARD_W + 0.1f);
            tz = boardZ();
            yaw = 0;
        } else if (c.seat == 0) {
            tx = (c.index - 0.5f) * CARD_W * 1.05f;
            // Held up off the rail, clear of the action bar on a tall table.
            tz = Math.min(rz * 0.72f, 2.35f);
            ty = 0.35f + c.index * 0.01f;
            tilt = 42;
            // Held up in front of you; less so across a wide table.
            scale = rx > 2 ? 1.05f : 1.5f;
            yaw = c.index == 0 ? 6 : -6;
        } else {
            float off = (c.index - 0.5f) * 0.28f;
            tx = seatX(c.seat, 0.72f) + off;
            tz = seatZ(c.seat, 0.72f);
            yaw = (float) (c.seat * 60) + (c.index == 0 ? 8 : -8);
        }
        if (c.mucked) {
            // Slides into the middle and sinks.
            float k = 1 - c.fade;
            tx = tx * (1 - k);
            tz = tz * (1 - k) + boardZ() * k;
            ty = ty * (1 - k);
            scale *= Math.max(0.05f, c.fade);
        }
        float t = ease(c.t);
        float x = c.fromX + (tx - c.fromX) * t;
        float z = c.fromZ + (tz - c.fromZ) * t;
        float y = c.fromY + (ty - c.fromY) * t + (float) Math.sin(Math.PI * t) * 0.6f;
        float lift = (float) Math.sin(Math.toRadians(c.flip)) * 0.3f * scale;
        float spin = (1 - t) * c.spin;
        // One continuous turn about the card's own width: the back lies at
        // -90 and turns away, the face starts 180 behind it and ends at -90.
        float ax = -90 + tilt - c.flip;
        float sx = CARD_W * scale * CARD_PAD_W;
        float sy = CARD_H * scale * CARD_PAD_H;
        c.model.setPosition(x, y + lift, z).setRotation(ax, yaw + spin, 0).setScale(sx, sy, 1);
        c.front.setPosition(x, y + lift, z).setRotation(ax + 180, yaw + spin, 0).setScale(sx, sy, 1);
        c.front.setMaterial(c.card != null ? face(c.card) : backMaterial);
    }

    private void animateFlights(float dt) {
        for (int i = flights.size() - 1; i >= 0; i--) {
            Flight f = flights.get(i);
            if (f.delay > 0) {
                f.delay -= dt;
                continue;
            }
            f.t = Math.min(1, f.t + dt / 0.4f);
            float t = ease(f.t);
            for (int k = 0; k < f.discs.size(); k++) {
                float lag = Math.max(0, Math.min(1, t * 1.2f - k * 0.05f));
                float x = f.x0 + (f.x1 - f.x0) * lag;
                float z = f.z0 + (f.z1 - f.z0) * lag;
                float y = 0.05f + (float) Math.sin(Math.PI * lag) * 0.5f + k * 0.04f;
                f.discs.get(k).setPosition(x, y, z);
            }
            if (f.t >= 1) {
                for (Model m : f.discs) {
                    removeModel(m);
                }
                flights.remove(i);
                if (f.landed != null) {
                    f.landed.run();
                }
            }
        }
    }

    /// Smoke off the cigar, the ember that glows when he draws on it, and
    /// dust turning in the light over the felt.
    private void atmosphere(float dt) {
        if (smoker >= 0 && seats[smoker].present && !seats[smoker].away) {
            float tipX = portraitX(smoker) + 0.38f;
            float tipY = 0.68f;
            float tipZ = portraitZ(smoker) + 0.12f;
            puff -= dt;
            // He draws on it every few seconds: a bright ember, then a cloud.
            float cycle = time % 5.5f;
            if (cycle < 0.6f && ember != null) {
                ember.burst(tipX, tipY, tipZ, 1);
            }
            if (puff <= 0) {
                int n = cycle > 0.6f && cycle < 1.4f ? 3 : 1;
                smoke.burst(tipX, tipY, tipZ, n);
                puff = (0.16f + (1 - venue.haze) * 0.2f);
            }
        }
        if (venue.haze > 0.2f && dust.getLiveCount() < 50 * venue.haze) {
            float x = (float) (Math.sin(time * 13.7) * rx * 0.8);
            float z = (float) (Math.cos(time * 7.3) * rz * 0.8);
            dust.burst(x, 0.4f + (float) Math.abs(Math.sin(time * 3.1)) * 1.6f, z, 1);
        }
        smoke.update(dt, getCamera());
        ember.update(dt, getCamera());
        dust.update(dt, getCamera());
        coins.update(dt, getCamera());
    }

    // ---- helpers -----------------------------------------------------------

    private CardBody newCard(Card card, int seat, int index) {
        CardBody b = spare.isEmpty() ? new CardBody() : spare.remove(spare.size() - 1);
        b.model = new Model(quad, backMaterial);
        b.model.setVisible(false);
        addModel(b.model);
        b.front = new Model(quad, card != null ? face(card) : backMaterial); // NOPMD LateCallback - the table plays its queue in order
        b.front.setVisible(false);
        addModel(b.front);
        b.card = card;
        b.seat = seat;
        b.index = index;
        // The dealer's hand: the far side of the table, a little above it.
        b.fromX = 0;
        b.fromY = 0.5f;
        b.fromZ = -rz * 0.55f;
        b.t = 0;
        b.delay = 0;
        b.flight = 0.35f;
        b.flip = 0;
        b.flipTarget = 0;
        b.spin = 200 + index * 40;
        b.mucked = false;
        b.fade = 1;
        cards.add(b);
        return b;
    }

    private void muck(CardBody c) {
        c.mucked = true;
        c.flipTarget = c.flip > 90 ? c.flip : 0;
    }

    private void sweepNow() {
        int total = pot;
        for (int i = 0; i < SEATS; i++) {
            SeatView s = seats[i];
            if (s.bet > 0) {
                total += s.bet;
                s.bet = 0;
                fly(seatX(i, 0.62f), seatZ(i, 0.62f), 0, potZ(), 0, null);
                bets[i].set(0);
            }
        }
        final int now = total;
        pot = now;
        if (potPile != null) {
            potPile.set(now);
        }
    }

    private void fly(float x0, float z0, float x1, float z1, float delay, Runnable landed) {
        Flight f = new Flight();
        f.x0 = x0;
        f.z0 = z0;
        f.x1 = x1;
        f.z1 = z1;
        f.delay = delay;
        f.landed = landed;
        for (int k = 0; k < 4; k++) {
            Model m = new Model(disc, chipMaterials[k % chipMaterials.length]);
            m.setScale(0.15f, 0.03f, 0.15f);
            m.setPosition(x0, 0.05f, z0);
            addModel(m);
            f.discs.add(m);
        }
        flights.add(f);
    }

    private void celebrate(int amount) {
        if (coins != null) {
            coins.setColor(0xffd6b46a);
            coins.burst(0, 0.4f, rz * 0.6f, Math.min(120, 20 + amount / 20));
        }
    }

    private void setPortrait(int seat, Cast.Character who) {
        if (portraits[seat] != null) {
            removeModel(portraits[seat]);
            portraits[seat] = null;
        }
        portraitOf[seat] = who;
        if (smoker == seat) {
            smoker = -1;
        }
        if (who == null) {
            return;
        }
        portraitImages[seat] = Paint.token(who);
        Material m = new Material(Material.Type.PBR).setColor(0xffffffff).setRoughness(0.28f).setMetallic(0.15f)
                .setTexture(device.createTexture(portraitImages[seat]))
                .setRenderState(RenderState.opaque().setCullMode(RenderState.CullMode.NONE));
        portraits[seat] = new Model(disc, m);
        addModel(portraits[seat]);
        if (who.smokes()) {
            smoker = seat;
        }
    }

    private Material face(Card c) {
        Integer key = Integer.valueOf(c.id());
        Material m = faces.get(key);
        if (m == null) {
            m = cardMaterial(Paint.face(c));
            faces.put(key, m);
        }
        return m;
    }

    /// A card side: blended for its round corners, but writing depth, so
    /// two overlapping cards keep a fixed order instead of trading places
    /// from one frame to the next.
    private Material cardMaterial(Image image) {
        Texture t = device.createTexture(Paint.padded(image, CARD_PAD));
        Material m = new Material(Material.Type.PBR).setColor(0xffffffff).setRoughness(0.55f).setTexture(t)
                .setRenderState(RenderState.transparent().setDepthWrite(true));
        m.setReceiveShadows(true);
        return m;
    }

    /// The table for the current proportions: felt, rail and apron.
    private void buildTable() {
        builtA = rx;
        for (Model m : new Model[] {felt, rail, apron}) {
            if (m != null) {
                removeModel(m);
            }
        }
        RenderState both = RenderState.opaque().setCullMode(RenderState.CullMode.NONE);
        int fh = Math.round(640 * rz / rx);
        felt = new Model(TableMesh.felt(rx, rz), new Material(Material.Type.PBR).setColor(0xffffffff)
                .setRoughness(0.95f).setTexture(device.createTexture(Paint.felt(venue, 640, fh)))
                .setReceiveShadows(true).setRenderState(both));
        felt.getMaterial().setCastShadows(false);
        rail = new Model(TableMesh.rail(rx, rz, RAIL), new Material(Material.Type.PBR)
                .setColor(0xff000000 | Paint.darken(venue.rail & 0xffffff, 20)).setRoughness(0.38f)
                .setRenderState(both));
        apron = new Model(TableMesh.apron(rx, rz, RAIL * 1.7f, RAIL * 0.4f, -0.7f),
                new Material(Material.Type.PBR).setColor(0xff2a1a12).setRoughness(0.5f).setRenderState(both));
        addModel(apron);
        addModel(felt);
        addModel(rail);
    }

    private Material textured(Image image) {
        Texture t = device.createTexture(image);
        return new Material(Material.Type.UNLIT).setColor(0xffffffff).setTexture(t)
                .setRenderState(RenderState.transparent());
    }

    float seatX(int seat, float k) {
        return (float) (-Math.sin(Math.toRadians(seat * 60)) * rx * k);
    }

    float seatZ(int seat, float k) {
        return (float) (Math.cos(Math.toRadians(seat * 60)) * rz * k);
    }

    /// Tokens are smaller on a wide table, which the camera sees from nearer.
    private float tokenSize() {
        return rx > 2 ? 0.32f : 0.42f;
    }

    private float portraitX(int seat) {
        return seatX(seat, seat == 0 ? 1.1f : 1.2f);
    }

    private float portraitZ(int seat) {
        return seatZ(seat, seat == 0 ? 1.1f : 1.18f);
    }

    private float boardZ() {
        return -0.05f;
    }

    private float potZ() {
        return -rz * 0.38f;
    }

    private static float ease(float t) {
        return t < 0.5f ? 2 * t * t : 1 - (2 - 2 * t) * (2 - 2 * t) / 2;
    }

    /// Where a point of the world is on this view, in pixels.
    public float[] project(float x, float y, float z) {
        float[] m = viewProj;
        float cx = m[0] * x + m[4] * y + m[8] * z + m[12];
        float cy = m[1] * x + m[5] * y + m[9] * z + m[13];
        float cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        if (cw <= 0.0001f) {
            return new float[] {-1000, -1000};
        }
        float nx = cx / cw;
        float ny = cy / cw;
        return new float[] {(nx + 1) * 0.5f * getWidth(), (1 - ny) * 0.5f * getHeight()};
    }
}
