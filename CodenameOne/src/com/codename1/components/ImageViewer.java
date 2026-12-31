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
package com.codename1.components;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.ImageFactory;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.events.SelectionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.list.ListModel;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.TopLevelContainer;

/// ImageViewer allows zooming/panning an image and potentially flicking between multiple images
/// within a list of images.
///
/// E.g. the trivial usage works like this:
///
/// ```java
/// Form hi = new Form("ImageViewer", new BorderLayout());
/// Image duke = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0f);
/// ImageViewer iv = new ImageViewer(duke);
/// hi.add(BorderLayout.CENTER, iv);
/// hi.show();
/// ```
///
/// You can simulate pinch to zoom on the simulator by dragging the right button away from the top left corner to
/// zoom in and towards the top left corner to zoom out. On Mac touchpads you can drag two fingers to achieve that.
///
/// A more elaborate usage includes flicking between multiple images e.g.:
///
/// ```java
/// Form hi = new Form("ImageViewer", new BorderLayout());
///
/// Image red = Image.createImage(100, 100, 0xffff0000);
/// Image green = Image.createImage(100, 100, 0xff00ff00);
/// Image blue = Image.createImage(100, 100, 0xff0000ff);
/// Image gray = Image.createImage(100, 100, 0xffcccccc);
///
/// ImageViewer iv = new ImageViewer(red);
/// iv.setImageList(new DefaultListModel<>(red, green, blue, gray));
/// hi.add(BorderLayout.CENTER, iv);
/// ```
///
/// Optional navigation affordances can be enabled when using an image list:
///
/// ```java
/// iv.setNavigationArrowsVisible(true);
/// iv.setThumbnailsVisible(true);
/// iv.setThumbnailBarHeight(6f);
/// ```
///
/// These options can also be configured globally using theme constants:
///
/// - `imageviewerNavigationArrowsBool`
/// - `imageviewerThumbnailsBool`
/// - `imageviewerThumbnailBarHeightMM`
///
/// You can even download image URL's dynamically into the `ImageViewer` thanks to the usage of the
/// `com.codename1.ui.list.ListModel`. E.g. in this model book cover images are downloaded dynamically:
///
/// ```java
/// Form hi = new Form("ImageViewer", new BorderLayout());
/// final EncodedImage placeholder = EncodedImage.createFromImage(
///         FontImage.createMaterial(FontImage.MATERIAL_SYNC, s).
///                 scaled(300, 300), false);
///
/// class ImageList implements ListModel {
///     private int selection;
///     private String[] imageURLs = {
///         "http://awoiaf.westeros.org/images/thumb/9/93/AGameOfThrones.jpg/300px-AGameOfThrones.jpg",
///         "http://awoiaf.westeros.org/images/thumb/3/39/AClashOfKings.jpg/300px-AClashOfKings.jpg",
///         "http://awoiaf.westeros.org/images/thumb/2/24/AStormOfSwords.jpg/300px-AStormOfSwords.jpg",
///         "http://awoiaf.westeros.org/images/thumb/a/a3/AFeastForCrows.jpg/300px-AFeastForCrows.jpg",
///         "http://awoiaf.westeros.org/images/7/79/ADanceWithDragons.jpg"
///     };
///     private Image[] images;
///     private EventDispatcher listeners = new EventDispatcher();
///
///     public ImageList() {
///         this.images = new EncodedImage[imageURLs.length];
///     }
///
///     public Image getItemAt(final int index) {
///         if(images[index] == null) {
///             images[index] = placeholder;
///             Util.downloadUrlToStorageInBackground(imageURLs[index], "list" + index, (e) -> {
///                     try {
///                         images[index] = EncodedImage.create(Storage.getInstance().createInputStream("list" + index));
///                         listeners.fireDataChangeEvent(index, DataChangedListener.CHANGED);
///                     } catch(IOException err) {
///                         err.printStackTrace();
///                     }
///             });
///         }
///         return images[index];
///     }
///
///     public int getSize() {
///         return imageURLs.length;
///     }
///
///     public int getSelectedIndex() {
///         return selection;
///     }
///
///     public void setSelectedIndex(int index) {
///         selection = index;
///     }
///
///     public void addDataChangedListener(DataChangedListener l) {
///         listeners.addListener(l);
///     }
///
///     public void removeDataChangedListener(DataChangedListener l) {
///         listeners.removeListener(l);
///     }
///
///     public void addSelectionListener(SelectionListener l) {
///     }
///
///     public void removeSelectionListener(SelectionListener l) {
///     }
///
///     public void addItem(Image item) {
///     }
///
///     public void removeItem(int index) {
///     }
/// };
///
/// ImageList imodel = new ImageList();
///
/// ImageViewer iv = new ImageViewer(imodel.getItemAt(0));
/// iv.setImageList(imodel);
/// hi.add(BorderLayout.CENTER, iv);
/// ```
public class ImageViewer extends Component {
    /// Indicates the initial position of the image in the viewer to FIT to the
    /// component size
    public final static int IMAGE_FIT = 0;
    /// Indicates the initial position of the image in the viewer to FILL the
    /// component size.
    /// Notice this type might drop edges of the images in order to stretch the image
    /// to the full size of the Component.
    public final static int IMAGE_FILL = 1;
    private static final int MIN_ZOOM = 1;
    private static final int MAX_ZOOM = 10;
    /// The crop box.  This is automatically updated whenever pan/zoom is changed.
    private final CropBox cropBox = new CropBox();
    private CropOverlay crop;
    private float cropAspectRatio;
    private boolean cropCircle;
    private float zoom = 1;
    private float currentZoom = 1;
    private Image image;
    private int imageX;
    private int imageY;
    private int imageDrawWidth;
    private int imageDrawHeight;
    private float panPositionX = 0.5f;
    private float panPositionY = 0.5f;
    private int pressX;
    private int pressY;
    private ListModel<Image> swipeableImages;
    private DataChangedListener listListener;
    private Image swipePlaceholder;
    private float swipeThreshold = 0.4f;
    private int imageInitialPosition = IMAGE_FIT;
    private Motion motion;
    private boolean zooming = false;
    private boolean animateZoom = true;
    /// Allows the image to scale down when image initial position is set to fit
    /// this is off by default since the UX isn't great
    private boolean allowScaleDown;
    // return values from image aspect calc
    private int prefX;
    private int prefY;
    private int prefW;
    private int prefH;
    private boolean eagerLock = true;
    private boolean selectLock;
    private boolean cycleLeft = true;
    private boolean cycleRight = true;
    private boolean isPinchZooming;
    private boolean navigationArrowsVisible;
    private boolean thumbnailsVisible;
    private float thumbnailBarHeightMM = 6f;
    private int pointerPressedAction;
    private int pointerPressedThumbnailIndex = -1;
    private boolean delegatingDragToParent;

    /// Default constructor
    public ImageViewer() {
        setFocusable(true);
        setUIIDFinal("ImageViewer");
        getAllStyles().setBgTransparency(0x0);
        initThemeConstants();
    }

    private void initThemeConstants() {
        UIManager manager = getUIManager();
        String uiidPrefix = getUIID().toLowerCase();
        navigationArrowsVisible = manager.isThemeConstant(uiidPrefix + "NavigationArrowsBool", navigationArrowsVisible);
        thumbnailsVisible = manager.isThemeConstant(uiidPrefix + "ThumbnailsBool", thumbnailsVisible);
        thumbnailBarHeightMM = parseFloatThemeConstant(manager.getThemeConstant(uiidPrefix + "ThumbnailBarHeightMM", Float.toString(thumbnailBarHeightMM)), thumbnailBarHeightMM);
    }

    private static float parseFloatThemeConstant(String value, float defaultValue) {
        if (value == null || value.length() == 0) {
            return defaultValue;
        }
        try {
            return Float.parseFloat(value);
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    /// Initializes the component with an image
    ///
    /// #### Parameters
    ///
    /// - `i`: image to show
    public ImageViewer(Image i) {
        this();
        setImage(i);
    }

    /// {@inheritDoc}
    @Override
    protected void resetFocusable() {
        setFocusable(true);
    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyNames() {
        return new String[]{"eagerLock", "image", "imageList", "swipePlaceholder", "navigationArrowsVisible", "thumbnailsVisible"};
    }

    /// {@inheritDoc}
    @Override
    protected boolean shouldBlockSideSwipe() {
        return true;
    }

    /// {@inheritDoc}
    @Override
    public Class[] getPropertyTypes() {
        return new Class[]{Boolean.class, Image.class,
                com.codename1.impl.CodenameOneImplementation.getImageArrayClass(), Image.class, Boolean.class, Boolean.class};
    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyTypeNames() {
        return new String[]{"Boolean", "Image", "Image[]", "Image", "Boolean", "Boolean"};
    }

    /// {@inheritDoc}
    @Override
    public Object getPropertyValue(String name) {
        if ("eagerLock".equals(name)) {
            if (isEagerLock()) {
                return Boolean.TRUE;
            }
            return Boolean.FALSE;
        }
        if ("image".equals(name)) {
            return getImage();
        }
        if ("imageList".equals(name)) {
            if (getImageList() == null) {
                return null;
            }
            Image[] a = new Image[getImageList().getSize()];
            int alen = a.length;
            for (int iter = 0; iter < alen; iter++) {
                a[iter] = getImageList().getItemAt(iter);
            }
            return a;
        }
        if ("swipePlaceholder".equals(name)) {
            return getSwipePlaceholder();
        }
        if ("navigationArrowsVisible".equals(name)) {
            return isNavigationArrowsVisible() ? Boolean.TRUE : Boolean.FALSE;
        }
        if ("thumbnailsVisible".equals(name)) {
            return isThumbnailsVisible() ? Boolean.TRUE : Boolean.FALSE;
        }
        return null;
    }

    /// {@inheritDoc}
    @Override
    public String setPropertyValue(String name, Object value) {
        if ("eagerLock".equals(name)) {
            setEagerLock(value != null && ((Boolean) value).booleanValue());
            return null;
        }
        if ("image".equals(name)) {
            setImage((Image) value);
            return null;
        }
        if ("imageList".equals(name)) {
            if (value == null) {
                setImageList(null);
            } else {
                setImageList(new DefaultListModel<Image>((Image[]) value));
            }
            return null;
        }
        if ("swipePlaceholder".equals(name)) {
            setSwipePlaceholder((Image) value);
            return null;
        }
        if ("navigationArrowsVisible".equals(name)) {
            setNavigationArrowsVisible(value != null && ((Boolean) value).booleanValue());
            return null;
        }
        if ("thumbnailsVisible".equals(name)) {
            setThumbnailsVisible(value != null && ((Boolean) value).booleanValue());
            return null;
        }
        return super.setPropertyValue(name, value);
    }

    /// {@inheritDoc}
    @Override
    public void initComponent() {
        super.initComponent();
        if (image == null) {
            // gui builder?
            image = ImageFactory.createImage(this, 50, 50, 0);
        } else {
            image.lock();
        }
        if (image.isAnimation()) {
            registerForAnimation();
        }
        eagerLock();
    }

    private void eagerLock() {
        if (eagerLock && swipeableImages != null && swipeableImages.getSize() > 1) {
            Image left = getImageLeft();
            if (swipePlaceholder != null) { // PMD Fix: CollapsibleIfStatements consolidate placeholder check
                left.asyncLock(swipePlaceholder);
            } else {
                left.lock();
            }
            if (swipeableImages.getSize() > 2) {
                Image right = getImageRight();
                if (swipePlaceholder != null) { // PMD Fix: CollapsibleIfStatements consolidate placeholder check
                    right.asyncLock(swipePlaceholder);
                } else {
                    right.lock();
                }
            }
        }
    }

    private void eagerUnlock() {
        if (eagerLock && swipeableImages != null && swipeableImages.getSize() > 1) {
            getImageLeft().unlock();
            getImageRight().unlock();
        }
    }

    /// Returns the x position of the image viewport which can be useful when it is being panned by the user
    ///
    /// #### Returns
    ///
    /// x position within the image for the top left corner
    public int getImageX() {
        return imageX;
    }

    /// Returns the y position of the image viewport which can be useful when it is being panned by the user
    ///
    /// #### Returns
    ///
    /// y position within the image for the top left corner
    public int getImageY() {
        return imageY;
    }

    /// {@inheritDoc}
    @Override
    public void deinitialize() {
        super.deinitialize();
        image.unlock();
        eagerUnlock();
    }

    /// {@inheritDoc}
    @Override
    public void keyReleased(int key) {
        if (swipeableImages != null) {
            int gk = Display.getInstance().getGameAction(key);
            if ((gk == Display.GAME_LEFT || gk == Display.GAME_UP) && (cycleLeft || swipeableImages.getSelectedIndex() > getImageLeftPos())) {
                new AnimatePanX(-1, getImageLeft(), getImageLeftPos());
                return;
            }
            if (gk == Display.GAME_RIGHT && (cycleRight || swipeableImages.getSelectedIndex() < getImageRightPos())) {
                new AnimatePanX(2, getImageRight(), getImageRightPos());
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerPressed(int x, int y) {
        if (crop != null) {
            // Component's own handling first, so press listeners still fire in crop mode.
            super.pointerPressed(x, y);
            crop.pointerPressed(x, y);
            return;
        }
        pressX = x;
        pressY = y;
        pointerPressedAction = getPointerActionAt(x, y);
        pointerPressedThumbnailIndex = getThumbnailIndexAt(x, y);
        currentZoom = zoom;
        delegatingDragToParent = false;
        // Resolved through the top level so this works inside a Window, where
        // getComponentForm() is null and this line threw.
        TopLevelContainer viewerTop = getTopLevelContainer();
        if (viewerTop != null) {
            viewerTop.addComponentAwaitingRelease(this);
        }
    }

    private Container findScrollableYAncestor() {
        Container p = getParent();
        while (p != null) {
            if (p.isScrollableY()) {
                return p;
            }
            p = p.getParent();
        }
        return null;
    }

    @Override
    protected void dragFinished(int x, int y) {
        super.dragFinished(x, y);
    }

    private Image getImageRight() {
        return swipeableImages.getItemAt(getImageRightPos());
    }

    private int getImageRightPos() {
        return (swipeableImages.getSelectedIndex() + 1) % swipeableImages.getSize();
    }

    private int getImageLeftPos() {
        int pos = swipeableImages.getSelectedIndex() - 1;
        if (pos < 0) {
            return swipeableImages.getSize() - 1;
        }
        return pos;
    }

    private Image getImageLeft() {
        return swipeableImages.getItemAt(getImageLeftPos());
    }

    /// {@inheritDoc}
    @Override
    public void pointerReleased(int x, int y) {
        if (crop != null) {
            super.pointerReleased(x, y);
            crop.pointerReleased(x, y);
            return;
        }
        if (delegatingDragToParent) {
            Container p = findScrollableYAncestor();
            delegatingDragToParent = false;
            if (p != null) {
                p.pointerReleased(x, y);
            }
            pointerPressedAction = ACTION_NONE;
            return;
        }
        super.pointerReleased(x, y);
        isPinchZooming = false;
        int releaseAction = getPointerActionAt(x, y);
        if (pointerPressedAction != ACTION_NONE && pointerPressedAction == releaseAction) {
            if (pointerPressedAction == ACTION_LEFT) {
                navigateToLeft();
                pointerPressedAction = ACTION_NONE;
                return;
            }
            if (pointerPressedAction == ACTION_RIGHT) {
                navigateToRight();
                pointerPressedAction = ACTION_NONE;
                return;
            }
            if (pointerPressedAction == ACTION_THUMBNAIL) {
                int thumbnailIndex = getThumbnailIndexAt(x, y);
                if (thumbnailIndex == pointerPressedThumbnailIndex) {
                    navigateTo(thumbnailIndex);
                }
                pointerPressedAction = ACTION_NONE;
                return;
            }
        }
        pointerPressedAction = ACTION_NONE;
        if (panPositionX > 1) {
            if (panPositionX >= 1 + swipeThreshold && (cycleRight || swipeableImages.getSelectedIndex() < getImageRightPos())) {
                new AnimatePanX(2, getImageRight(), getImageRightPos());
            } else {
                // animate back
                new AnimatePanX(1, null, 0);
            }
            return;
        }
        if (panPositionX < 0) {
            if (panPositionX <= swipeThreshold * -1 && (cycleLeft || swipeableImages.getSelectedIndex() > getImageLeftPos())) {
                new AnimatePanX(-1, getImageLeft(), getImageLeftPos());
            } else {
                // animate back
                new AnimatePanX(0, null, 0);
            }
        }
    }

    @Override
    protected void pinchReleased(int x, int y) {
        if (crop != null) {
            crop.pinchReleased(x, y);
            return;
        }
        pressX = x;
        pressY = y;
        currentZoom = zoom;
        isPinchZooming = false;
    }

    /// {@inheritDoc}
    ///
    /// A wheel pans a zoomed image, which is what a wheel over a picture means on a
    /// desktop, and leaves an unzoomed one alone so the page it sits on scrolls instead.
    /// Zoom is the wheel with a modifier, which the ports already deliver as a magnify
    /// gesture -- see `#pinch(float)`.
    @Override
    protected boolean mouseWheel(com.codename1.ui.events.WheelEvent ev) {
        if (getZoom() <= 1 || getWidth() <= 0 || getHeight() <= 0) {
            return false;
        }
        // Per axis, because zoom is not the same question as overflow: a wide image at a
        // small zoom can be taller than nothing and wider than the viewer, and moving the
        // axis that already fits shifts a fully visible image instead of letting the page
        // it sits on scroll. These are the same measurements paint() constrains against.
        boolean pansX = imageDrawWidth > getInnerWidth();
        boolean pansY = imageDrawHeight > getInnerHeight();
        if (!pansX && !pansY) {
            return false;
        }
        // Whose gesture is it? A trackpad swipe is never purely one axis, so an image that
        // overflows sideways only would pan on the sideways jitter of a downward swipe and
        // claim the whole event -- and the page under it would stop scrolling now and then
        // for no reason the reader can see. The larger delta decides, which is how the drag
        // above decides whether to keep the gesture or hand it to the scrollable ancestor.
        //
        // The whole event goes or stays: splitting it would mean handling one axis here and
        // passing the other on, and the event carries no notion of a delta already spent.
        boolean verticalGesture = Math.abs(ev.getDeltaY()) >= Math.abs(ev.getDeltaX());
        if (verticalGesture ? !pansY : !pansX) {
            return false;
        }
        float wasPanX = panPositionX;
        float wasPanY = panPositionY;
        int wasX = constrainedImageX();
        int wasY = constrainedImageY();
        // Divided by the viewer, not by the zoomed image, which is what the drag path does
        // with the zoom cancelled out of it:
        //
        //     distanceX = (pressX - x) / getZoom(); distanceX /= getWidth();
        //     panPositionX += distanceX * getZoom();      // == (pressX - x) / getWidth()
        //
        // So a gesture across the viewer travels the whole image whatever the zoom, and the
        // painted distance per pixel of gesture grows with it. Reviewed as a bug -- pan
        // should be normalised by the zoomed draw size so a notch moves a fixed number of
        // painted pixels -- but that is this component's pan model, not an oversight in the
        // wheel: changing it here alone would make the wheel and the finger disagree, and
        // changing both would alter dragging on every touch device for everyone.
        if (pansX) {
            panPositionX = PinchZoom.clamp(panPositionX - ((float) ev.getDeltaX()) / ((float) getWidth()), 0f, 1f);
        }
        if (pansY) {
            panPositionY = PinchZoom.clamp(panPositionY - ((float) ev.getDeltaY()) / ((float) getHeight()), 0f, 1f);
        }
        updatePositions();
        // Judged on where the image is DRAWN, not on the pan position. The two are not the
        // same range: an image a little larger than the viewer reaches its painted edge
        // while the logical position still has most of its travel left, and counting that
        // as movement swallows every further notch without anything moving -- the page it
        // sits on could not scroll while the pointer stayed over a picture that had stopped.
        // On the axis that owns the gesture, and only that one. A zoomed image that
        // overflows both ways can be against its top or bottom edge while sideways jitter
        // still nudges it, and counting that as movement means a downward swipe at the
        // edge of the picture stays here instead of scrolling the page under it.
        boolean moved = verticalGesture ? constrainedImageY() != wasY : constrainedImageX() != wasX;
        if (!moved) {
            // Put the logical position back too, or the pan drifts into the range that
            // paints nothing and the next wheel the other way has to travel through it.
            panPositionX = wasPanX; // NOPMD RestoreOutsideFinally - undoes a pan that moved nothing
            panPositionY = wasPanY; // NOPMD RestoreOutsideFinally - undoes a pan that moved nothing
            updatePositions();
            return false;
        }
        repaint();
        return true;
    }

    /// {@inheritDoc}
    @Override
    public void pointerDragged(int x, int y) {
        if (crop != null) {
            crop.pointerDragged(x, y);
            return;
        }
        if (pointerPressedAction != ACTION_NONE) {
            return;
        }
        if (delegatingDragToParent) {
            Container p = findScrollableYAncestor();
            if (p != null) {
                p.pointerDragged(x, y);
            }
            return;
        }
        int dxAbs = Math.abs(x - pressX);
        int dyAbs = Math.abs(y - pressY);
        if (getZoom() <= 1 && dyAbs > dxAbs) {
            Container p = findScrollableYAncestor();
            if (p != null) {
                delegatingDragToParent = true;
                p.pointerPressed(pressX, pressY);
                p.pointerDragged(x, y);
                return;
            }
        }
        // could be a pan
        float distanceX = ((float) pressX - x) / getZoom();
        float distanceY = ((float) pressY - y) / getZoom();

        // convert to a number between 0 - 1
        distanceX /= ((float) getWidth());
        distanceY /= ((float) getHeight());

        // panning or swiping
        if (getZoom() > 1) {
            if (swipeableImages != null && swipeableImages.getSize() > 1) {
                // this has the potential of being a pan operation...
                if (panPositionX < 0 || panPositionX == 0 && distanceX < 0) {
                    panPositionX = ((float) pressX - x) / ((float) getWidth());
                    repaint();
                    return;
                } else {
                    if (panPositionX > 1 || panPositionX == 1 && distanceX > 0) {
                        panPositionX = 1 + ((float) pressX - x) / ((float) getWidth());
                        repaint();
                        return;
                    }
                }
            }
            pressX = x;
            pressY = y;
            panPositionX = panPositionX + distanceX * getZoom();
            panPositionX = Math.min(1, Math.max(0, panPositionX));
            panPositionY = Math.min(1, Math.max(0, panPositionY + distanceY * getZoom()));

            updatePositions();
            repaint();
        } else {
            if (swipeableImages != null && swipeableImages.getSize() > 1) {
                panPositionX = distanceX;

                // this has the potential of being a pan operation...
                if (panPositionX < 0) {
                    repaint();
                } else {
                    if (panPositionX > 0) {
                        panPositionX += 1;
                        repaint();
                    }
                }
            }
        }
    }

    /// {@inheritDoc}
    @Override
    protected void laidOut() {
        super.laidOut();
        updatePositions();
    }

    /// {@inheritDoc}
    @Override
    protected boolean pinch(float scale) {
        if (crop != null) {
            return crop.pinch(scale);
        }
        isPinchZooming = true;
        zoom = PinchZoom.clamp(currentZoom * scale, MIN_ZOOM, MAX_ZOOM);
        updatePositions();
        repaint();
        return true;
    }

    private void imageAspectCalc(Image img) {
        if (img == null) {
            return;
        }
        int iW = img.getWidth();
        int iH = img.getHeight();
        Style s = getStyle();
        int width = getWidth() - s.getHorizontalPadding();
        int height = getHeight() - s.getVerticalPadding();
        float r2;
        if (imageInitialPosition == IMAGE_FIT) {
            r2 = Math.min(((float) width) / ((float) iW), ((float) height) / ((float) iH));
        } else {
            r2 = Math.max(((float) width) / ((float) iW), ((float) height) / ((float) iH));
        }

        // calculate the image position to fit
        prefW = (int) (((float) iW) * r2);
        prefH = (int) (((float) iH) * r2);
        prefX = s.getPaddingLeftNoRTL() + (width - prefW) / 2;
        prefY = s.getPaddingTop() + (height - prefH) / 2;
    }

    /// Where the image is actually drawn horizontally, which is not where panPositionX
    /// says it is: the pan position spans the whole image while the drawing is clamped to
    /// the part of it that can leave the viewport. An image barely larger than the viewer
    /// reaches its painted edge within a fraction of the logical range.
    private int constrainedImageX() {
        if (imageDrawWidth > getInnerWidth()) {
            return Math.max(Math.min(0, imageX), -imageDrawWidth + getInnerWidth());
        }
        return imageX;
    }

    private int constrainedImageY() {
        if (imageDrawHeight > getInnerHeight()) {
            return Math.max(Math.min(0, imageY), -imageDrawHeight + getInnerHeight());
        }
        return imageY;
    }

    private void updatePositions() {
        if (zoom == 1) {
            imageAspectCalc(image);
            imageDrawWidth = prefW;
            imageDrawHeight = prefH;
            imageX = prefX;
            imageY = prefY;

            // Apply the same constraints used in paint() method to ensure cropBox matches what's actually visible
            int constrainedImageX = imageX;
            int constrainedImageY = imageY;

            if (imageDrawWidth > getInnerWidth()) {
                constrainedImageX = Math.max(
                        Math.min(0, imageX),
                        -imageDrawWidth + getInnerWidth()
                );
            }

            if (imageDrawHeight > getInnerHeight()) {
                constrainedImageY = Math.max(
                        Math.min(0, imageY),
                        -imageDrawHeight + getInnerHeight()
                );
            }

            cropBox.set(-constrainedImageY / (double) imageDrawHeight, (constrainedImageX + imageDrawWidth - getWidth()) / (double) imageDrawWidth, (constrainedImageY + imageDrawHeight - getHeight()) / (double) imageDrawHeight, -constrainedImageX / (double) imageDrawWidth);
            return;
        }
        int iW = image.getWidth();
        int iH = image.getHeight();
        Style s = getStyle();
        int width = getWidth() - s.getHorizontalPadding();
        int height = getHeight() - s.getVerticalPadding();
        float r2;
        if (allowScaleDown || imageInitialPosition == IMAGE_FIT) {
            r2 = Math.min(((float) width) / ((float) iW), ((float) height) / ((float) iH));
        } else {
            r2 = Math.max(((float) width) / ((float) iW), ((float) height) / ((float) iH));
        }
        imageDrawWidth = (int) (((float) iW) * r2 * zoom);
        imageDrawHeight = (int) (((float) iH) * r2 * zoom);
        imageX = (int) (s.getPaddingLeftNoRTL() + imageDrawWidth * (0.5 - panPositionX));
        if (imageDrawWidth < getInnerWidth()) {

            imageX += (getInnerWidth() - imageDrawWidth) / 2;
        }
        imageY = (int) (s.getPaddingTop() + imageDrawHeight * (0.5 - panPositionY));
        if (imageDrawHeight < getInnerHeight()) {

            imageY += (getInnerHeight() - imageDrawHeight) / 2;
        }

        // Apply the same constraints used in paint() method to ensure cropBox matches what's actually visible
        int constrainedImageX = constrainedImageX();
        int constrainedImageY = constrainedImageY();

        cropBox.set(-constrainedImageY / (double) imageDrawHeight, (constrainedImageX + imageDrawWidth - getWidth()) / (double) imageDrawWidth, (constrainedImageY + imageDrawHeight - getHeight()) / (double) imageDrawHeight, -constrainedImageX / (double) imageDrawWidth);
    }


    /// Turns the crop mode on or off. In crop mode the viewer shows its image
    /// under a crop rectangle the user can move and resize, and
    /// `#getCroppedImage()` returns the part inside it: the profile picture and
    /// attachment cropping step.
    ///
    /// ```java
    /// ImageViewer cropper = new ImageViewer(Image.createImage(600, 400, 0xff336699));
    /// cropper.setCropMode(true);
    /// cropper.setCropAspectRatio(1f);
    /// cropper.setCropCircle(true);
    /// Image avatar = cropper.getCroppedImage();
    /// ```
    ///
    /// Drag inside the rectangle to move it and drag a corner to resize it.
    /// Drag outside it to pan the image, and pinch to zoom the image. With an
    /// aspect ratio set, a resize keeps the rectangle's proportions. With the
    /// circle overlay on, a round outline is drawn and `#getCroppedImage()`
    /// makes the corners transparent. Swiping between the images of an image
    /// list is off while cropping.
    ///
    /// #### Parameters
    ///
    /// - `cropMode`: true to crop
    public void setCropMode(boolean cropMode) {
        if (cropMode == (crop != null)) {
            return;
        }
        if (cropMode) {
            if (image == null) {
                throw new IllegalStateException("Crop mode needs an image");
            }
            crop = new CropOverlay(this, image);
            crop.setAspectRatio(cropAspectRatio);
            crop.setCircle(cropCircle);
        } else {
            crop = null;
        }
        repaint();
    }

    /// Whether the crop mode is on.
    ///
    /// #### Returns
    ///
    /// true while cropping
    public boolean isCropMode() {
        return crop != null;
    }

    /// Sets the width-to-height ratio the crop rectangle keeps; 0 (the
    /// default) lets it take any shape.
    ///
    /// #### Parameters
    ///
    /// - `aspectRatio`: the ratio, for example 1 for a square
    public void setCropAspectRatio(float aspectRatio) {
        cropAspectRatio = Math.max(0f, aspectRatio);
        if (crop != null) {
            crop.setAspectRatio(cropAspectRatio);
        }
    }

    /// The width-to-height ratio of the crop rectangle, 0 for free.
    ///
    /// #### Returns
    ///
    /// the ratio
    public float getCropAspectRatio() {
        return cropAspectRatio;
    }

    /// Draws a round outline in the crop rectangle; `#getCroppedImage()` then
    /// makes the corners outside the circle transparent.
    ///
    /// #### Parameters
    ///
    /// - `circle`: true for a round crop
    public void setCropCircle(boolean circle) {
        cropCircle = circle;
        if (crop != null) {
            crop.setCircle(circle);
        }
    }

    /// Whether the crop is round.
    ///
    /// #### Returns
    ///
    /// true for a round crop
    public boolean isCropCircle() {
        return cropCircle;
    }

    /// The crop rectangle in image pixels.
    ///
    /// #### Returns
    ///
    /// the part of the image `#getCroppedImage()` returns
    public Rectangle getCropBounds() {
        return requireCrop().getCropBounds();
    }

    /// Places the crop rectangle, in image pixels. The aspect ratio, when set,
    /// is applied about the rectangle's centre.
    ///
    /// #### Parameters
    ///
    /// - `x`: the left edge
    /// - `y`: the top edge
    /// - `w`: the width
    /// - `h`: the height
    public void setCropBounds(int x, int y, int w, int h) {
        requireCrop().setCropBounds(x, y, w, h);
    }

    /// The scale the image is drawn at in crop mode, display pixels per image
    /// pixel.
    ///
    /// #### Returns
    ///
    /// the scale
    public float getCropImageScale() {
        return requireCrop().getImageScale();
    }

    /// Zooms the image in crop mode about the centre of the crop rectangle,
    /// limited so the image keeps covering the rectangle.
    ///
    /// #### Parameters
    ///
    /// - `scale`: display pixels per image pixel
    public void setCropImageScale(float scale) {
        requireCrop().setImageScale(scale);
    }

    /// The part of the image inside the crop rectangle, at the image's own
    /// resolution; round with transparent corners when `#isCropCircle()`.
    /// Outside crop mode this is the visible pan/zoom window, as
    /// `#getCroppedImage(int)` with a black background returns it.
    ///
    /// #### Returns
    ///
    /// the cropped image, or null without an image
    public Image getCroppedImage() {
        if (crop != null) {
            return crop.getCroppedImage();
        }
        return getCroppedImage(0xff000000);
    }

    private CropOverlay requireCrop() {
        if (crop == null) {
            throw new IllegalStateException("Not in crop mode; call setCropMode(true) first");
        }
        return crop;
    }

    @Override
    public void setWidth(int width) {
        if (crop != null && width != getWidth()) {
            crop.sizeChanging();
        }
        super.setWidth(width);
    }

    @Override
    public void setHeight(int height) {
        if (crop != null && height != getHeight()) {
            crop.sizeChanging();
        }
        super.setHeight(height);
    }

    @Override
    protected boolean isStickyDrag() {
        return crop != null || super.isStickyDrag();
    }

    @Override
    public String getAccessibilityText() {
        String t = super.getAccessibilityText();
        if (crop == null || (t != null && t.length() > 0)) {
            return t;
        }
        return crop.getAccessibilityText();
    }

    /// Gets the current image cropped using the current pan and zoom state.  The cropped image
    /// dimensions will be the result of cropping the full-sized image with the current pan/zoom state.  The aspect
    /// ratio will match the aspect ratio of the ImageViewer - not the source image itself.
    ///
    /// #### Parameters
    ///
    /// - `backgroundColor`: The background color, visible for letterboxing.
    ///
    /// #### Returns
    ///
    /// The cropped image.
    ///
    public Image getCroppedImage(int backgroundColor) {
        if (image == null) {
            return null;
        }
        updatePositions();
        int width = (int) Math.round(-image.getWidth() * (cropBox.left + cropBox.right - 1));
        int height = (int) Math.round(-image.getHeight() * (cropBox.top + cropBox.bottom - 1));
        return getCroppedImage(width, height, backgroundColor);
    }

    /// Gets the current image cropped using the current pan and zoom state.
    ///
    /// #### Parameters
    ///
    /// - `width`: The width of the cropped image.  Use -1 to match aspect ratio of the ImageViewer component.  Either height or width must be positive.
    ///
    /// - `height`: The height of the cropped image. Use -1 to match aspect ratio of the ImageViewer component.  Either height or width must be positive.
    ///
    /// - `backgroundColor`: Background color to use for letterboxing.
    ///
    /// #### Returns
    ///
    /// Cropped image in specified dimensions.
    ///
    public Image getCroppedImage(int width, int height, int backgroundColor) {
        if (image == null) {
            return null;
        }
        updatePositions();
        if (width < 0) {
            width = (int) Math.round(height * getWidth() / (double) getHeight());
        }
        if (height < 0) {
            height = (int) Math.round(width * getHeight() / (double) getWidth());
        }

        Image out = ImageFactory.createImage(this, width, height, backgroundColor);
        Graphics g = out.getGraphics();
        g.setColor(backgroundColor);
        g.fillRect(0, 0, width, height);
        cropBox.paint(g, width, height);
        return out;

    }

    /// {@inheritDoc}
    @Override
    protected Dimension calcPreferredSize() {
        if (image != null) {
            return new Dimension(image.getWidth(), image.getHeight());
        }
        // The surface this viewer lives on, not the main display: inside a Window,
        // getDisplayWidth() is the main window's and an empty viewer asked for the
        // whole screen.
        TopLevelContainer top = getTopLevelContainer();
        if (top != null) {
            Container c = top.asContainer();
            if (c.getWidth() > 0 && c.getHeight() > 0) {
                return new Dimension(c.getWidth(), c.getHeight());
            }
        }
        return new Dimension(Display.getInstance().getDisplayWidth(), Display.getInstance().getDisplayHeight());
    }

    /// {@inheritDoc}
    @Override
    public boolean animate() {
        boolean result = false;
        if (image != null && image.isAnimation()) {
            result = image.animate();
            if (result) {
                updatePositions();
            }
        }
        if (zooming) {
            float v = motion.getValue();
            v /= 10000.0f;
            zoom = v;
            if (!result) {
                updatePositions();
            }
            if (motion.isFinished()) {
                zooming = false;
                if (!result) {
                    deregisterFromAnimation();
                }
            }
            repaint();
        }
        return super.animate() || result;
    }

    /// Allows the image to scale down when image initial position is set to fit
    /// this is off by default since the UX isn't great
    ///
    /// #### Returns
    ///
    /// the allowScaleDown
    public boolean isAllowScaleDown() {
        return allowScaleDown;
    }

    /// Allows the image to scale down when image initial position is set to fit
    /// this is off by default since the UX isn't great
    ///
    /// #### Parameters
    ///
    /// - `allowScaleDown`: the allowScaleDown to set
    public void setAllowScaleDown(boolean allowScaleDown) {
        this.allowScaleDown = allowScaleDown;
    }

    /// {@inheritDoc}
    @Override
    public void paint(Graphics g) {
        if (crop != null) {
            crop.paint(g);
            return;
        }
        if (panPositionX < 0) {
            Style s = getStyle();
            int width = getWidth() - s.getHorizontalPadding();
            float ratio = ((float) width) * (panPositionX * -1);
            if (isPinchZooming) {
                g.setRenderingHints(Graphics.RENDERING_HINT_FAST);
            }
            g.drawImage(image, ((int) ratio) + getX() + imageX, getY() + imageY, imageDrawWidth, imageDrawHeight);
            g.setRenderingHints(0);
            if (cycleLeft || swipeableImages.getSelectedIndex() > getImageLeftPos()) {
                Image left = getImageLeft();
                if (swipePlaceholder != null) {
                    left.asyncLock(swipePlaceholder);
                } else {
                    left.lock();
                }
                ratio = ratio - width;
                imageAspectCalc(left);
                if (isPinchZooming) {
                    g.setRenderingHints(Graphics.RENDERING_HINT_FAST);
                }
                g.drawImage(left, ((int) ratio) + getX() + prefX, getY() + prefY, prefW, prefH);
                g.setRenderingHints(0);
            }
            drawNavigationChrome(g);
            return;
        }
        if (panPositionX > 1) {
            Style s = getStyle();
            int width = getWidth() - s.getHorizontalPadding();
            float ratio = ((float) width) * (1 - panPositionX);
            if (isPinchZooming) {
                g.setRenderingHints(Graphics.RENDERING_HINT_FAST);
            }
            g.drawImage(image, ((int) ratio) + getX() + imageX, getY() + imageY, imageDrawWidth, imageDrawHeight);
            g.setRenderingHints(0);
            if (cycleRight || swipeableImages.getSelectedIndex() < getImageRightPos()) {
                Image right = getImageRight();
                if (swipePlaceholder != null) {
                    right.asyncLock(swipePlaceholder);
                } else {
                    right.lock();
                }
                ratio = ratio + width;
                imageAspectCalc(right);
                if (isPinchZooming) {
                    g.setRenderingHints(Graphics.RENDERING_HINT_FAST);
                }
                g.drawImage(right, ((int) ratio) + getX() + prefX, getY() + prefY, prefW, prefH);
                g.setRenderingHints(0);
            }
            drawNavigationChrome(g);
            return;
        }
        // can happen in the GUI builder
        if (image != null) {
            if (isPinchZooming) {
                g.setRenderingHints(Graphics.RENDERING_HINT_FAST);
            }

            g.drawImage(image,
                    (imageDrawWidth <= getInnerWidth()) ? getX() + imageX : Math.max(
                            Math.min( //
                                    getX(),
                                    getX() + imageX
                            ),
                            getX() - imageDrawWidth + getInnerWidth()),
                    (imageDrawHeight <= getInnerHeight()) ? getY() + imageY : Math.max(
                            Math.min(
                                    getY(), getY() + imageY
                            ), getY() - imageDrawHeight + getInnerHeight()
                    ),
                    imageDrawWidth, imageDrawHeight);


            g.setRenderingHints(0);
        }
        drawNavigationChrome(g);
    }

    private static final int ACTION_NONE = 0;
    private static final int ACTION_LEFT = 1;
    private static final int ACTION_RIGHT = 2;
    private static final int ACTION_THUMBNAIL = 3;

    private boolean canNavigate() {
        return swipeableImages != null && swipeableImages.getSize() > 1;
    }

    private void navigateToLeft() {
        if (!canNavigate()) {
            return;
        }
        if (cycleLeft || swipeableImages.getSelectedIndex() > getImageLeftPos()) {
            new AnimatePanX(-1, getImageLeft(), getImageLeftPos());
        }
    }

    private void navigateToRight() {
        if (!canNavigate()) {
            return;
        }
        if (cycleRight || swipeableImages.getSelectedIndex() < getImageRightPos()) {
            new AnimatePanX(2, getImageRight(), getImageRightPos());
        }
    }

    private void navigateTo(int index) {
        if (!canNavigate() || index < 0 || index >= swipeableImages.getSize()) {
            return;
        }
        if (index != swipeableImages.getSelectedIndex()) {
            swipeableImages.setSelectedIndex(index);
        }
    }

    private int getPointerActionAt(int x, int y) {
        if (!canNavigate()) {
            return ACTION_NONE;
        }
        if (thumbnailsVisible && getThumbnailIndexAt(x, y) > -1) {
            return ACTION_THUMBNAIL;
        }
        if (navigationArrowsVisible) {
            int leftBound = getX() + Math.max(24, getWidth() / 8);
            int rightBound = getX() + getWidth() - Math.max(24, getWidth() / 8);
            if (x <= leftBound) {
                return ACTION_LEFT;
            }
            if (x >= rightBound) {
                return ACTION_RIGHT;
            }
        }
        return ACTION_NONE;
    }

    private int getThumbnailIndexAt(int x, int y) {
        if (!thumbnailsVisible || !canNavigate()) {
            return -1;
        }
        int barHeight = Math.max(24, Display.getInstance().convertToPixels(thumbnailBarHeightMM));
        int barTop = getY() + getHeight() - barHeight;
        if (y < barTop || y > getY() + getHeight()) {
            return -1;
        }
        int size = swipeableImages.getSize();
        int availableWidth = getWidth() - 8;
        int perThumbWidth = Math.max(14, availableWidth / size);
        int startX = getX() + (getWidth() - (perThumbWidth * size)) / 2;
        if (x < startX || x > startX + perThumbWidth * size) {
            return -1;
        }
        int index = (x - startX) / perThumbWidth;
        if (index < 0 || index >= size) {
            return -1;
        }
        return index;
    }

    private void drawNavigationChrome(Graphics g) {
        if (!canNavigate()) {
            return;
        }
        if (navigationArrowsVisible) {
            drawArrow(g, true);
            drawArrow(g, false);
        }
        if (thumbnailsVisible) {
            drawThumbnails(g);
        }
    }

    private void drawArrow(Graphics g, boolean left) {
        int diameter = 28;
        int radius = diameter / 2;
        int centerX = left ? getX() + 16 : getX() + getWidth() - 16;
        int centerY = getY() + getHeight() / 2;
        g.setColor(0x66000000);
        g.fillArc(centerX - radius, centerY - radius, diameter, diameter, 0, 360);
        g.setColor(0xffffff);
        char icon = left ? FontImage.MATERIAL_CHEVRON_LEFT : FontImage.MATERIAL_CHEVRON_RIGHT;
        String iconText = String.valueOf(icon);
        Font oldFont = g.getFont();
        g.setFont(FontImage.getMaterialDesignFont());
        Font iconFont = g.getFont();
        int iconX = centerX - iconFont.stringWidth(iconText) / 2;
        int iconY = centerY - iconFont.getHeight() / 2;
        g.drawString(iconText, iconX, iconY);
        g.setFont(oldFont);
    }

    private void drawThumbnails(Graphics g) {
        int size = swipeableImages.getSize();
        int barHeight = Math.max(24, Display.getInstance().convertToPixels(thumbnailBarHeightMM));
        int y = getY() + getHeight() - barHeight;
        g.setColor(0x66000000);
        g.fillRect(getX(), y, getWidth(), barHeight);
        int availableWidth = getWidth() - 8;
        int perThumbWidth = Math.max(14, availableWidth / size);
        int thumbMargin = 2;
        int startX = getX() + (getWidth() - (perThumbWidth * size)) / 2;
        int thumbHeight = barHeight - 6;
        for (int i = 0; i < size; i++) {
            int tx = startX + i * perThumbWidth;
            Image thumb = swipeableImages.getItemAt(i);
            g.drawImage(thumb, tx + thumbMargin, y + 3, perThumbWidth - thumbMargin * 2, thumbHeight);
            g.setColor(i == swipeableImages.getSelectedIndex() ? 0xffffff : 0x99ffffff);
            g.drawRect(tx + thumbMargin, y + 3, perThumbWidth - thumbMargin * 2, thumbHeight);
        }
    }

    /// {@inheritDoc}
    @Override
    protected void paintBackground(Graphics g) {
        // disable background painting for performance when zooming
        if (imageDrawWidth < getWidth() || imageDrawHeight < getHeight()) {
            super.paintBackground(g);
        }
    }

    /// Returns the currently showing image
    ///
    /// #### Returns
    ///
    /// the image
    public Image getImage() {
        return image;
    }

    /// Sets the currently showing image
    ///
    /// #### Parameters
    ///
    /// - `image`: the image to set
    public final void setImage(Image image) {
        if (this.image != image) { //NOPMD CompareObjectsWithEquals
            panPositionX = 0.5f;
            panPositionY = 0.5f;
            zoom = MIN_ZOOM;
            this.image = image;
            if (crop != null) {
                crop.setImage(image);
            }
            updatePositions();
            repaint();
            if (image.isAnimation()) {
                // The top level, matching every other registration here: inside a
                // Window getComponentForm() is null, so swapping in an animated image
                // silently stopped animating it.
                TopLevelContainer swapTop = getTopLevelContainer();
                if (swapTop != null) {
                    swapTop.registerAnimated(this);
                }
            }
        }
    }

    /// Sets the current image without any changes to the panning/scaling
    ///
    /// #### Parameters
    ///
    /// - `image`: new image instance
    public void setImageNoReposition(Image image) {
        this.image = image;
        if (crop != null) {
            crop.setImage(image);
        }
        repaint();
    }

    /// Returns the list model containing the images in the we can swipe through
    ///
    /// #### Returns
    ///
    /// the list model
    public ListModel<Image> getImageList() {
        return swipeableImages;
    }

    /// By providing this optional list of images you can allows swiping between multiple images
    ///
    /// #### Parameters
    ///
    /// - `model`: a list of images
    public void setImageList(ListModel<Image> model) {
        if (model == null || model.getSize() == 0) {
            return;
        }
        if (image == null) {
            image = model.getItemAt(0);
        }
        if (swipeableImages != null) {
            swipeableImages.removeDataChangedListener(listListener);
            swipeableImages.removeSelectionListener((SelectionListener) listListener);
            model.addDataChangedListener(listListener);
            model.addSelectionListener((SelectionListener) listListener);
        } else {
            class Listener implements SelectionListener, DataChangedListener {
                @Override
                public void selectionChanged(int oldSelected, int newSelected) {
                    if (selectLock) {
                        return;
                    }
                    if (swipeableImages.getSize() > 0 && newSelected > -1 && newSelected < swipeableImages.getSize()) {
                        setImage(swipeableImages.getItemAt(newSelected));
                    }
                }

                @Override
                public void dataChanged(int type, int index) {
                    if (swipeableImages.getSize() > 0 && swipeableImages.getSelectedIndex() > -1 && swipeableImages.getSelectedIndex() < swipeableImages.getSize()) {
                        setImage(swipeableImages.getItemAt(swipeableImages.getSelectedIndex()));
                    }
                }
            }
            listListener = new Listener();
            model.addDataChangedListener(listListener);
            model.addSelectionListener((SelectionListener) listListener);
        }
        this.swipeableImages = model;
    }

    /// Indicates if the zoom should bee animated. It's true by default
    ///
    /// #### Parameters
    ///
    /// - `animateZoom`: true if zoom is animated
    public void setAnimateZoom(boolean animateZoom) {
        this.animateZoom = animateZoom;
    }

    /// Indicates if the zoom should bee animated. It's true by default
    ///
    /// #### Returns
    ///
    /// true if zoom is animated
    public boolean isAnimatedZoom() {
        return animateZoom;
    }

    /// Indicates if side navigation arrows should be painted for moving between images.
    ///
    /// #### Returns
    ///
    /// `true` if side navigation arrows are visible.
    public boolean isNavigationArrowsVisible() {
        return navigationArrowsVisible;
    }

    /// Enables side navigation arrows (material font icons) for moving between images.
    ///
    /// #### Parameters
    ///
    /// - `navigationArrowsVisible`: `true` to show side navigation arrows.
    public void setNavigationArrowsVisible(boolean navigationArrowsVisible) {
        this.navigationArrowsVisible = navigationArrowsVisible;
        repaint();
    }

    /// Indicates if thumbnails should be painted in a strip at the bottom for direct image selection.
    ///
    /// #### Returns
    ///
    /// `true` if the thumbnail strip is visible.
    public boolean isThumbnailsVisible() {
        return thumbnailsVisible;
    }

    /// Enables a bottom thumbnail strip for direct image selection.
    ///
    /// #### Parameters
    ///
    /// - `thumbnailsVisible`: `true` to show thumbnails.
    public void setThumbnailsVisible(boolean thumbnailsVisible) {
        this.thumbnailsVisible = thumbnailsVisible;
        repaint();
    }

    /// Gets the thumbnail strip height in millimeters.
    ///
    /// #### Returns
    ///
    /// Height of the thumbnail strip in millimeters.
    public float getThumbnailBarHeight() {
        return thumbnailBarHeightMM;
    }

    /// Sets the thumbnail strip height in millimeters.
    ///
    /// #### Parameters
    ///
    /// - `thumbnailBarHeight`: Height of the thumbnail strip in millimeters.
    public void setThumbnailBarHeight(float thumbnailBarHeight) {
        this.thumbnailBarHeightMM = Math.max(1f, thumbnailBarHeight);
        repaint();
    }

    /// Manipulate the zoom level of the application
    ///
    /// #### Returns
    ///
    /// the zoom
    public float getZoom() {
        return zoom;
    }

    /// Manipulate the zoom level of the application
    ///
    /// #### Parameters
    ///
    /// - `zoom`: the zoom to set
    public void setZoom(float zoom) {
        if (animateZoom) {
            zooming = true;
            float initZoom = this.zoom;
            motion = Motion.createEaseInOutMotion((int) (initZoom * 10000), (int) (zoom * 10000), 200);
            motion.start();
            registerForAnimation();
        } else {
            this.zoom = zoom;
            updatePositions();
            repaint();
        }
    }

    /// Manipulate the zoom level of the application
    ///
    /// #### Parameters
    ///
    /// - `zoom`: the zoom to set
    ///
    /// - `panPositionX`: A float value between 0 and 1 to set the image x position
    ///
    /// - `panPositionY`: A float value between 0 and 1 to set the image y position
    public void setZoom(float zoom, float panPositionX, float panPositionY) {
        if (panPositionX > 1) {
            panPositionX = 1;
        }
        if (panPositionX < 0) {
            panPositionX = 0;
        }
        if (panPositionY > 1) {
            panPositionY = 1;
        }
        if (panPositionY < 0) {
            panPositionY = 0;
        }
        this.panPositionX = panPositionX;
        this.panPositionY = panPositionY;
        if (animateZoom) {
            zooming = true;
            float initZoom = this.zoom;
            motion = Motion.createEaseInOutMotion((int) (initZoom * 10000), (int) (zoom * 10000), 200);
            motion.start();
            registerForAnimation();
        } else {
            this.zoom = zoom;
            updatePositions();
            repaint();
        }
    }

    /// This image is shown briefly during swiping while the full size image is loaded
    ///
    /// #### Returns
    ///
    /// the swipePlaceholder
    public Image getSwipePlaceholder() {
        return swipePlaceholder;
    }

    /// This image is shown briefly during swiping while the full size image is loaded
    ///
    /// #### Parameters
    ///
    /// - `swipePlaceholder`: the swipePlaceholder to set
    public void setSwipePlaceholder(Image swipePlaceholder) {
        this.swipePlaceholder = swipePlaceholder;
    }

    /// Eager locking effectively locks the right/left images as well as the main image, as a result
    /// more heap is taken
    ///
    /// #### Returns
    ///
    /// the eagerLock
    public boolean isEagerLock() {
        return eagerLock;
    }

    /// Eager locking effectively locks the right/left images as well as the main image, as a result
    /// more heap is taken
    ///
    /// #### Parameters
    ///
    /// - `eagerLock`: the eagerLock to set
    public void setEagerLock(boolean eagerLock) {
        this.eagerLock = eagerLock;
    }

    /// By default the ImageViewer cycles from the beginning to the end of the list
    /// when going to the left, setting this to false prevents this behaviour
    ///
    /// #### Returns
    ///
    /// true if it should cycle left from beginning
    public boolean isCycleLeft() {
        return cycleLeft;
    }

    /// By default the ImageViewer cycles from the beginning to the end of the list
    /// when going to the left, setting this to false prevents this behaviour
    ///
    /// #### Parameters
    ///
    /// - `cycleLeft`: the cycle left to set
    public void setCycleLeft(boolean cycleLeft) {
        this.cycleLeft = cycleLeft;
    }

    /// By default the ImageViewer cycles from the end to the beginning of the list
    /// when going to the right, setting this to false prevents this behaviour
    ///
    /// #### Returns
    ///
    /// true if it should cycle right from the end
    public boolean isCycleRight() {
        return cycleRight;
    }

    /// By default the ImageViewer cycles from the end to the beginning of the list
    /// when going to the right, setting this to false prevents this behaviour
    ///
    /// #### Parameters
    ///
    /// - `cycleRight`: the cycle right to set
    public void setCycleRight(boolean cycleRight) {
        this.cycleRight = cycleRight;
    }

    /// The swipe threshold is a number between 0 and 1 that indicates the threshold
    /// after which the swiped image moves to the next image. Below that number the image
    /// will bounce back
    ///
    /// #### Returns
    ///
    /// the threshold
    public float getSwipeThreshold() {
        return swipeThreshold;
    }

    /// The swipe threshold is a number between 0 and 1 that indicates the threshold
    /// after which the swiped image moves to the next image. Below that number the image
    /// will bounce back
    ///
    /// #### Parameters
    ///
    /// - `swipeThreshold`: the swipeThreshold to set
    public void setSwipeThreshold(float swipeThreshold) {
        this.swipeThreshold = swipeThreshold;
    }

    /// Sets the viewer initial image position to fill or to fit.
    ///
    /// #### Parameters
    ///
    /// - `imageInitialPosition`: values can be IMAGE_FILL or IMAGE_FIT
    public void setImageInitialPosition(int imageInitialPosition) {
        this.imageInitialPosition = imageInitialPosition;
    }

    private class CropBox {
        /// The top, left, right, bottom crop positions expressed as
        /// ratios of corresponding axis length.  E.g. top/bottom are
        /// ratio of crop position to the height.  Left/right are ratio of crop
        /// position to width.  Positive values move inward toward image center
        /// Negative values move box out.
        private double top;
        private double left;
        private double right;
        private double bottom;

        CropBox() {

        }

        CropBox(double top, double right, double bottom, double left) {
            this.top = top;
            this.left = left;
            this.right = right;
            this.bottom = bottom;
        }

        void set(double top, double right, double bottom, double left) {
            this.top = top;
            this.left = left;
            this.right = right;
            this.bottom = bottom;
        }

        @Override
        public String toString() {
            return "CropBox{" + top + ", " + right + ", " + bottom + ", " + left + "}";
        }

        /// Given a cropped image width, this returns the source image width necessary
        /// to produce the cropped image.
        ///
        /// #### Parameters
        ///
        /// - `croppedWidth`
        private int imageWidthForCroppedWidth(int croppedWidth) {
            return (int) Math.round(-croppedWidth / (left + right - 1));
        }

        /// Given a cropped image height, this returns the source image height necessary to
        /// produce the cropped image.
        ///
        /// #### Parameters
        ///
        /// - `croppedHeight`
        private int imageHeightForCroppedHeight(int croppedHeight) {
            return (int) (Math.round(-croppedHeight / (top + bottom - 1)));
        }

        /// Paints the source image onto a Graphics context for a cropped image.
        ///
        /// #### Parameters
        ///
        /// - `g`: The graphics context
        ///
        /// - `imageWidth`: The cropped image width.
        ///
        /// - `imageHeight`: The cropped image height.
        private void paint(Graphics g, int imageWidth, int imageHeight) {
            int ih = imageHeightForCroppedHeight(imageHeight);
            int iw = imageWidthForCroppedWidth(imageWidth);
            g.drawImage(image, (int) Math.round(-left * iw), (int) Math.round(-top * ih), iw, ih);
        }


    }


    class AnimatePanX implements Animation {
        /// The top level this animation was registered on, so it is removed from that
        /// one rather than from wherever the viewer has since moved.
        private TopLevelContainer host;
        private final Motion motion;
        private final Image replaceImage;
        private final int updatePos;

        public AnimatePanX(float destPan, Image replaceImage, int updatePos) {
            motion = Motion.createEaseInOutMotion((int) (panPositionX * 10000), (int) (destPan * 10000), 200);
            motion.start();
            this.replaceImage = replaceImage;
            this.updatePos = updatePos;
            // This viewer's own top level, not whatever form happens to be current.
            // Display.getCurrent() only ever names a Form: in a window-only application
            // it is null and this threw, and with a main form present it registered the
            // animation against the wrong surface and later deregistered from it.
            TopLevelContainer panTop = getTopLevelContainer();
            if (panTop != null) {
                host = panTop;
                panTop.registerAnimated(this);
            }
        }

        @Override
        public boolean animate() {
            float v = motion.getValue();
            v /= 10000.0f;
            panPositionX = v;
            if (motion.isFinished()) {
                if (replaceImage != null) {
                    if (!eagerLock) {
                        getImage().unlock();
                        setImage(replaceImage);
                    } else {
                        setImage(replaceImage);
                        Image left = getImageLeft();
                        Image right = getImageRight();
                        if (left != replaceImage) { //NOPMD CompareObjectsWithEquals
                            left.unlock();
                        }
                        if (right != replaceImage) { //NOPMD CompareObjectsWithEquals
                            right.unlock();
                        }
                        selectLock = true;
                        swipeableImages.setSelectedIndex(updatePos);
                        selectLock = false;
                        replaceImage.lock();
                        eagerLock();
                    }
                    selectLock = true;
                    swipeableImages.setSelectedIndex(updatePos);
                    selectLock = false;
                    panPositionX = 0.5f;
                    panPositionY = 0.5f;
                    zoom = MIN_ZOOM;
                } else {
                    // free cached memory
                    if (swipeableImages != null && swipeableImages.getSize() > 1) {
                        getImageLeft().unlock();
                        getImageRight().unlock();
                    }
                }
                if (host != null) {
                    host.deregisterAnimated(this);
                    host = null;
                }
            }
            repaint();
            return false;
        }

        @Override
        public void paint(Graphics g) {
        }

    }


}
