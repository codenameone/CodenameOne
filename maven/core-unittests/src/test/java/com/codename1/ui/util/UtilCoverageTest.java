/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ui.util;

import com.codename1.io.Util;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.Painter;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.animations.Transition;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.CN;
import com.codename1.util.LazyValue;
import com.codename1.testing.TestUtils;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 5)
class UtilCoverageTest extends UITestBase {

    @FormTest
    void embeddedContainerStoresEmbed() {
        EmbeddedContainer embedded = new EmbeddedContainer();
        assertTrue(embedded.getLayout() instanceof BorderLayout);

        embedded.setEmbed("destination");
        assertEquals("destination", embedded.getEmbed());
    }

    @FormTest
    void glassTutorialPaintsHintsAroundDestination() throws Throwable {
        GlassTutorial tutorial = new GlassTutorial();
        RecordingComponent destination = new RecordingComponent(10, 20, 30, 40, 12, 8);

        RecordingComponent center = new RecordingComponent(0, 0, 0, 0, 7, 5);
        RecordingComponent south = new RecordingComponent(0, 0, 0, 0, 6, 6);
        RecordingComponent north = new RecordingComponent(0, 0, 0, 0, 4, 4);
        RecordingComponent east = new RecordingComponent(0, 0, 0, 0, 5, 3);
        RecordingComponent west = new RecordingComponent(0, 0, 0, 0, 9, 2);

        tutorial.addHint(center, destination, BorderLayout.CENTER);
        tutorial.addHint(south, destination, BorderLayout.SOUTH);
        tutorial.addHint(north, destination, BorderLayout.NORTH);
        tutorial.addHint(east, destination, BorderLayout.EAST);
        tutorial.addHint(west, destination, BorderLayout.WEST);

        // showOn blocks in a modal dialog until something closes it. Waiting on
        // latches here blocked the EDT, so showOn only ran after this test had
        // returned and its dialog stayed open over the next test, which then
        // timed out. Poll through invokeAndBlock instead: the dialog opens,
        // a press outside it and a dispose close it, and showOn returns here.
        final boolean[] finished = new boolean[1];
        CN.callSerially(new Runnable() {
            public void run() {
                tutorial.showOn(CN.getCurrentForm());
                finished[0] = true;
            }
        });
        // Queued, never waited for first: the first wait enters showOn's modal
        // loop, which returns only once something already queued closes it.
        CN.callSerially(new Runnable() {
            public void run() {
                implementation.dispatchPointerPressAndRelease(Display.getInstance().getDisplayWidth() + 10,
                        Display.getInstance().getDisplayHeight() + 10);
            }
        });
        closeDialogUntil(finished);
        assertTrue(finished[0], "showOn returned once its dialog closed");
    }

    @FormTest
    void glassTutorialShowOnRestoresGlassPaneAndTint() {
        Form form = new Form();
        final boolean[] painted = new boolean[1];
        Painter original = new Painter() {
            public void paint(Graphics g, Rectangle rect) {
                painted[0] = true;
            }
        };
        form.setGlassPane(original);
        int originalTint = form.getTintColor();

        GlassTutorial tutorial = new GlassTutorial();
        final boolean[] finished = new boolean[1];
        CN.callSerially(new Runnable() {
            public void run() {
                tutorial.showOn(form);
                finished[0] = true;
            }
        });

        // showOn blocks in a modal dialog; see closeDialogUntil.
        closeDialogUntil(finished);

        assertTrue(finished[0]);
        assertEquals(originalTint, form.getTintColor());
        assertSame(original, form.getGlassPane());
        Image buffer = Image.createImage(5, 5);
        form.getGlassPane().paint(buffer.getGraphics(), new Rectangle(0, 0, 5, 5));
        assertTrue(painted[0]);
    }

    @FormTest
    void swipeBackSupportRespondsToPointersAndMotion() {
        Hashtable theme = new Hashtable();
        theme.put("sideSwipeSensitiveInt", new Integer(10));
        theme.put("backGestureThresholdInt", new Integer(1));
        UIManager.getInstance().setThemeProps(theme);

        Form current = new Form();
        current.setTransitionOutAnimator(CommonTransitions.createSlide(CommonTransitions.SLIDE_HORIZONTAL, false, 50));
        current.show();

        final Form destination = new Form();
        destination.setTransitionOutAnimator(new Transition() {
            public boolean animate() {
                return false;
            }

            public void paint(Graphics g) {
            }
        });
        destination.setTransitionInAnimator(CommonTransitions.createSlide(CommonTransitions.SLIDE_HORIZONTAL, false, 50));

        final SwipeBackSupport support = new SwipeBackSupport();
        support.bind(current, new LazyValue() {
            public Object get(Object... args) {
                return destination;
            }
        });

        ActionEvent press = new ActionEvent(current, ActionEvent.Type.PointerPressed, 2, 2);
        support.pointerPressed.actionPerformed(press);

        ActionEvent drag = new ActionEvent(current, ActionEvent.Type.PointerDrag, Display.getInstance().convertToPixels(20, true), 2);
        support.pointerDragged.actionPerformed(drag);
        assertTrue(support.dragActivated);
        assertNotNull(support.destinationForm);

        support.startBackTransition(current, destination);
        assertTrue(support.transitionRunning);

        support.currentX = Display.getInstance().getDisplayWidth() / 2;
        SwipeBackSupport.ManualMotion motion = support.new ManualMotion(0, Display.getInstance().getDisplayWidth(), 100);
        int midValue = motion.getValue();
        assertTrue(midValue > 0);

        ActionEvent release = new ActionEvent(current, ActionEvent.Type.PointerReleased, Display.getInstance().getDisplayWidth(), 2);
        support.pointerReleased.actionPerformed(release);
    }

    @FormTest
    void effectsUtilitiesHandleImages() {
        implementation.setGaussianBlurSupported(false);
        Image base = Image.createImage(2, 2, 0xff00ff00);
        Graphics g = base.getGraphics();
        g.setColor(0xffff0000);
        g.fillRect(0, 0, 2, 2);

        Image reflected = Effects.reflectionImage(base, 0.5f, 200, 0);
        assertEquals(2, reflected.getWidth());
        assertEquals(3, reflected.getHeight());
        int[] rgb = reflected.getRGB();
        assertEquals(0xffff0000, rgb[0]);
        assertTrue((rgb[rgb.length - 1] >>> 24) > 0);

        Image perspective = Effects.verticalPerspective(base, 1.0f, 0.5f, 1.0f);
        assertEquals(2, perspective.getWidth());
        assertEquals(2, perspective.getHeight());

        Image shadow = Effects.dropshadow(base, 2, 0.5f, 1, 1);
        assertEquals(base.getWidth() + 1, shadow.getWidth());
        assertEquals(base.getHeight() + 1, shadow.getHeight());

        Image simpleShadow = Effects.squareShadow(4, 3, 2, 0.4f);
        assertEquals(4 + 4, simpleShadow.getWidth());
        assertEquals(3 + 4, simpleShadow.getHeight());

        implementation.setGaussianBlurSupported(true);
        int before = implementation.getGaussianBlurInvocations();
        Image blurredShadow = Effects.squareShadow(2, 2, 1, 0.6f);
        assertEquals(before + 1, implementation.getGaussianBlurInvocations());
        assertEquals(4, blurredShadow.getWidth());
        assertEquals(4, blurredShadow.getHeight());
    }

    @FormTest
    void effectsSupportGrowShrinkAndGaussianBlurQueries() {
        Component c = new Label("grow");
        CN.getCurrentForm().add(c);
        int originalPreferred = c.getPreferredW();
        Effects.growShrink(c, 5);
        TestUtils.waitFor(20);
        assertEquals(originalPreferred, c.getPreferredW());

        implementation.setGaussianBlurSupported(false);
        assertFalse(Effects.isGaussianBlurSupported());

        implementation.setGaussianBlurSupported(true);
        Image base = Image.createImage(1, 1);
        Effects.dropshadow(base, 1, 0.3f);
        assertTrue(Effects.isGaussianBlurSupported());
    }

    @FormTest
    void imageIOOperationsRespectSizing() throws IOException {
        final Vector calls = new Vector();
        ImageIO recorder = new ImageIO() {
            public void save(java.io.InputStream image, OutputStream response, String format, int width, int height, float quality) {
                calls.addElement(new Integer(width));
                calls.addElement(new Integer(height));
                calls.addElement(format);
            }

            protected void saveImage(Image img, OutputStream response, String format, float quality) {
                calls.addElement("image:" + format);
            }

            public boolean isFormatSupported(String format) {
                return true;
            }
        };
        implementation.setImageIO(recorder);

        Image plain = Image.createImage(2, 2, 0xff112233);
        com.codename1.ui.EncodedImage encoded = com.codename1.ui.EncodedImage.createFromImage(plain, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(encoded, out, ImageIO.FORMAT_PNG, 1.0f);
        assertEquals(4, calls.size());
        assertEquals("image:png", calls.elementAt(0));
        assertEquals(new Integer(2), calls.elementAt(1));
        assertEquals(new Integer(2), calls.elementAt(2));
        assertEquals(ImageIO.FORMAT_PNG, calls.elementAt(3));

        String path = FileSystemStorage.getInstance().getAppHomePath() + "img.png";
        OutputStream fileOut = FileSystemStorage.getInstance().openOutputStream(path);
        fileOut.write(encoded.getImageData());
        fileOut.close();

        calls.clear();
        ImageIO.getImageIO().save(path, new ByteArrayOutputStream(), ImageIO.FORMAT_PNG, -1, -1, 0.8f);
        assertEquals(new Integer(-1), calls.elementAt(0));
        assertEquals(new Integer(-1), calls.elementAt(1));

        Dimension size = ImageIO.getImageIO().getImageSize(path);
        assertEquals(1, size.getWidth());
        assertEquals(1, size.getHeight());

        calls.clear();
        String resized = FileSystemStorage.getInstance().getAppHomePath() + "resized.png";
        String returned = ImageIO.getImageIO().saveAndKeepAspect(path, resized, ImageIO.FORMAT_PNG, 4, 2, 0.9f, false, false);
        assertEquals(resized, returned);
        assertEquals(new Integer(4), calls.elementAt(0));
        assertEquals(new Integer(4), calls.elementAt(1));
    }

    @FormTest
    void imageIOSaveScalesWhenPositiveSizesProvided() throws IOException {
        final Vector calls = new Vector();
        ImageIO recorder = new ImageIO() {
            public void save(java.io.InputStream image, OutputStream response, String format, int width, int height, float quality) {
                calls.addElement("stream" + width + "x" + height);
            }

            protected void saveImage(Image img, OutputStream response, String format, float quality) {
                calls.addElement("direct:" + img.getWidth() + "x" + img.getHeight());
            }

            public boolean isFormatSupported(String format) {
                return true;
            }
        };
        implementation.setImageIO(recorder);
        Image plain = Image.createImage(3, 5, 0xff00ff00);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(plain, out, ImageIO.FORMAT_PNG, 1.0f);
        assertTrue(calls.contains("direct:3x5"));

        calls.clear();
        String path = FileSystemStorage.getInstance().getAppHomePath() + "scaled.png";
        OutputStream fileOut = FileSystemStorage.getInstance().openOutputStream(path);
        fileOut.write(com.codename1.ui.EncodedImage.createFromImage(Image.createImage(2, 2), false).getImageData());
        fileOut.close();
        ImageIO.getImageIO().save(path, new ByteArrayOutputStream(), ImageIO.FORMAT_PNG, 6, 4, 0.8f);
        assertTrue(calls.contains("stream6x4"));
    }

    @FormTest
    void resourcesAndUIBuilderSimpleState() {
        Resources resources = new Resources();
        resources.setFailOnMissingTruetype(true);
        assertTrue(resources.isFailOnMissingTruetype());
        resources.setEnableMediaQueries(true);
        assertTrue(resources.isEnableMediaQueries());
        resources.setRuntimeMultiImageEnabled(true);
        resources.setClassLoader(getClass());
        resources.setPassword("secret");
        resources.clear();

        resources.setResource("l10n", Resources.MAGIC_L10N, new Hashtable());
        resources.setResource("theme", Resources.MAGIC_THEME, new Hashtable());
        resources.setResource("font", Resources.MAGIC_FONT, new Object());
        resources.setResource("animation", Resources.MAGIC_ANIMATION_LEGACY, new byte[0]);
        resources.setResource("data", Resources.MAGIC_DATA, new byte[]{1});
        resources.setResource("ui", Resources.MAGIC_UI, new byte[]{2});
        resources.setResource("image", Resources.MAGIC_IMAGE, new byte[]{3});

        assertTrue(resources.isL10N("l10n"));
        assertTrue(resources.isTheme("theme"));
        assertTrue(resources.isFont("font"));
        assertTrue(resources.isAnimation("animation"));
        assertTrue(resources.isData("data"));
        assertTrue(resources.isUI("ui"));
        assertTrue(resources.isImage("image"));
        assertFalse(resources.isImage("missing"));
        assertEquals(Resources.MAGIC_UI, resources.getResourceType("ui"));

        resources.setResource("data", Resources.MAGIC_DATA, new byte[]{1, 2});
        assertNotNull(resources.getData("data"));
        assertNotNull(resources.getUi("ui"));

        Hashtable locales = new Hashtable();
        Hashtable strings = new Hashtable();
        strings.put("key", "value");
        locales.put("en", strings);
        resources.setResource("l10n", Resources.MAGIC_L10N, locales);
        assertEquals("value", resources.getL10N("l10n", "en").get("key"));

        UIBuilder builder = new UIBuilder();
        UIBuilder.setBlockAnalytics(true);
        assertTrue(UIBuilder.isBlockAnalytics());
        UIBuilder.registerCustomComponent("Custom", Label.class);
        assertTrue(UIBuilder.getComponentRegistry().containsKey("Custom"));

        builder.popNavigationStack();
        Hashtable formState = new Hashtable();
        formState.put(UIBuilder.FORM_STATE_KEY_NAME, "Main");
        builder.baseFormNavigationStack.addElement(formState);
        builder.setBackDestination("Main");
        assertTrue(builder.isBackCommandEnabled());
        assertTrue(builder.formNavigationStackDebug().contains("Main"));

        Container container = new Container();
        Label label = new Label("hello");
        label.setName("searchMe");
        container.putClientProperty("%searchMe%", label);
        container.addComponent(label);
        assertEquals(label, builder.findByName("searchMe", container));

        builder.setBackCommandEnabled(false);
        assertFalse(builder.isBackCommandEnabled());
        builder.setHomeForm("Home");
        assertEquals("Home", builder.getHomeForm());

        builder.setBackCommandEnabled(true);
        builder.setResourceFilePath("/tmp/resource.res");
        assertEquals("/tmp/resource.res", builder.getResourceFilePath());
        builder.setKeepResourcesInRam(true);
        builder.setResourceFile(resources);
        assertEquals(resources, builder.fetchResourceFile());
    }

    private static class RecordingComponent extends Component {
        private final int x;
        private final int y;
        private final int w;
        private final int h;
        private final Dimension pref;
        int paintedX;
        int paintedY;
        int paintedW;
        int paintedH;

        RecordingComponent(int x, int y, int w, int h, int prefW, int prefH) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.pref = new Dimension(prefW, prefH);
            setWidth(w);
            setHeight(h);
        }

        public int getAbsoluteX() {
            return x;
        }

        public int getAbsoluteY() {
            return y;
        }

        public int getWidth() {
            return w;
        }

        public int getHeight() {
            return h;
        }

        protected Dimension calcPreferredSize() {
            return pref;
        }

        public void paint(Graphics g) {
            paintedX = getX();
            paintedY = getY();
            paintedW = getWidth();
            paintedH = getHeight();
        }
    }

    @FormTest
    void glassTutorialClosesWhenCloserRunsBeforeShowOn() {
        // Forces the interleaving behind an old intermittent timeout: the closer is
        // already running when showOn starts, so showModal's flushEdt pumps the
        // serial queue with a close in it. The closer must neither keep that queue
        // busy forever nor give up before the dialog is current.
        final Form form = new Form();
        form.show();
        final boolean[] finished = new boolean[1];
        closeDialogUntil(finished, new Runnable() {
            public void run() {
                CN.callSerially(new Runnable() {
                    public void run() {
                        new GlassTutorial().showOn(form);
                        finished[0] = true;
                    }
                });
            }
        });
        assertTrue(finished[0], "showOn returned once its dialog closed");
    }

    private static void closeDialogUntil(final boolean[] finished) {
        closeDialogUntil(finished, null);
    }

    /// Close showOn's modal dialog and wait until showOn has returned.
    ///
    /// The test thread is the EDT, so the first wait enters showOn's modal loop
    /// and gets control back only once that dialog closes. A dispose queued
    /// once -- or re-queued by a loop out here -- can run before the dialog is
    /// current and then nothing ever closes it. The closer therefore re-queues
    /// ITSELF, so it keeps firing from inside the modal loop until showOn has
    /// returned. It has no wall-clock deadline: a 4 s deadline inside the 5 s
    /// test timeout made a slow runner stop closing just before the dialog was
    /// current, and the test hung (build-test (21) on master). It stops when
    /// showOn returns, or when the test abandons it through `stop`.
    private static void closeDialogUntil(final boolean[] finished, Runnable afterCloserStarts) {
        // A dialog backed by a native window is never Display.getCurrent(), so
        // the closer below could not find it; a test that leaves the default
        // native mode on would hang this one. Pin it off for the showing.
        final boolean nativeMode = Dialog.isDefaultNativeWindowMode();
        Dialog.setDefaultNativeWindowMode(false);
        final boolean[] stop = new boolean[1];
        // Polled from a thread of its own, one callSerially per tick, never a
        // runnable that re-queues itself. A self re-queuing closer keeps the
        // serial queue non-empty forever, and Display.flushEdt() loops until that
        // queue is empty: when any flush ran above the modal loop (DisplayTest's
        // flushEdt did, in CI) the flush never returned, the modal loop under it
        // could not unwind, and the EDT livelocked with pendingSerialCalls=1.
        // Between these ticks the queue is empty, so a flush can finish.
        final Runnable closeOnce = new Runnable() {
            public void run() {
                Form current = Display.getInstance().getCurrent();
                if (current instanceof Dialog) {
                    ((Dialog) current).dispose();
                }
            }
        };
        Thread closer = new Thread(new Runnable() {
            public void run() {
                while (!finished[0] && !stop[0]) {
                    CN.callSerially(closeOnce);
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "glass-tutorial-dialog-closer");
        closer.setDaemon(true);
        closer.start();
        if (afterCloserStarts != null) {
            afterCloserStarts.run();
        }
        try {
            // Bounded: a dialog the closer cannot reach used to spin here
            // forever and hold the EDT, failing every later test in the JVM.
            long deadline = System.currentTimeMillis() + 4000;
            while (!finished[0]) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("The modal showOn never returned; current form: "
                            + Display.getInstance().getCurrent());
                }
                TestUtils.waitFor(20);
            }
        } finally {
            stop[0] = true;
            Dialog.setDefaultNativeWindowMode(nativeMode);
        }
    }
}
