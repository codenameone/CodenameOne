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
package com.codenameone.examples.plaza.ui;

import com.codename1.components.Confetti;
import com.codename1.gpu.Camera;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.Matrix4;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PrimitiveType;
import com.codename1.gpu.RenderView;
import com.codename1.gpu.Renderer;
import com.codename1.gpu.Texture;
import com.codename1.gpu.VertexBuffer;
import com.codename1.gpu.VertexFormat;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.GridLayout;

import java.util.ArrayList;
import java.util.List;

/// A shelf of medals on a profile: one coin per badge, turning slowly in 3D,
/// gold when it is earned and pewter while it is still to win. A tap sets them
/// spinning, and on the person's own profile throws confetti over the lot.
///
/// The coins are a mesh built here -- a disc with a rim -- and each face is a
/// texture drawn with the ordinary `Graphics` API, so a badge is just an icon
/// and a colour. Where the platform has no GPU the same textures are shown
/// flat, so nobody sees an empty box.
public final class BadgeShelf extends Container {
    /// What a person can earn, and how.
    public static final class Badge {
        final String name;
        final char icon;
        final int color;
        final boolean earned;

        public Badge(String name, char icon, int color, boolean earned) {
            this.name = name;
            this.icon = icon;
            this.color = color;
            this.earned = earned;
        }
    }

    /// The badges a profile's counts earn.
    public static List<Badge> earned(int posts, int followers, int following) {
        List<Badge> out = new ArrayList<Badge>();
        out.add(new Badge("First post", FontImage.MATERIAL_EDIT, 0xf59e0b, posts >= 1));
        out.add(new Badge("Storyteller", FontImage.MATERIAL_AUTO_STORIES, 0xec4899, posts >= 5));
        out.add(new Badge("Noticed", FontImage.MATERIAL_VISIBILITY, 0x3b82f6, followers >= 1));
        out.add(new Badge("Rising", FontImage.MATERIAL_STAR, 0xa855f7, followers >= 5));
        out.add(new Badge("Connector", FontImage.MATERIAL_HUB, 0x10b981, following >= 3));
        return out;
    }

    private static final int TEXTURE = 256;
    private static final int SEGMENTS = 48;

    private final List<Badge> badges;
    private final Image[] faces;
    private long spinUntil;
    private float extra;

    public BadgeShelf(List<Badge> badges, final boolean mine) {
        super(new BorderLayout());
        setUIID("WlBadgeShelf");
        setName("badges");
        this.badges = badges;
        faces = new Image[badges.size()];
        for (int iter = 0; iter < faces.length; iter++) {
            faces[iter] = face(badges.get(iter));
        }
        int count = 0;
        for (Badge b : badges) {
            if (b.earned) {
                count++;
            }
        }
        Label title = new Label(count + " of " + badges.size() + " badges", "WlBadgeTitle");
        title.setShouldLocalize(false);
        add(BorderLayout.NORTH, title);
        final RenderView view = new RenderView(new Coins());
        Component stage;
        if (view.isSupported()) {
            view.setContinuous(true);
            view.setPreferredH(CN.convertToPixels(22f));
            stage = view;
        } else {
            Container flat = new Container(new GridLayout(1, faces.length));
            for (int iter = 0; iter < faces.length; iter++) {
                flat.add(new Label(faces[iter].scaledWidth(CN.convertToPixels(12f))));
            }
            stage = flat;
        }
        add(BorderLayout.CENTER, stage);
        Container names = new Container(new GridLayout(1, badges.size()));
        for (Badge b : badges) {
            Label name = new Label(b.name, b.earned ? "WlBadgeName" : "WlBadgeNameLocked");
            name.setShouldLocalize(false);
            names.add(name);
        }
        add(BorderLayout.SOUTH, names);
        final int earned = count;
        addPointerReleasedListener(e -> {
            spinUntil = System.currentTimeMillis() + 1600;
            CN.vibrate(15);
            if (mine && earned > 0 && getComponentForm() != null) {
                Confetti.burst(getComponentForm(), 80);
            }
        });
    }

    /// One face of a coin: a rim, a disc in the badge's colour (grey while
    /// locked) and its icon in white.
    private static Image face(Badge badge) {
        Image img = Image.createImage(TEXTURE, TEXTURE, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        int rim = badge.earned ? 0xf6c453 : 0x9aa3ad;
        int disc = badge.earned ? badge.color : 0x6b7280;
        g.setColor(rim);
        g.fillArc(0, 0, TEXTURE, TEXTURE, 0, 360);
        g.setColor(darker(rim));
        g.fillArc(14, 14, TEXTURE - 28, TEXTURE - 28, 0, 360);
        g.setColor(disc);
        g.fillArc(22, 22, TEXTURE - 44, TEXTURE - 44, 0, 360);
        // A sheen across the top half.
        g.setColor(0xffffff);
        g.setAlpha(46);
        g.fillArc(34, 30, TEXTURE - 68, TEXTURE / 2 - 20, 0, 180);
        g.setAlpha(255);
        Font icons = FontImage.getMaterialDesignFont().derive(TEXTURE * 0.46f, Font.STYLE_PLAIN);
        g.setFont(icons);
        g.setColor(badge.earned ? 0xffffff : 0xd1d5db);
        String glyph = String.valueOf(badge.icon);
        g.drawString(glyph, (TEXTURE - icons.stringWidth(glyph)) / 2, (TEXTURE - icons.getHeight()) / 2);
        return img;
    }

    private static int darker(int rgb) {
        int r = (rgb >> 16 & 0xff) * 7 / 10;
        int gr = (rgb >> 8 & 0xff) * 7 / 10;
        int b = (rgb & 0xff) * 7 / 10;
        return r << 16 | gr << 8 | b;
    }

    /// Draws the coins.
    private final class Coins implements Renderer {
        private final Camera camera = new Camera();
        private final Light light = new Light();
        private Mesh coin;
        private Material[] materials;
        private final long born = System.currentTimeMillis();
        // The shelf's own colour, so the 3D view is not a box inside it.
        private final int background = 0xff000000 | getStyle().getBgColor();
        private long last = born;

        @Override
        public void onInit(GraphicsDevice device) {
            coin = coin(device, 0.5f, 0.09f);
            materials = new Material[faces.length];
            for (int iter = 0; iter < faces.length; iter++) {
                Texture texture = device.createTexture(faces[iter]);
                materials[iter] = new Material(Material.Type.PHONG).setTexture(texture)
                        .setColor(0xffffffff).setShininess(48f);
            }
            camera.setPerspective(30f, 0.1f, 50f).setPosition(0, 0.2f, 6.4f).setTarget(0, 0, 0);
            light.setDirection(-0.4f, -0.6f, -1f).setColor(0xffffffff).setAmbientColor(0xff5a5a66);
        }

        @Override
        public void onResize(GraphicsDevice device, int width, int height) {
            camera.setAspect(width / (float) Math.max(1, height));
            device.setViewport(0, 0, width, height);
        }

        @Override
        public void onFrame(GraphicsDevice device) {
            long now = System.currentTimeMillis();
            float dt = Math.min(0.1f, (now - last) / 1000f);
            last = now;
            float t = (now - born) / 1000f;
            if (now < spinUntil) {
                extra += dt * 14f * (spinUntil - now) / 1600f;
            }
            device.clear(background, true, true);
            device.setCamera(camera);
            device.setLight(light);
            int n = materials.length;
            float spacing = 1.12f;
            float[] model = new float[16];
            float[] tmp = new float[16];
            for (int iter = 0; iter < n; iter++) {
                Badge badge = badges.get(iter);
                float x = (iter - (n - 1) / 2f) * spacing;
                float bob = (float) Math.sin(t * 1.6f + iter) * 0.05f;
                // Earned coins turn and catch the light; locked ones only sway.
                float turn = badge.earned ? (float) Math.sin(t * 0.9f + iter * 0.7f) * 0.6f + extra
                        : (float) Math.sin(t * 0.6f + iter) * 0.15f + extra;
                Matrix4.multiply(Matrix4.translation(x, bob, 0), Matrix4.rotation(turn, 0, 1, 0), tmp);
                Matrix4.multiply(tmp, Matrix4.rotation(-0.12f, 1, 0, 0), model);
                device.draw(coin, materials[iter], model);
            }
        }

        @Override
        public void onDispose(GraphicsDevice device) {
        }
    }

    /// A coin facing +Z: two textured caps and a rim, as one mesh. The rim takes
    /// the texture's edge, which is the coin's rim colour.
    static Mesh coin(GraphicsDevice device, float radius, float thickness) {
        float h = thickness / 2f;
        int capVerts = SEGMENTS + 2;
        int rimVerts = (SEGMENTS + 1) * 2;
        int total = capVerts * 2 + rimVerts;
        float[] v = new float[total * 8];
        int[] idx = new int[SEGMENTS * 3 * 2 + SEGMENTS * 6];
        int p = 0;
        int k = 0;
        for (int side = 0; side < 2; side++) {
            float z = side == 0 ? h : -h;
            float nz = side == 0 ? 1 : -1;
            int base = side * capVerts;
            p = put(v, p, 0, 0, z, 0, 0, nz, 0.5f, 0.5f);
            for (int s = 0; s <= SEGMENTS; s++) {
                double a = Math.PI * 2 * s / SEGMENTS;
                float cx = (float) Math.cos(a);
                float cy = (float) Math.sin(a);
                // The back mirrors u so its icon reads the right way round.
                float u = 0.5f + (side == 0 ? cx : -cx) * 0.5f;
                p = put(v, p, cx * radius, cy * radius, z, 0, 0, nz, u, 0.5f - cy * 0.5f);
            }
            for (int s = 0; s < SEGMENTS; s++) {
                idx[k++] = base;
                idx[k++] = side == 0 ? base + 1 + s : base + 2 + s;
                idx[k++] = side == 0 ? base + 2 + s : base + 1 + s;
            }
        }
        int rimBase = capVerts * 2;
        for (int s = 0; s <= SEGMENTS; s++) {
            double a = Math.PI * 2 * s / SEGMENTS;
            float cx = (float) Math.cos(a);
            float cy = (float) Math.sin(a);
            p = put(v, p, cx * radius, cy * radius, h, cx, cy, 0, 0.5f, 0.01f);
            p = put(v, p, cx * radius, cy * radius, -h, cx, cy, 0, 0.5f, 0.01f);
        }
        for (int s = 0; s < SEGMENTS; s++) {
            int a = rimBase + s * 2;
            idx[k++] = a;
            idx[k++] = a + 1;
            idx[k++] = a + 2;
            idx[k++] = a + 1;
            idx[k++] = a + 3;
            idx[k++] = a + 2;
        }
        VertexBuffer vb = device.createVertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, total);
        vb.setData(v);
        IndexBuffer ib = device.createIndexBuffer(idx.length);
        ib.setData(idx);
        return new Mesh(vb, ib, PrimitiveType.TRIANGLES);
    }

    private static int put(float[] v, int p, float x, float y, float z, float nx, float ny, float nz,
            float u, float w) {
        v[p] = x;
        v[p + 1] = y;
        v[p + 2] = z;
        v[p + 3] = nx;
        v[p + 4] = ny;
        v[p + 5] = nz;
        v[p + 6] = u;
        v[p + 7] = w;
        return p + 8;
    }
}
