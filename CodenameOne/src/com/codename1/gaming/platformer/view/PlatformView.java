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

import com.codename1.gaming.AnimatedModel;
import com.codename1.gaming.GameView;
import com.codename1.gaming.Model;
import com.codename1.gaming.Sprite;
import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.MovingPlatform;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.Tile;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.gaming.platformer.WorldEvent;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Material;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.Primitives;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Plays a `PlatformWorld` on screen: steps it at a fixed 60 Hz from the player's
/// input, draws it through a `PlatformArt`, follows the player with a
/// `PlatformCamera` and plays each tick's events through `Feedback`.
///
/// ```java
/// import com.codename1.gaming.platformer.*;
/// import com.codename1.gaming.platformer.view.*;
///
/// LevelData level = LevelData.parse("{\"tileSize\":16,\"spawn\":[1,1],\"tiles\":[\"........\",\"........\",\"########\"]}");
/// PlatformWorld world = level.createWorld(1);
/// Form form = new Form("Level", new BorderLayout());
/// PlatformView view = new PlatformView(world, new ProceduralArt(level.getTileSize()));
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// view.start();
/// ```
///
/// Drawing is interpolated between the last two ticks, so motion is smooth at
/// any display rate while the simulation stays exactly 60 Hz. Tiles are baked
/// into chunk images once and re-baked only where the grid changes. Positions
/// are in world pixels multiplied by a scale chosen so `#setVisibleRows` rows of
/// tiles fill the height of the view.
///
/// `#setDepth(boolean)` turns on 2.5D: the same world, the same rules and the
/// same replay, drawn with a perspective camera. Solid ground becomes extruded
/// blocks and actors, entities and backdrops become billboards at depth, so
/// backdrops get real parallax. The simulation cannot tell the difference.
///
/// Override `#onEvent` for game rules the view should react to (a HUD, a
/// win screen), or set an `InputSource` to drive the world from a replay or a
/// network peer instead of the local player.
public class PlatformView extends GameView {
    private static final int CHUNK = 16;
    private static final int Z_BACK = -100;
    private static final int Z_TILES = 0;
    private static final int Z_PLATFORMS = 5;
    private static final int Z_ENTITIES = 10;
    private static final int Z_ACTORS = 20;
    private static final int Z_PARTICLES = 30;
    private static final int Z_FLASH = 1000;
    private static final int MAX_PARTICLES = 160;

    private PlatformWorld world;
    private PlatformArt art;
    private final PlatformCamera camera = new PlatformCamera();
    private Feedback feedback = new Feedback();
    private InputMapper mapper = new InputMapper();
    private InputSource source;
    private Feedback.Sink sink;
    private final Feedback.Sink ownSink = new Feedback.Sink() {
        @Override
        public void sound(String name, double x, double y) {
            if (sink != null) {
                sink.sound(name, x, y);
            }
        }

        @Override
        public void burst(double x, double y, int count, int color) {
            spawnParticles(x, y, count, color);
            if (sink != null) {
                sink.burst(x, y, count, color);
            }
        }
    };
    private final List<Particle> particles = new ArrayList<Particle>();
    private final java.util.Random particleRandom = new java.util.Random(7);
    private Image particleImage;

    /// A spark of a feedback burst: view state only, never part of the world.
    private static final class Particle {
        Sprite sprite;
        double x;
        double y;
        double vx;
        double vy;
        double life;
        double max;
        double size;
    }
    private double visibleRows = 12;
    private double minVisibleCols;
    private double zoom = 1;
    private double shownZoom = 1;
    private boolean frameAllPlayers = true;
    private PlatformModels models;
    private InputMapper[] playerMappers;
    private int[] playerInputs;
    private double lastDelta;
    private double artScale = 1;
    private double scale = 1;
    private final Map<Object, Shown> shown = new HashMap<Object, Shown>();
    private final List<Object> gone = new ArrayList<Object>();
    private Sprite[] chunks = new Sprite[0];
    private boolean[] dirty = new boolean[0];
    private byte[] cells = new byte[0];
    private int chunkCols;
    private Sprite flash;
    private final List<Sprite> backgrounds = new ArrayList<Sprite>();
    private int lastBits;
    private boolean depth;
    private GraphicsDevice device;
    private final Model[] blocks = new Model[4];
    private final int[] blockColors = {0xff5b4b8a, 0xff8a6a4a, 0xffd8dde8, 0xffb08850};
    private final Image[] blockImages = new Image[4];
    private boolean blocksDirty = true;
    private float fov = 40f;
    private float depthTilt = 0.18f;
    private float blockDepth = 1.6f;

    /// Supplies the player's input instead of the device, for a replay or a
    /// remote player.
    public interface InputSource {
        /// The input for the next tick.
        ///
        /// #### Parameters
        ///
        /// - `world`: the world about to step
        /// - `local`: what the local devices read this tick
        ///
        /// #### Returns
        ///
        /// `com.codename1.gaming.platformer.Input` bits per actor, in the
        /// order they were added; actors with a brain ignore theirs
        int[] next(PlatformWorld world, int local);
    }

    private static final class Shown {
        final Sprite sprite;
        final ActorAnimator.Track track;
        double prevX;
        double prevY;
        double x;
        double y;
        boolean seen;
        AnimatedModel model;
        boolean noModel;
        float modelScale;
        float modelFloor;

        Shown(Sprite sprite, boolean actor) {
            this.sprite = sprite;
            this.track = actor ? new ActorAnimator.Track() : null;
        }
    }

    /// Creates a view.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world to play
    /// - `art`: draws it
    public PlatformView(PlatformWorld world, PlatformArt art) {
        setFixedTimestep(1.0 / PlatformWorld.TICKS_PER_SECOND);
        Image white = Image.createImage(1, 1, 0xffffffff);
        flash = new Sprite(white);
        flash.setAnchor(0, 0);
        flash.setParallax(0, 0);
        flash.setZOrder(Z_FLASH);
        flash.setVisible(false);
        getScene().add(flash);
        setWorld(world, art);
    }

    /// Replaces the world, as when the next level starts or a level restarts.
    ///
    /// #### Parameters
    ///
    /// - `world`: the new world
    /// - `art`: draws it
    public final void setWorld(PlatformWorld world, PlatformArt art) {
        for (Shown s : shown.values()) {
            getScene().remove(s.sprite);
        }
        shown.clear();
        for (int i = 0; i < chunks.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            if (chunks[i] != null) {
                getScene().remove(chunks[i]);
                releaseTexture(chunks[i].getImage());
            }
        }
        this.world = world;
        this.art = art;
        TileGrid g = world.getGrid();
        chunkCols = (g.getCols() + CHUNK - 1) / CHUNK;
        int chunkRows = (g.getRows() + CHUNK - 1) / CHUNK;
        chunks = new Sprite[chunkCols * chunkRows];
        dirty = new boolean[chunks.length];
        for (int i = 0; i < dirty.length; i++) {
            dirty[i] = true;
        }
        cells = new byte[g.getCols() * g.getRows()];
        snapshotCells(false);
        camera.setBounds(0, 0, g.getCols() * (g.getTileSize() >> 16), g.getRows() * (g.getTileSize() >> 16));
        blocksDirty = true;
        syncSprites(true);
        snapCamera();
    }

    /// Draws in 2.5D: a perspective camera over extruded blocks and billboard
    /// sprites. Call before `#start()` or at any time after.
    ///
    /// #### Parameters
    ///
    /// - `depth`: true for 2.5D, false for flat 2D
    public void setDepth(boolean depth) {
        this.depth = depth;
        if (depth) {
            getCamera().setPerspective(fov, 0.1f, 600f);
        } else {
            getCamera().setOrthographic2D();
        }
        blocksDirty = true;
        for (int i = 0; i < chunks.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            if (chunks[i] != null) {
                chunks[i].setVisible(!depth);
            }
        }
    }

    /// Whether the view draws in 2.5D.
    ///
    /// #### Returns
    ///
    /// true in 2.5D
    public boolean isDepth() {
        return depth;
    }

    /// Tunes the 2.5D look.
    ///
    /// #### Parameters
    ///
    /// - `fovDegrees`: the vertical field of view, 40 by default
    /// - `tilt`: how far above the action the camera sits, as a fraction of its
    ///   distance; 0.18 by default
    /// - `blockDepth`: how deep solid ground extrudes, in tiles; 1.6 by default
    public void setDepthLook(float fovDegrees, float tilt, float blockDepth) {
        this.fov = fovDegrees;
        this.depthTilt = tilt;
        this.blockDepth = blockDepth;
        blocksDirty = true;
        if (depth) {
            getCamera().setPerspective(fov, 0.1f, 600f);
        }
    }

    /// Textures the depth mode's blocks with tile art instead of flat colour.
    /// Every face of a block shows the whole image, so a tile with grass
    /// along its top reads as a grassy block from the front and the side.
    /// Any argument may be null to keep that kind's colour. Call before the
    /// view starts.
    ///
    /// #### Parameters
    ///
    /// - `solid`: solid ground and slopes
    /// - `ledge`: one-way ledges
    /// - `hazard`: spikes
    /// - `ladder`: ladders
    public void setDepthTextures(Image solid, Image ledge, Image hazard, Image ladder) {
        blockImages[0] = solid;
        blockImages[1] = ledge;
        blockImages[2] = hazard;
        blockImages[3] = ladder;
    }

    /// The 2.5D block colors.
    ///
    /// #### Parameters
    ///
    /// - `solid`: ground and slopes
    /// - `ledge`: one-way ledges
    /// - `hazard`: spikes
    /// - `ladder`: ladders
    public void setDepthColors(int solid, int ledge, int hazard, int ladder) {
        blockColors[0] = solid;
        blockColors[1] = ledge;
        blockColors[2] = hazard;
        blockColors[3] = ladder;
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].getMaterial().setColor(blockColors[i]);
            }
        }
    }

    @Override
    protected void onSetup(GraphicsDevice device) {
        super.onSetup(device);
        this.device = device;
        Mesh cube = Primitives.cube(device, 1f);
        for (int i = 0; i < blocks.length; i++) {
            Material mat = new Material(Material.Type.LAMBERT).setColor(blockColors[i]);
            if (blockImages[i] != null) {
                mat.setColor(0xffffffff).setTexture(device.createTexture(blockImages[i]));
            }
            blocks[i] = new Model(cube, mat);
            blocks[i].setVisible(false);
            addModel(blocks[i]);
        }
        blocksDirty = true;
    }

    private void rebuildBlocks() {
        blocksDirty = false;
        if (device == null) {
            return;
        }
        TileGrid g = world.getGrid();
        float[][] m = new float[4][];
        int[] n = new int[4];
        int cap = g.getCols() * g.getRows() * 4;
        for (int i = 0; i < 4; i++) {
            m[i] = new float[16 * Math.min(cap, 64)];
        }
        for (int r = 0; r < g.getRows(); r++) {
            for (int c = 0; c < g.getCols(); c++) {
                int k = g.get(c, r);
                if (k == Tile.SOLID) {
                    m[0] = box(m[0], n[0]++, c, r, 0, 0, 1, 1, blockDepth);
                } else if (Tile.isSlope(k)) {
                    // A slope is a staircase of four columns sampled at their
                    // centers, close enough at play distance.
                    for (int s = 0; s < 4; s++) {
                        int fs = 4 << 16;
                        int top = Tile.slopeDepth(k, (s << 16) + (1 << 15), fs);
                        float t = top / 65536f / 4f;
                        m[0] = box(m[0], n[0]++, c, r, s / 4f, t, 0.25f, 1 - t, blockDepth);
                    }
                } else if (k == Tile.ONE_WAY) {
                    m[1] = box(m[1], n[1]++, c, r, 0, 0, 1, 0.22f, blockDepth * 0.8f);
                } else if (k == Tile.HAZARD) {
                    for (int s = 0; s < 3; s++) {
                        m[2] = box(m[2], n[2]++, c, r, s / 3f + 0.08f, 0.55f, 0.18f, 0.45f, blockDepth * 0.6f);
                    }
                } else if (k == Tile.LADDER) {
                    m[3] = box(m[3], n[3]++, c, r, 0.18f, 0, 0.1f, 1, 0.1f);
                    m[3] = box(m[3], n[3]++, c, r, 0.72f, 0, 0.1f, 1, 0.1f);
                    m[3] = box(m[3], n[3]++, c, r, 0.18f, 0.45f, 0.64f, 0.08f, 0.1f);
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            blocks[i].setInstances(m[i], null, n[i]);
            blocks[i].setVisible(depth && n[i] > 0);
        }
    }

    /// Writes the transform of a box in tile units: cell (c, r), offset (ox, oy)
    /// from its top-left, size w x h, extruded `d` into the screen. World y is up.
    private static float[] box(float[] m, int index, int c, int r, float ox, float oy, float w, float h, float d) {
        float[] out = m;
        if ((index + 1) * 16 > out.length) {
            out = new float[out.length * 2];
            System.arraycopy(m, 0, out, 0, m.length);
        }
        int o = index * 16;
        for (int i = 0; i < 16; i++) {
            out[o + i] = 0;
        }
        out[o] = w;
        out[o + 5] = h;
        out[o + 10] = d;
        out[o + 12] = c + ox + w / 2;
        out[o + 13] = -(r + oy + h / 2);
        out[o + 14] = -d / 2 + 0.5f;
        out[o + 15] = 1;
        return out;
    }

    /// Adds a parallax backdrop behind the level, repeated across the view.
    ///
    /// #### Parameters
    ///
    /// - `image`: the layer
    /// - `factor`: how much it scrolls with the world; 0 pinned, 1 with the level
    /// - `y`: its top in world pixels
    public void addBackground(Image image, float factor, double y) {
        TileGrid g = world.getGrid();
        double worldW = g.getCols() * (g.getTileSize() >> 16);
        // Copies to cross the whole level, in world pixels: the image is
        // `artScale` art pixels to one of those, and dividing by its art
        // width left a far layer a quarter of the copies it needed, ending
        // mid-screen. The level's width, not `factor` of it, also covers a
        // view wider than the distance a slow layer travels.
        double imageW = image.getWidth() / artScale;
        int copies = (int) Math.ceil(worldW / imageW) + 2;
        // One copy starts left of the level: in depth the layer is laid out
        // about the camera's centre, so at the level's left edge it reaches
        // further left than the first copy.
        for (int i = -1; i < copies; i++) {
            Sprite s = new Sprite(image);
            s.setAnchor(0, 0);
            s.setParallax(factor, factor);
            s.setZOrder(Z_BACK + backgrounds.size());
            s.setUserData(new double[] {i * image.getWidth() / artScale, y});
            backgrounds.add(s);
            getScene().add(s);
        }
    }

    /// How many art pixels the `PlatformArt` draws per world pixel. A level with
    /// 16 pixel tiles and art drawn at 64 pixels a tile uses 4: tiles, sprites
    /// and backdrops are then drawn at their full resolution instead of being
    /// scaled up from the level's own pixel size. Call before `#start()`.
    ///
    /// #### Parameters
    ///
    /// - `scale`: art pixels per world pixel, 1 by default
    public void setArtScale(double scale) {
        this.artScale = Math.max(0.25, scale);
        for (int i = 0; i < dirty.length; i++) {
            dirty[i] = true;
        }
    }

    /// Draws every tile again from the art on the next frame. Call it when
    /// the art changes what a tile looks like -- a new palette, a new
    /// tileset -- since the view keeps the tiles it has drawn.
    public void refreshTiles() {
        for (int i = 0; i < dirty.length; i++) {
            dirty[i] = true;
        }
        blocksDirty = true;
    }

    /// Art pixels per world pixel.
    ///
    /// #### Returns
    ///
    /// the art scale
    public double getArtScale() {
        return artScale;
    }

    /// How many rows of tiles fill the view's height; sets the scale.
    ///
    /// #### Parameters
    ///
    /// - `rows`: rows, 12 by default
    public void setVisibleRows(double rows) {
        visibleRows = Math.max(2, rows);
    }

    /// Keeps at least this many tile columns in view, so a narrow screen (a
    /// phone held upright) zooms out instead of hiding what is ahead. The
    /// view shows `setVisibleRows` rows or this many columns, whichever needs
    /// the smaller tiles. 0, the default, fits rows only.
    ///
    /// #### Parameters
    ///
    /// - `cols`: columns, or 0
    public void setMinVisibleColumns(double cols) {
        minVisibleCols = Math.max(0, cols);
    }

    /// Reads one mapper per player, for a shared-screen game
    /// (`PlatformWorld#setPlayerCount(int)`): each tick player `i` gets what
    /// `mappers[i]` reads, typically `InputMapper#forPlayer(int)`. An
    /// `InputSource`, when set, still has the last word: it receives player
    /// one's bits as `local` and can read the rest from `getPlayerInputs()`.
    ///
    /// #### Parameters
    ///
    /// - `mappers`: one per player, or null for a single player
    public void setPlayerMappers(InputMapper... mappers) {
        if (mappers == null || mappers.length == 0) {
            playerMappers = null;
            playerInputs = null;
            return;
        }
        playerMappers = new InputMapper[mappers.length];
        System.arraycopy(mappers, 0, playerMappers, 0, mappers.length);
        playerInputs = new int[mappers.length];
    }

    /// What each player's mapper read this tick.
    ///
    /// #### Returns
    ///
    /// the live array, or null without `setPlayerMappers`
    public int[] getPlayerInputs() {
        return playerInputs;
    }

    /// Draws actors as 3D models in depth mode. See `PlatformModels`.
    ///
    /// #### Parameters
    ///
    /// - `models`: the models, or null for billboards
    public void setModels(PlatformModels models) {
        this.models = models;
    }

    /// Zooms the view: 2 shows half as much at twice the size. The change is
    /// eased over a few frames.
    ///
    /// #### Parameters
    ///
    /// - `zoom`: above 0
    public void setZoom(double zoom) {
        this.zoom = Math.max(0.1, zoom);
    }

    /// The zoom set by `setZoom`.
    ///
    /// #### Returns
    ///
    /// the zoom
    public double getZoom() {
        return zoom;
    }

    /// Whether, with more than one player (`PlatformWorld.setPlayerCount`),
    /// the camera frames all of them and zooms out as they spread. On by
    /// default; off follows the first player only.
    ///
    /// #### Parameters
    ///
    /// - `all`: true to frame every player
    public void setFrameAllPlayers(boolean all) {
        frameAllPlayers = all;
    }

    /// The camera, to tune its dead zone, look-ahead and smoothing.
    ///
    /// #### Returns
    ///
    /// the camera
    public PlatformCamera getPlatformCamera() {
        return camera;
    }

    /// The feedback, to change what events look and sound like.
    ///
    /// #### Returns
    ///
    /// the feedback
    public Feedback getFeedback() {
        return feedback;
    }

    /// Replaces the feedback.
    ///
    /// #### Parameters
    ///
    /// - `feedback`: the feedback
    public void setFeedback(Feedback feedback) {
        this.feedback = feedback;
    }

    /// Receives the sounds and particle bursts of the feedback.
    ///
    /// #### Parameters
    ///
    /// - `sink`: the sink, may be null
    public void setFeedbackSink(Feedback.Sink sink) {
        this.sink = sink;
    }

    /// The input mapper, to remap keys.
    ///
    /// #### Returns
    ///
    /// the mapper
    public InputMapper getInputMapper() {
        return mapper;
    }

    /// Replaces the input mapper.
    ///
    /// #### Parameters
    ///
    /// - `mapper`: the mapper
    public void setInputMapper(InputMapper mapper) {
        this.mapper = mapper;
    }

    /// Drives the world from somewhere other than the local devices.
    ///
    /// #### Parameters
    ///
    /// - `source`: the source, or null for the local player
    public void setInputSource(InputSource source) {
        this.source = source;
    }

    /// The world being played.
    ///
    /// #### Returns
    ///
    /// the world
    public PlatformWorld getWorld() {
        return world;
    }

    /// The art the view draws with.
    ///
    /// #### Returns
    ///
    /// the art
    public PlatformArt getArt() {
        return art;
    }

    /// The `Input` bits the local devices produced on the last tick, for a
    /// recorder.
    ///
    /// #### Returns
    ///
    /// the bits
    public int getLastInput() {
        return lastBits;
    }

    @Override
    protected void update(double deltaSeconds) {
        if (world.isComplete() || world.isGameOver()) {
            return;
        }
        int local;
        if (playerMappers != null) {
            for (int i = 0; i < playerMappers.length; i++) {
                playerInputs[i] = playerMappers[i].read(getInput());
            }
            local = playerInputs[0];
        } else {
            local = mapper.read(getInput());
        }
        lastBits = local;
        for (Shown s : shown.values()) {
            s.prevX = s.x;
            s.prevY = s.y;
        }
        if (source != null) {
            world.step(source.next(world, local));
        } else if (playerInputs != null) {
            world.step(playerInputs);
        } else {
            world.step(local);
        }
        for (int i = 0; i < ghosts.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick
            Ghost gh = ghosts.get(i);
            if (!gh.world.isComplete() && !gh.world.isGameOver()) {
                int t = gh.world.getTick();
                gh.world.step(t < gh.inputs.length ? gh.inputs[t] : 0);
            }
        }
        onTick(local);
        Actor player = world.getPlayer();
        List<WorldEvent> events = world.getEvents();
        for (int i = 0; i < events.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            WorldEvent e = events.get(i);
            boolean aboutPlayer = player != null && player.getId().equals(e.getSubject());
            feedback.react(e, aboutPlayer, camera, ownSink);
            if (e.getType() == WorldEvent.DEATH && aboutPlayer && player.isAlive()) {
                // Respawned: jump the camera rather than pan across the level.
                snapCamera();
            }
            onEvent(e);
        }
        snapshotCells(true);
        syncSprites(false);
    }

    /// Called after every tick, before the events are played.
    ///
    /// #### Parameters
    ///
    /// - `localInput`: what the local devices read
    protected void onTick(int localInput) {
    }

    /// Called for every event of every tick, after its feedback played.
    ///
    /// #### Parameters
    ///
    /// - `e`: the event
    protected void onEvent(WorldEvent e) {
    }

    private void snapshotCells(boolean markChanges) {
        TileGrid g = world.getGrid();
        int w = g.getCols();
        for (int r = 0; r < g.getRows(); r++) {
            for (int c = 0; c < w; c++) {
                byte k = (byte) g.get(c, r);
                int i = r * w + c;
                if (cells[i] != k) {
                    cells[i] = k;
                    if (markChanges) {
                        blocksDirty = true;
                        markDirty(c, r);
                        markDirty(c, r + 1);
                    }
                }
            }
        }
    }

    private void markDirty(int c, int r) {
        TileGrid g = world.getGrid();
        if (c < 0 || r < 0 || c >= g.getCols() || r >= g.getRows()) {
            return;
        }
        dirty[(r / CHUNK) * chunkCols + c / CHUNK] = true;
    }

    private void bakeChunks() {
        TileGrid g = world.getGrid();
        int ts = (g.getTileSize() >> 16);
        int px = (int) Math.round(ts * artScale);
        for (int i = 0; i < chunks.length; i++) {
            if (!dirty[i]) {
                continue;
            }
            dirty[i] = false;
            int chunkRow = i / chunkCols;
            int c0 = (i - chunkRow * chunkCols) * CHUNK;
            int r0 = chunkRow * CHUNK;
            Image img = null;
            Graphics gr = null;
            for (int r = r0; r < Math.min(r0 + CHUNK, g.getRows()); r++) {
                for (int c = c0; c < Math.min(c0 + CHUNK, g.getCols()); c++) {
                    Image t = art.tile(g, c, r);
                    if (t == null) {
                        continue;
                    }
                    if (img == null) {
                        img = Image.createImage(CHUNK * px, CHUNK * px, 0);
                        gr = img.getGraphics();
                    }
                    gr.drawImage(t, (c - c0) * px, (r - r0) * px, px, px);
                }
            }
            Sprite s = chunks[i];
            if (s != null) {
                releaseTexture(s.getImage());
                if (img == null) {
                    getScene().remove(s);
                    chunks[i] = null;
                } else {
                    s.setImage(img);
                }
            } else if (img != null) {
                s = new Sprite(img);
                s.setAnchor(0, 0);
                s.setZOrder(Z_TILES);
                s.setUserData(new double[] {c0 * ts, r0 * ts});
                s.setVisible(!depth);
                chunks[i] = s;
                getScene().add(s);
            }
        }
    }

    private final Object goalKey = new Object();
    private final List<Ghost> ghosts = new ArrayList<Ghost>();

    /// A recorded run raced alongside the live one: its own world, stepped
    /// tick for tick with the live world from its own input log.
    private static final class Ghost {
        final PlatformWorld world;
        final int[] inputs;
        final int alpha;

        Ghost(PlatformWorld world, int[] inputs, int alpha) {
            this.world = world;
            this.inputs = inputs;
            this.alpha = alpha;
        }
    }

    /// Races a recorded run alongside this one: `ghostWorld` is stepped with
    /// `inputs` on every tick the live world steps, and its hero is drawn
    /// translucent. Nothing it does reaches the live world, the feedback or
    /// the events -- it is a picture of another run, which is exactly what a
    /// replayed log reproduces. Build `ghostWorld` from the same level and
    /// seed the run was recorded with, and add it before the first tick.
    ///
    /// #### Parameters
    ///
    /// - `ghostWorld`: a fresh world for the ghost
    /// - `inputs`: its input for every tick, as `InputLog.toArray` gives it
    /// - `alpha`: how opaque to draw it, 0 to 255
    public void addGhost(PlatformWorld ghostWorld, int[] inputs, int alpha) {
        ghosts.add(new Ghost(ghostWorld, inputs, Math.max(0, Math.min(255, alpha))));
    }

    /// Removes every ghost.
    public void clearGhosts() {
        ghosts.clear();
    }

    /// The ghosts' worlds, in the order they were added, so a HUD can say who
    /// is ahead.
    ///
    /// #### Returns
    ///
    /// a new list
    public List<PlatformWorld> getGhostWorlds() {
        List<PlatformWorld> out = new ArrayList<PlatformWorld>();
        for (int i = 0; i < ghosts.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator
            out.add(ghosts.get(i).world);
        }
        return out;
    }

    private void syncSprites(boolean reset) {
        for (Shown s : shown.values()) {
            s.seen = false;
        }
        List<MovingPlatform> plats = world.getPlatforms();
        for (int i = 0; i < plats.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            MovingPlatform p = plats.get(i);
            Shown s = show(p, Z_PLATFORMS, false);
            s.sprite.setImage(art.platform(p));
            place(s, p.getX(), p.getY(), reset);
        }
        List<LevelEntity> ents = world.getEntities();
        for (int i = 0; i < ents.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            LevelEntity e = ents.get(i);
            Image img = art.entity(e, world.getTick());
            Shown s = show(e, Z_ENTITIES, false);
            s.sprite.setVisible(img != null);
            if (img != null) {
                s.sprite.setImage(img);
            }
            place(s, e.x + e.w / 2, e.y + e.h / 2, reset);
        }
        int[] goal = world.getGoal();
        if (goal[2] > 0 && goal[3] > 0) {
            Image img = art.goal(goal[2] >> 16, goal[3] >> 16, world.getTick());
            Shown s = show(goalKey, Z_ENTITIES - 1, false);
            s.sprite.setVisible(img != null);
            if (img != null) {
                s.sprite.setImage(img);
            }
            place(s, goal[0] + goal[2] / 2, goal[1] + goal[3] / 2, reset);
        }
        List<Actor> actors = world.getActors();
        for (int i = 0; i < actors.size(); i++) {
            Actor a = actors.get(i);
            if (!a.isAlive()) {
                continue;
            }
            Shown s = show(a, Z_ACTORS + (i == 0 ? 1 : 0), true);
            s.track.tick(a.getState());
            SpriteSheet sheet = art.sheet(a);
            int frame = art.animator(a).frameFor(s.track);
            s.sprite.setImage(sheet.getFrame(Math.max(0, Math.min(frame, sheet.getFrameCount() - 1))));
            Body b = a.getBody();
            place(s, b.x + b.w / 2, b.y + b.h, reset);
            boolean blink = a.getHealth() != null && a.getHealth().isInvulnerable() && (world.getTick() / 4) % 2 == 0;
            s.sprite.setAlpha(blink ? 90 : 255);
            s.sprite.setUserData(a.getFacing() < 0 ? Boolean.TRUE : Boolean.FALSE);
        }
        for (int i = 0; i < ghosts.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick
            Ghost gh = ghosts.get(i);
            Actor a = gh.world.getPlayer();
            if (a == null || !a.isAlive() || gh.world.isComplete()) {
                continue;
            }
            Shown s = show(gh, Z_ACTORS - 1, true);
            s.track.tick(a.getState());
            SpriteSheet sheet = art.sheet(a);
            int frame = art.animator(a).frameFor(s.track);
            s.sprite.setImage(sheet.getFrame(Math.max(0, Math.min(frame, sheet.getFrameCount() - 1))));
            Body b = a.getBody();
            place(s, b.x + b.w / 2, b.y + b.h, reset);
            s.sprite.setAlpha(gh.alpha);
            s.sprite.setUserData(a.getFacing() < 0 ? Boolean.TRUE : Boolean.FALSE);
        }
        gone.clear();
        for (Map.Entry<Object, Shown> en : shown.entrySet()) {
            if (!en.getValue().seen) {
                gone.add(en.getKey());
            }
        }
        for (int i = 0; i < gone.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Shown g = shown.remove(gone.get(i));
            getScene().remove(g.sprite);
            if (g.model != null) {
                g.model.removeFrom(this);
            }
        }
    }

    private Shown show(Object key, int z, boolean actor) {
        Shown s = shown.get(key);
        if (s == null) {
            Sprite sp = new Sprite();
            sp.setAnchor(0.5, actor ? 1 : 0.5);
            if (key instanceof MovingPlatform) {
                sp.setAnchor(0, 0);
            }
            sp.setZOrder(z);
            getScene().add(sp);
            s = new Shown(sp, actor);
            shown.put(key, s);
            s.seen = true;
            s.prevX = Double.NaN;
            return s;
        }
        s.seen = true;
        return s;
    }

    private static void place(Shown s, int fx, int fy, boolean reset) {
        s.x = fx / 65536.0;
        s.y = fy / 65536.0;
        if (reset || Double.isNaN(s.prevX)) {
            s.prevX = s.x;
            s.prevY = s.y;
        }
    }

    /// The box around every live player, interpolated, or null with one player.
    private double[] playersBox(double alpha) {
        int n = Math.min(world.getPlayerCount(), world.getActors().size());
        if (n < 2) {
            return null;
        }
        double[] box = null;
        for (int i = 0; i < n; i++) {
            Actor a = world.getActors().get(i);
            if (!a.isAlive()) {
                continue;
            }
            Body b = a.getBody();
            Shown ps = shown.get(a);
            double cx = ps == null ? (b.x + b.w / 2) / 65536.0 : ps.prevX + (ps.x - ps.prevX) * alpha;
            double cy = ps == null ? (b.y + b.h / 2) / 65536.0 : ps.prevY + (ps.y - ps.prevY) * alpha;
            if (box == null) {
                box = new double[] {cx, cy, cx, cy};
            } else {
                box[0] = Math.min(box[0], cx);
                box[1] = Math.min(box[1], cy);
                box[2] = Math.max(box[2], cx);
                box[3] = Math.max(box[3], cy);
            }
        }
        return box;
    }

    private void snapCamera() {
        Actor p = world.getPlayer();
        if (p != null) {
            Body b = p.getBody();
            camera.snapTo((b.x + b.w / 2) / 65536.0, (b.y + b.h / 2) / 65536.0);
        }
    }

    /// Positions everything for this frame, between the last two ticks.
    @Override
    public void frame(double deltaSeconds) {
        super.frame(deltaSeconds);
        lastDelta = deltaSeconds;
        int vw = Math.max(1, getWidth());
        int vh = Math.max(1, getHeight());
        TileGrid g = world.getGrid();
        int tpx = g.getTileSize() >> 16;
        double fit = vh / (visibleRows * tpx);
        if (minVisibleCols > 0) {
            fit = Math.min(fit, vw / (minVisibleCols * tpx));
        }
        double alpha = getInterpolationAlpha();
        double want = zoom;
        double[] spread = frameAllPlayers ? playersBox(alpha) : null;
        if (spread != null) {
            double needW = (spread[2] - spread[0]) + 6 * tpx;
            double needH = (spread[3] - spread[1]) + 5 * tpx;
            want = Math.min(want, Math.min(vw / (fit * needW), vh / (fit * needH)));
            want = Math.max(want, 0.35);
        }
        shownZoom += (want - shownZoom) * Math.min(1, deltaSeconds * 4);
        scale = fit * shownZoom;
        camera.setViewSize(vw / scale, vh / scale);
        Actor p = world.getPlayer();
        if (spread != null) {
            camera.update((spread[0] + spread[2]) / 2, (spread[1] + spread[3]) / 2, 0, deltaSeconds);
        } else if (p != null && p.isAlive()) {
            Shown ps = shown.get(p);
            Body b = p.getBody();
            double cx = ps == null ? (b.x + b.w / 2) / 65536.0 : ps.prevX + (ps.x - ps.prevX) * alpha;
            double cy = ps == null ? (b.y + b.h / 2) / 65536.0
                    : ps.prevY + (ps.y - ps.prevY) * alpha - (b.h / 65536.0) / 2;
            camera.update(cx, cy, p.getFacing(), deltaSeconds);
        }
        feedback.update(deltaSeconds);
        updateParticles(deltaSeconds);
        bakeChunks();
        if (blocksDirty) {
            rebuildBlocks();
        }
        if (depth) {
            positionDepth(alpha);
        } else {
            positionFlat(alpha);
        }
        int f = feedback.getFlash();
        flash.setVisible(f != 0);
        if (f != 0) {
            flash.setColor(f);
            if (depth) {
                double ts = (g.getTileSize() >> 16);
                double cx = (camera.getX() + camera.getViewWidth() / 2) / ts;
                double cy = -(camera.getY() + camera.getViewHeight() / 2) / ts;
                double dist = cameraDistance();
                double hh = 2 * (dist / 2) * Math.tan(Math.toRadians(fov / 2)) * 1.2;
                flash.setAnchor(0.5, 0.5);
                flash.setPosition(cx, cy, dist / 2);
                flash.setSize((float) (hh * vw / vh), (float) hh);
            } else {
                flash.setAnchor(0, 0);
                flash.setPosition(0, 0);
                flash.setSize(vw, vh);
            }
        }
    }

    /// The image a particle is drawn with: a soft white dot, tinted per burst.
    /// Override for sparks, leaves or embers.
    ///
    /// #### Returns
    ///
    /// the particle image
    protected Image createParticleImage() {
        int d = 16;
        Image img = Image.createImage(d, d, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        for (int r = d / 2; r > 0; r--) {
            int a = 255 * (d / 2 - r + 1) / (d / 2);
            g.setColor(0xffffff);
            g.setAlpha(Math.min(255, a));
            g.fillArc(d / 2 - r, d / 2 - r, r * 2, r * 2, 0, 360);
        }
        return img;
    }

    private void spawnParticles(double x, double y, int count, int color) {
        if (particleImage == null) {
            particleImage = createParticleImage();
        }
        int n = (int) Math.round(count * feedback.getIntensity());
        for (int i = 0; i < n && particles.size() < MAX_PARTICLES; i++) {
            Particle p = new Particle();
            double a = particleRandom.nextDouble() * Math.PI * 2;
            double v = 30 + particleRandom.nextDouble() * 110;
            p.x = x;
            p.y = y;
            p.vx = Math.cos(a) * v;
            p.vy = Math.sin(a) * v - 60;
            p.max = 0.35 + particleRandom.nextDouble() * 0.4;
            p.life = p.max;
            p.size = 2 + particleRandom.nextDouble() * 3;
            p.sprite = new Sprite(particleImage);
            p.sprite.setAnchor(0.5, 0.5);
            p.sprite.setZOrder(Z_PARTICLES);
            p.sprite.setColor(color | 0xff000000);
            particles.add(p);
            getScene().add(p.sprite);
        }
    }

    private void updateParticles(double dt) {
        double ts = world.getGrid().getTileSize() >> 16;
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.life -= dt;
            if (p.life <= 0) {
                getScene().remove(p.sprite);
                particles.remove(i);
                continue;
            }
            p.vy += 260 * dt;
            p.vx *= 1 - 2.5 * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            double k = p.life / p.max;
            p.sprite.setAlpha((int) (255 * Math.min(1, k * 1.6)));
            double size = p.size * (0.4 + 0.6 * k);
            if (depth) {
                p.sprite.setPosition(p.x / ts, -p.y / ts, 0.7);
                p.sprite.setSize((float) (size / ts), (float) (size / ts));
            } else {
                p.sprite.setPosition(p.x * scale, p.y * scale, 0);
                p.sprite.setSize((float) (size * scale), (float) (size * scale));
            }
        }
    }

    private double cameraDistance() {
        return (visibleRows / 2) / Math.tan(Math.toRadians(fov / 2));
    }

    /// Places an actor's model, making it on first use. False keeps the
    /// billboard.
    private boolean placeModel(Actor a, Shown s, double x, double y) {
        if (models == null || s.noModel || device == null) {
            return false;
        }
        if (s.model == null) {
            s.model = models.model(device, a);
            if (s.model == null) {
                s.noModel = true;
                return false;
            }
            float[] bounds = s.model.getBounds();
            float tall = bounds == null ? 1f : Math.max(0.001f, bounds[4] - bounds[1]);
            s.modelScale = models.height(a) / tall;
            s.modelFloor = bounds == null ? 0f : bounds[1];
            s.model.setScale(s.modelScale);
            s.model.addTo(this);
        }
        String clip = models.clip(a);
        if (clip != null && !clip.equals(s.model.getClipName())) {
            s.model.crossFade(clip, 0.15f, true);
        }
        s.model.update((float) lastDelta);
        s.model.setVisible(s.sprite.getAlpha() > 0);
        s.model.setTint(s.sprite.getAlpha() < 255 ? (s.sprite.getAlpha() << 24) | 0xffffff : 0xffffffff);
        s.model.setRotation(0, a.getFacing() < 0 ? -90 : 90, 0);
        // Stand on the middle of the blocks' top face. A block spans z from
        // 0.5 - blockDepth to 0.5; at 0.5 the model straddled the front edge,
        // and seen from the raised camera its feet sank into the front face.
        s.model.setPosition((float) x, (float) y - s.modelFloor * s.modelScale, 0.5f - blockDepth / 2);
        s.model.pose();
        return true;
    }

    private void positionFlat(double alpha) {
        double camX = camera.getX();
        double camY = camera.getY();
        getScene().setCamera((int) Math.round(camX * scale), (int) Math.round(camY * scale));
        for (int i = 0; i < chunks.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Sprite s = chunks[i];
            if (s != null) {
                double[] at = (double[]) s.getUserData();
                s.setPosition(Math.floor(at[0] * scale), Math.floor(at[1] * scale), 0);
                // Overlap by a pixel so a fractional scale never opens a seam.
                s.setSize((float) Math.ceil(s.getImage().getWidth() * scale / artScale) + 1,
                        (float) Math.ceil(s.getImage().getHeight() * scale / artScale) + 1);
            }
        }
        for (Map.Entry<Object, Shown> en : shown.entrySet()) {
            Shown s = en.getValue();
            double x = s.prevX + (s.x - s.prevX) * alpha;
            double y = s.prevY + (s.y - s.prevY) * alpha;
            s.sprite.setPosition(x * scale, y * scale, 0);
            s.sprite.setSize(0, 0);
            if (s.model != null) {
                s.model.setVisible(false);
                s.sprite.setVisible(true);
            }
            boolean flip = en.getKey() instanceof Actor && Boolean.TRUE.equals(s.sprite.getUserData());
            float k = (float) (scale / artScale);
            s.sprite.setScale(flip ? -k : k, k);
        }
        // A layer is placed where it sits with the camera at the level's
        // floor. It moves `factor` as fast as the world, so laid out by the
        // level alone a slow layer in a level taller than the view started
        // that far below the floor and was never on screen: lift it by what
        // it lags behind over the camera's full climb.
        TileGrid grid = world.getGrid();
        double climb = Math.max(0, grid.getRows() * (grid.getTileSize() >> 16) - camera.getViewHeight());
        for (int i = 0; i < backgrounds.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Sprite s = backgrounds.get(i);
            double[] at = (double[]) s.getUserData();
            s.setPosition(at[0] * scale, (at[1] - (1 - s.getParallaxY()) * climb) * scale, 0);
            s.setScale((float) (scale / artScale));
        }
    }

    private void positionDepth(double alpha) {
        double ts = (world.getGrid().getTileSize() >> 16);
        double cx = (camera.getX() + camera.getViewWidth() / 2) / ts;
        double cy = -(camera.getY() + camera.getViewHeight() / 2) / ts;
        double dist = cameraDistance();
        getCamera().setPosition((float) cx, (float) (cy + dist * depthTilt), (float) dist);
        getCamera().setTarget((float) cx, (float) cy, 0f);
        float unit = (float) (1 / (ts * artScale));
        for (Map.Entry<Object, Shown> en : shown.entrySet()) {
            Shown s = en.getValue();
            double x = s.prevX + (s.x - s.prevX) * alpha;
            double y = s.prevY + (s.y - s.prevY) * alpha;
            boolean isActor = en.getKey() instanceof Actor;
            if (isActor && placeModel((Actor) en.getKey(), s, x / ts, -y / ts)) {
                s.sprite.setVisible(false);
                continue;
            }
            if (s.model != null) {
                s.model.setVisible(false);
                s.sprite.setVisible(true);
            }
            s.sprite.setPosition(x / ts, -y / ts, isActor ? 0.6 : 0.55);
            Image img = s.sprite.getImage();
            if (img != null) {
                s.sprite.setSize(img.getWidth() * unit, img.getHeight() * unit);
            }
            boolean flip = isActor && Boolean.TRUE.equals(s.sprite.getUserData());
            s.sprite.setScale(flip ? -1f : 1f, 1f);
        }
        for (int i = 0; i < backgrounds.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Sprite s = backgrounds.get(i);
            double[] at = (double[]) s.getUserData();
            float factor = s.getParallaxX();
            // Depth gives parallax for free: a layer that scrolls at `factor`
            // sits where perspective makes it move that fast.
            // Never in front of the back of the ground blocks, or a layer
            // that scrolls almost with the world hides actors standing on them.
            double z = Math.min(0.5 - blockDepth - 0.05, -dist * (1 / Math.max(0.05, factor) - 1));
            // A sprite in depth is a billboard turned to the raised camera,
            // hinged at its top edge here, so its bottom swings toward the
            // viewer by its height times the sine of the tilt. A layer screens
            // tall swung through the ground and the actors on it: push it back
            // by that swing.
            double tiltSin = depthTilt / Math.sqrt(1 + depthTilt * depthTilt);
            z -= s.getImage().getHeight() * unit * ((dist - z) / dist) * tiltSin;
            double grow = (dist - z) / dist;
            // About the camera's centre on both axes, so the layer stays in
            // view and slides at `factor` of the world's speed.
            float h = (float) (s.getImage().getHeight() * unit * grow);
            // The anchor (0, 0) is the image's top-left in depth as in 2D, so
            // the layer is placed by its top edge.
            s.setPosition(at[0] / ts * grow + cx * (1 - grow), -at[1] / ts * grow + cy * (1 - grow), z);
            s.setSize((float) (s.getImage().getWidth() * unit * grow), h);
            s.setScale(1f);
        }
    }
}
