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
package com.codename1.gaming;

import com.codename1.gpu.Camera;
import com.codename1.gpu.Environment;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.Matrix4;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PostProcess;
import com.codename1.gpu.Primitives;
import com.codename1.gpu.RenderState;
import com.codename1.gpu.Renderer;
import com.codename1.gpu.Texture;
import com.codename1.ui.Image;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Draws a `Scene` of `Sprite`s on the GPU, implementing the `com.codename1.gpu`
/// `com.codename1.gpu.Renderer` contract so it can be hosted in a
/// `com.codename1.gpu.RenderView` (which `GameView` does for you).
///
/// Each frame it sets up an orthographic camera that maps one world unit to one
/// pixel with the origin at the top left and y pointing down, then draws every
/// visible sprite as a textured quad: a shared unit quad mesh scaled/rotated/
/// translated by a per sprite model matrix, with a `com.codename1.gpu.Material.Type#SPRITE`
/// material (alpha blended, depth test off) whose texture is the sprite's image and
/// whose color is the sprite's tint. Images are uploaded to
/// `com.codename1.gpu.Texture`s lazily and cached.
///
/// Use it directly for a custom host, or let `GameView` create and drive one:
///
/// ```java
/// SpriteRenderer r = new SpriteRenderer();
/// r.getScene().add(mySprite);
/// RenderView view = new RenderView(r).setContinuous(true);
/// form.add(BorderLayout.CENTER, view);
/// ```
public class SpriteRenderer implements Renderer {
    /// Callbacks invoked by the renderer on the render thread (used by `GameView` to
    /// run game logic and to let the game allocate GPU resources once the device is
    /// ready).
    interface Updatable {
        /// Invoked once after the GPU device is created, before the first frame.
        void setup(GraphicsDevice device);

        /// Invoked every frame before the scene is drawn.
        void frame(double deltaSeconds);
    }

    private final Scene scene;
    private Updatable updatable;
    private int clearColor = 0xff000000;

    private final GameCamera gameCamera = new GameCamera();
    private final Camera camera = new Camera();
    private final Light light = new Light();
    private final Environment environment = new Environment();
    // what the touch controls are drawn in: no fog, no tone mapping
    private final Environment plain = new Environment();
    private PostProcess postProcess;
    private long startTime;
    private final List models = new ArrayList();
    private TouchControls controls;
    private Mesh quad;
    private Material material;
    private RenderState spriteState2D;
    private RenderState spriteState3D;
    private Map textures;
    // images whose textures were asked back; see releaseTexture
    private final List released = new ArrayList();
    private Image discImage;
    private Image ringImage;
    private Map labelImages;
    private int viewWidth;
    private int viewHeight;
    private long lastTime;
    private boolean hasLast;

    // reusable model-matrix scratch buffers (onFrame is single threaded)
    private final float[] scratchA = new float[16];
    private final float[] scratchB = new float[16];
    private final float[] model = new float[16];

    /// Creates a renderer with a fresh empty `Scene`.
    public SpriteRenderer() {
        this(new Scene());
    }

    /// Creates a renderer drawing the given scene.
    public SpriteRenderer(Scene scene) {
        this.scene = scene;
    }

    /// The scene this renderer draws; add and remove sprites here.
    public Scene getScene() {
        return scene;
    }

    /// The camera this renderer draws through. Leave it in its default 2D mode for a
    /// classic sprite game, or put it in `GameCamera#MODE_PERSPECTIVE` to render the
    /// sprites as billboards in a 3D world.
    public GameCamera getCamera() {
        return gameCamera;
    }

    /// The directional light used to shade lit 3D `Model`s. Configure it with
    /// `com.codename1.gpu.Light#setDirection(float, float, float)` etc.
    public Light getLight() {
        return light;
    }

    /// The fog, hemisphere ambient and tone mapping the 3D scene is shaded in.
    /// The default changes nothing.
    public Environment getEnvironment() {
        return environment;
    }

    /// Sets the full screen effects applied to a perspective scene, or null for
    /// none. The touch controls are drawn after them and are never affected.
    public void setPostProcess(PostProcess postProcess) {
        this.postProcess = postProcess;
    }

    /// Returns the full screen effects, or null if there are none.
    public PostProcess getPostProcess() {
        return postProcess;
    }

    /// Adds a 3D model to be drawn (in perspective mode) alongside the sprites.
    public void addModel(Model model) {
        models.add(model);
    }

    /// Removes a previously added 3D model.
    public void removeModel(Model model) {
        models.remove(model);
    }

    /// The number of 3D models in this renderer.
    public int getModelCount() {
        return models.size();
    }

    /// Releases the texture this renderer keeps for an image, and forgets the
    /// image.
    ///
    /// The renderer uploads every image a sprite is drawn with once, and keeps
    /// the texture until it is disposed itself. That is right for the art of a
    /// game, and wrong for an image that is made, shown for a while and never
    /// shown again -- a text painted into an image, a generated frame: each one
    /// would hold its texture, and the image with it, for as long as the view
    /// lives. Call this when such an image is no longer drawn.
    ///
    /// The GPU is not touched here, since only a renderer callback has the
    /// device: the texture is disposed at the start of the next frame, before
    /// anything is drawn. So it may be called from the frame itself (`GameView`'s
    /// `update`), and an image released and drawn again -- in the same frame or
    /// any later one -- is simply uploaded again. An image the renderer has no
    /// texture for, or null, is ignored.
    ///
    /// Like every change to the scene, it belongs on the thread that runs the
    /// frame.
    ///
    /// #### Parameters
    ///
    /// - `image`: the image whose texture is no longer needed
    public void releaseTexture(Image image) {
        if (image != null && textures != null && textures.containsKey(image)) {
            released.add(image);
        }
    }

    /// The number of images this renderer holds a texture for at the moment:
    /// those drawn since the device was created and not released since.
    public int getTextureCount() {
        return textures == null ? 0 : textures.size();
    }

    /// Disposes the textures that were released since the last frame. An image
    /// released twice is found in the map only the first time, so no texture is
    /// handed to the device twice.
    private void disposeReleased(GraphicsDevice device) {
        int n = released.size();
        for (int i = 0; i < n; i++) {
            Texture t = (Texture) textures.remove(released.get(i));
            if (t != null) {
                device.dispose(t);
            }
        }
        released.clear();
    }

    /// The ARGB color the framebuffer is cleared to each frame.
    public void setClearColor(int argb) {
        this.clearColor = argb;
    }

    public int getClearColor() {
        return clearColor;
    }

    void setUpdatable(Updatable updatable) {
        this.updatable = updatable;
    }

    /// Sets the on-screen `TouchControls` this renderer draws as a screen-space
    /// overlay (set by `GameView`).
    void setControls(TouchControls controls) {
        this.controls = controls;
    }

    /// Sets the logical coordinate space the scene is drawn in, in Codename One
    /// component pixels. Game logic (sprite positions, the joystick, touch handling)
    /// all work in this space, which can differ from the GPU framebuffer size (the GL
    /// surface is sized in device pixels and may be scaled by the display's backing
    /// factor). The renderer maps one world unit to one logical pixel while the GL
    /// viewport still covers the full framebuffer, so the picture fills the surface
    /// without the two coordinate spaces drifting apart. `GameView` calls this every
    /// frame with its own size.
    void setLogicalSize(int width, int height) {
        if (width > 0 && height > 0) {
            viewWidth = width;
            viewHeight = height;
        }
    }

    @Override
    public void onInit(GraphicsDevice device) {
        quad = Primitives.quad(device, 1f);
        // 2D: ignore depth entirely (draw order wins). 3D: still alpha blended with
        // no depth write, but depth-test against opaque 3D models so closer geometry
        // occludes the billboards.
        // Sprites are flat quads (billboards in 3D); never cull a face, otherwise a
        // sprite flipped to face the other way (negative scaleX/scaleY) reverses its
        // winding and vanishes.
        spriteState2D = RenderState.transparent().setDepthTest(false)
                .setCullMode(RenderState.CullMode.NONE);
        spriteState3D = RenderState.transparent().setDepthTest(true)
                .setCullMode(RenderState.CullMode.NONE);
        material = new Material(Material.Type.SPRITE).setRenderState(spriteState2D);
        textures = new HashMap();
        // a new device: what was released belonged to the one before it
        released.clear();
        labelImages = new HashMap();
        discImage = circleTexture(128, 0f, 1f);
        ringImage = circleTexture(128, 0.72f, 1f);
        hasLast = false;
        if (updatable != null) {
            updatable.setup(device);
        }
    }

    @Override
    public void onResize(GraphicsDevice device, int width, int height) {
        // width/height are the GL framebuffer size in device pixels: use them for the
        // viewport (which must cover the whole framebuffer) but NOT for the coordinate
        // mapping -- that comes from setLogicalSize() in component pixels. Until the
        // host sets a logical size, fall back to the framebuffer size so a bare
        // RenderView still renders.
        if (viewWidth <= 0 || viewHeight <= 0) {
            viewWidth = width;
            viewHeight = height;
        }
        device.setViewport(0, 0, width, height);
    }

    private float shaderClock;

    @Override
    public void onFrame(GraphicsDevice device) {
        long now = System.currentTimeMillis();
        double dt = hasLast ? (now - lastTime) / 1000.0 : 0;
        lastTime = now;
        hasLast = true;
        // The wall clock can be set back (by the user, or a time sync); a
        // frame never runs backwards, it just takes no time.
        if (dt < 0) {
            dt = 0;
        } else if (dt > 0.25) {
            dt = 0.25;
        }

        if (updatable != null) {
            updatable.frame(dt);
        }
        scene.update(dt);
        // the clock animated shaders read; wrapped hourly so a float keeps
        // sub-millisecond precision in a session that runs for days
        shaderClock += (float) dt;
        if (shaderClock > 3600f) {
            shaderClock -= 3600f;
        }
        device.setTime(shaderClock);
        if (!released.isEmpty()) {
            disposeReleased(device);
        }

        // configure the GPU camera from the GameCamera each frame so a moving 3D
        // camera (or a switch between 2D and perspective) takes effect immediately.
        gameCamera.apply(camera, viewWidth, viewHeight);
        device.setCamera(camera);
        device.setLight(light);
        device.setEnvironment(environment);
        boolean perspective = gameCamera.getMode() == GameCamera.MODE_PERSPECTIVE;
        int modelCount = models.size();

        // the shadow map is rendered from the light before the frame itself
        if (perspective && light.isShadows() && device.beginShadowPass(light)) {
            // A caster well outside the map cannot shade anything in it. The
            // margin allows for the model's own size and its shadow's length.
            float reach = light.getShadowExtent() * 1.5f + 12f;
            float cx = light.getShadowCenterX();
            float cz = light.getShadowCenterZ();
            for (int i = 0; i < modelCount; i++) {
                Model m = (Model) models.get(i);
                if (m.isVisible() && m.getMesh() != null && m.getMaterial().isCastShadows()) {
                    if (m.getInstanceCount() > 0) {
                        // copies spread past the model's own position; cull none
                        device.drawInstanced(m.getMesh(), m.getMaterial(), m.instanceMatrices(),
                                m.instanceColors(), m.getInstanceCount());
                        continue;
                    }
                    float[] mm = m.modelMatrix();
                    float dx = mm[12] - cx;
                    float dz = mm[14] - cz;
                    if (dx * dx + dz * dz > reach * reach) {
                        continue;
                    }
                    device.draw(m.getMesh(), m.getMaterial(), mm);
                }
            }
            device.endShadowPass();
        }
        boolean post = perspective && postProcess != null
                && device.beginPostProcess(postProcess, viewWidth, viewHeight);
        device.clear(clearColor, true, true);

        // opaque 3D models first (they write depth), then alpha-blended sprites.
        for (int i = 0; i < modelCount; i++) {
            Model m = (Model) models.get(i);
            if (m.isVisible() && m.getMesh() != null) {
                if (m.getInstanceCount() > 0) {
                    device.drawInstanced(m.getMesh(), m.getMaterial(), m.instanceMatrices(),
                            m.instanceColors(), m.getInstanceCount());
                } else {
                    device.draw(m.getMesh(), m.getMaterial(), m.modelMatrix());
                }
            }
        }

        material.setRenderState(perspective ? spriteState3D : spriteState2D);
        scene.ensureSorted();
        int count = scene.size();
        for (int i = 0; i < count; i++) {
            Sprite s = scene.get(i);
            if (!s.isVisible() || s.getImage() == null) {
                continue;
            }
            Texture t = texture(device, s.getImage());
            material.setTexture(t).setColor(s.getColor());
            device.draw(quad, material, modelMatrix(s));
        }

        if (post) {
            if (startTime == 0) {
                startTime = now;
            }
            device.endPostProcess((now - startTime) / 1000f);
        }
        device.setEnvironment(plain);
        drawControls(device);
    }

    /// Draws the on-screen `TouchControls` as a 2D screen-space overlay on top of the
    /// scene, regardless of whether the game camera is 2D or perspective.
    private void drawControls(GraphicsDevice device) {
        if (controls == null || !controls.isVisible() || !controls.hasControls()) {
            return;
        }
        // dedicated pixel-space orthographic camera so controls sit in screen space
        camera.setOrthographic(viewHeight, -1000f, 1000f)
                .setAspect((float) viewWidth / Math.max(1, viewHeight))
                .setPosition(0f, 0f, 1f)
                .setTarget(0f, 0f, 0f)
                .setUp(0f, 1f, 0f);
        device.setCamera(camera);
        material.setRenderState(spriteState2D);

        VirtualJoystick j = controls.getJoystick();
        if (j != null) {
            screenQuad(device, ringImage, j.getCenterX(), j.getCenterY(),
                    j.getRadius() * 2, j.getRadius() * 2, 0x80ffffff);
            screenQuad(device, discImage, j.getKnobX(), j.getKnobY(),
                    j.getKnobRadius() * 2, j.getKnobRadius() * 2,
                    j.isActive() ? 0xd0ffffff : 0x90ffffff);
            if (j.isActive() && controls.isReplaying()) {
                touchMark(device, j.getKnobX(), j.getKnobY(), j.getKnobRadius());
            }
        }
        int bn = controls.getButtonCount();
        for (int i = 0; i < bn; i++) {
            VirtualButton b = controls.getButton(i);
            int col = b.isPressed() ? brighten(b.getColor()) : b.getColor();
            // a held button sinks a little, so a press reads at a glance
            float d = b.getRadius() * (b.isPressed() ? 1.84f : 2f);
            screenQuad(device, discImage, b.getCenterX(), b.getCenterY(), d, d, col);
            if (b.getLabel() != null) {
                // the label is a texture of its own, tinted by its own colour
                screenQuad(device, labelImage(b.getLabel()), b.getCenterX(), b.getCenterY(),
                        b.getRadius() * 2, b.getRadius() * 2, b.getLabelColor());
            }
            if (b.isPressed() && controls.isReplaying()) {
                touchMark(device, b.getCenterX(), b.getCenterY(), b.getRadius());
            }
        }
    }

    /// A fingertip over a control a replay is holding, since no finger is
    /// there to show it: a soft dark disc with a light rim.
    private void touchMark(GraphicsDevice device, float cx, float cy, float r) {
        screenQuad(device, discImage, cx, cy, r * 1.5f, r * 1.5f, 0x55ffffff);
        screenQuad(device, discImage, cx, cy, r * 1.2f, r * 1.2f, 0x66202838);
    }

    /// Draws a textured quad centered at the given screen pixel position.
    private void screenQuad(GraphicsDevice device, Image image, float cx, float cy,
            float w, float h, int color) {
        Texture t = texture(device, image);
        material.setTexture(t).setColor(color);
        float worldX = cx - viewWidth / 2f;
        float worldY = viewHeight / 2f - cy;
        Matrix4.multiply(Matrix4.translation(worldX, worldY, 0f),
                Matrix4.scaling(w, h, 1f), model);
        device.draw(quad, material, model);
    }

    /// A button label in white on a transparent square, cached per label
    /// string. The text is drawn at its natural size and then scaled to fit
    /// the disc, so a label of any length is shown whole: stepping down
    /// through the system sizes alone still clipped a word like "Jump" on a
    /// dense screen, where even the small font is wider than the texture.
    private Image labelImage(String label) {
        Image img = (Image) labelImages.get(label);
        if (img == null) {
            int size = 128;
            com.codename1.ui.Font f = com.codename1.ui.Font.createSystemFont(
                    com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_BOLD,
                    com.codename1.ui.Font.SIZE_LARGE);
            int tw = Math.max(1, f.stringWidth(label));
            int th = Math.max(1, f.getHeight());
            Image text = Image.createImage(tw + 4, th, 0);
            com.codename1.ui.Graphics tg = text.getGraphics();
            tg.setAntiAliased(true);
            tg.setAntiAliasedText(true);
            tg.setFont(f);
            tg.setColor(0xffffff);
            tg.drawString(label, 2, 0);
            float fit = Math.min(size * 0.74f / (tw + 4), size * 0.5f / th);
            int dw = Math.max(1, (int) ((tw + 4) * fit));
            int dh = Math.max(1, (int) (th * fit));
            img = Image.createImage(size, size, 0);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.setAntiAliased(true);
            g.drawImage(text, (size - dw) / 2, (size - dh) / 2, dw, dh);
            labelImages.put(label, img);
        }
        return img;
    }

    /// Builds a soft-edged white circle (or ring) texture as an ARGB image. Pixels
    /// whose normalized radius is between `innerFrac` and `outerFrac` are opaque
    /// white; the rest is transparent, with ~1px antialiased edges.
    private static Image circleTexture(int size, float innerFrac, float outerFrac) {
        int[] px = new int[size * size];
        float c = (size - 1) / 2f;
        float rOut = outerFrac * c;
        float rIn = innerFrac * c;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = x - c;
                float dy = y - c;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float a = clamp01(rOut - d + 0.5f);
                if (innerFrac > 0f) {
                    a = Math.min(a, clamp01(d - rIn + 0.5f));
                }
                int alpha = (int) (a * 255);
                px[y * size + x] = (alpha << 24) | 0xffffff;
            }
        }
        return Image.createImage(px, size, size);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /// Lightens an ARGB color toward white (used to show a pressed button).
    private static int brighten(int argb) {
        int a = (argb >>> 24) & 0xff;
        int r = Math.min(255, ((argb >> 16) & 0xff) + 60);
        int g = Math.min(255, ((argb >> 8) & 0xff) + 60);
        int b = Math.min(255, (argb & 0xff) + 60);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public void onDispose(GraphicsDevice device) {
        if (textures != null) {
            java.util.Iterator it = textures.values().iterator();
            while (it.hasNext()) {
                device.dispose((Texture) it.next());
            }
            textures.clear();
        }
        // their textures went with the rest, just above
        released.clear();
        if (quad != null) {
            device.dispose(quad.getVertices());
            device.dispose(quad.getIndices());
            quad = null;
        }
    }

    private Texture texture(GraphicsDevice device, Image image) {
        Texture t = (Texture) textures.get(image);
        if (t == null) {
            t = device.createTexture(image);
            textures.put(image, t);
        }
        return t;
    }

    /// Builds the sprite's model matrix, dispatching on the camera mode.
    private float[] modelMatrix(Sprite s) {
        if (gameCamera.getMode() == GameCamera.MODE_PERSPECTIVE) {
            return billboardMatrix(s);
        }
        return orthoMatrix(s);
    }

    /// 2D path: translate the anchor to the origin, scale to the pixel size, rotate,
    /// then translate to the sprite's world position (pixel coordinates converted to
    /// the camera's centered, y-up space).
    private float[] orthoMatrix(Sprite s) {
        float w = s.getRenderWidth() * s.getScaleX();
        float h = s.getRenderHeight() * s.getScaleY();
        float worldX = (float) (s.getX() - scene.getCameraX() * s.getParallaxX()) - viewWidth / 2f;
        float worldY = viewHeight / 2f - (float) (s.getY() - scene.getCameraY() * s.getParallaxY());

        // anchor offset in unit-quad space so the anchor lands at the position
        float[] anchor = Matrix4.translation(0.5f - (float) s.getAnchorX(),
                (float) s.getAnchorY() - 0.5f, 0f);
        float[] scale = Matrix4.scaling(w, h, 1f);
        // screen rotation is clockwise; negate for the y-up world
        float[] rot = Matrix4.rotation((float) -Math.toRadians(s.getRotation()), 0f, 0f, 1f);
        float[] trans = Matrix4.translation(worldX, worldY, 0f);

        Matrix4.multiply(scale, anchor, scratchA);   // S * Ta
        Matrix4.multiply(rot, scratchA, scratchB);    // R * S * Ta
        Matrix4.multiply(trans, scratchB, model);     // T * R * S * Ta
        return model;
    }

    /// 3D path: orient a quad in world space so it always faces the camera (a
    /// billboard). The sprite's `Sprite#getX()`/`getY()`/`getZ()` is the world
    /// position and its size/scale are world units. The quad is anchored, scaled,
    /// rolled around the view axis, oriented by the camera billboard basis and then
    /// translated to the world position: `T * B * R * S * Ta`.
    private float[] billboardMatrix(Sprite s) {
        float w = s.getRenderWidth() * s.getScaleX();
        float h = s.getRenderHeight() * s.getScaleY();

        // y-up anchor offset. The anchor is in image space, y down, so anchor
        // 1 is the bottom edge: the quad must then lie above the position,
        // an offset of +0.5. It was 0.5 - anchorY, which hung a sprite
        // anchored at its feet one height below the ground it stood on.
        float[] anchor = Matrix4.translation(0.5f - (float) s.getAnchorX(),
                (float) s.getAnchorY() - 0.5f, 0f);
        float[] scale = Matrix4.scaling(w, h, 1f);
        float[] roll = Matrix4.rotation((float) -Math.toRadians(s.getRotation()), 0f, 0f, 1f);
        float[] basis = gameCamera.getBillboardBasis();
        float[] trans = Matrix4.translation((float) s.getX(), (float) s.getY(), (float) s.getZ());

        Matrix4.multiply(scale, anchor, scratchA);    // S * Ta
        Matrix4.multiply(roll, scratchA, scratchB);    // R * S * Ta
        Matrix4.multiply(basis, scratchB, scratchA);   // B * R * S * Ta
        Matrix4.multiply(trans, scratchA, model);      // T * B * R * S * Ta
        return model;
    }
}
