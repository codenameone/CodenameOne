/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */

package com.codename1.io.services;

import com.codename1.components.FileEncodedImage;
import com.codename1.components.FileEncodedImageAsync;
import com.codename1.components.StorageImage;
import com.codename1.components.StorageImageAsync;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.NetworkEvent;
import com.codename1.io.NetworkManager;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.List;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.list.ContainerList;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.list.ListModel;
import com.codename1.ui.util.EventDispatcher;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/// Simplifies the process of implementing an image link for labels and lists by
/// binding a request to a component. On the completion of the request a Codename One
/// encoded image is created and installs itself into the given component.
/// For the case of a Label this is seamless, in case of a List renderer the model
/// or the renderer must register itself as a listener and update the data when
/// the response arrives.
///
/// #### Deprecated
///
/// @deprecated this class uses an unconventional storage mechanism and has many issues, we recommend
/// replacing it with the simpler and more powerful URLImage or Util.dowloadFileTo* calls.
///
/// #### See also
///
/// - com.codename1.ui.URLImage
///
/// - com.codename1.io.Util#downloadUrlToFile(java.lang.String, java.lang.String, boolean)
///
/// - com.codename1.io.Util#downloadUrlToStorage(java.lang.String, java.lang.String, boolean)
public class ImageDownloadService extends ConnectionRequest {

    private static boolean alwaysRevalidate;
    private static int defaultTimeout = -1;
    private static boolean fastScale = true;
    private static boolean defaultMaintainAspectRatio;
    private static EventDispatcher onErrorListeners;
    private boolean downloadToStyles;
    private Label parentLabel;
    private EncodedImage result;
    private Component targetList;
    private int targetOffset;
    private String targetKey;
    private boolean cacheImages;
    private String destinationFile;
    private Dimension toScale;
    private String cacheId;
    private boolean keep;
    private ListModel targetModel;
    private Image placeholder;
    private boolean maintainAspectRatio = defaultMaintainAspectRatio;

    /// Accepts the url to bind to the list renderer, on completion the action listener
    /// will be invoked with the image so a list can be updated with the data
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `l`: an action listener callback
    public ImageDownloadService(String url, ActionListener l) {
        init(url);
        addResponseListener(l);
        setDuplicateSupported(true);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives. This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    public ImageDownloadService(String url, Component targetList, int targetOffset, String targetKey) {
        this.targetList = targetList;
        this.targetKey = targetKey;
        this.targetOffset = targetOffset;
        init(url);
        setDuplicateSupported(true);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives. This assumes the GenericListCellRenderer style of
    /// list which relies on a Map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    public ImageDownloadService(String url, List targetList, int targetOffset, String targetKey) {
        this.targetList = targetList;
        this.targetKey = targetKey;
        this.targetOffset = targetOffset;
        init(url);
        setDuplicateSupported(true);
    }

    /// Accepts the url to bind to the label, on completion the label will be updated
    /// and revalidated with the new image.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `parentLabel`: the label to update
    public ImageDownloadService(String url, Label parentLabel) {
        init(url);
        this.parentLabel = parentLabel;
        setDuplicateSupported(true);
    }

    /// Fast scaling uses runtime draw scaling rather than the Image scaled method. This works
    /// better on smartphones but doesn't work well on feature phones
    ///
    /// #### Returns
    ///
    /// the fastScale
    public static boolean isFastScale() {
        return fastScale;
    }

    /// Fast scaling uses runtime draw scaling rather than the Image scaled method. This works
    /// better on smartphones but doesn't work well on feature phones
    ///
    /// #### Parameters
    ///
    /// - `aFastScale`: the fastScale to set
    public static void setFastScale(boolean aFastScale) {
        fastScale = aFastScale;
    }

    /// By default lists don't revalidate on every change to avoid "jumpiness" when scrolling
    ///
    /// #### Returns
    ///
    /// the alwaysRevalidate
    public static boolean isAlwaysRevalidate() {
        return alwaysRevalidate;
    }

    /// By default lists don't revalidate on every change to avoid "jumpiness" when scrolling
    ///
    /// #### Parameters
    ///
    /// - `aAlwaysRevalidate`: the alwaysRevalidate to set
    public static void setAlwaysRevalidate(boolean aAlwaysRevalidate) {
        alwaysRevalidate = aAlwaysRevalidate;
    }

    /// #### Returns
    ///
    /// the defaultMaintainAspectRatio
    public static boolean isDefaultMaintainAspectRatio() {
        return defaultMaintainAspectRatio;
    }

    /// #### Parameters
    ///
    /// - `aDefaultMaintainAspectRatio`: the defaultMaintainAspectRatio to set
    public static void setDefaultMaintainAspectRatio(boolean aDefaultMaintainAspectRatio) {
        defaultMaintainAspectRatio = aDefaultMaintainAspectRatio;
    }

    /// Indicates the default timeout to use for image download service, -1 indicates no default is set.
    ///
    /// #### Returns
    ///
    /// the defaultTimeout
    public static int getDefaultTimeout() {
        return defaultTimeout;
    }

    /// Indicates the default timeout to use for image download service, -1 indicates no default is set.
    ///
    /// #### Parameters
    ///
    /// - `aDefaultTimeout`: the defaultTimeout to set
    public static void setDefaultTimeout(int aDefaultTimeout) {
        defaultTimeout = aDefaultTimeout;
    }

    /// The length of a side in another size. A thin image is a line at least.
    private static int fitted(float side, float ratio) {
        return Math.max(1, (int) (side * ratio));
    }

    private static Image scaleImage(Image img, Dimension toScale, boolean maintainAspectRatio) {
        if (maintainAspectRatio) {
            float r2 = Math.min(((float) toScale.getWidth()) / ((float) img.getWidth()), ((float) toScale.getHeight()) / ((float) img.getHeight()));
            int awidth = fitted(img.getWidth(), r2);
            int aheight = fitted(img.getHeight(), r2);
            if (awidth == img.getWidth() && aheight == img.getHeight()) {
                return img;
            }
            img = img.scaled(awidth, aheight);
        } else {
            img = img.scaled(toScale.getWidth(), toScale.getHeight());
        }
        return img;
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `destFile`: local file to store the data into the given path
    public static void createImageToFileSystem(String url, List targetList, int targetOffset,
                                               String targetKey, String destFile, Dimension toScale) {
        createImageToFileSystem(url, targetList, targetOffset, targetKey, destFile, toScale, PRIORITY_NORMAL);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `destFile`: local file to store the data into the given path
    public static void createImageToFileSystem(String url, Component targetList, int targetOffset,
                                               String targetKey, String destFile, Dimension toScale, byte priority) {
        createImageToFileSystem(url, targetList, null, targetOffset, targetKey, destFile, toScale, priority, null, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `destFile`: local file to store the data into the given path
    public static void createImageToFileSystem(String url, Component targetList, int targetOffset,
                                               String targetKey, String destFile, Image placeholder, byte priority) {
        createImageToFileSystem(url, targetList, null, targetOffset, targetKey, destFile, null, priority, placeholder, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `model`: the list model
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `destFile`: local file to store the data into the given path
    public static void createImageToFileSystem(String url, Component targetList, ListModel model, int targetOffset,
                                               String targetKey, String destFile, Image placeholder, byte priority) {
        createImageToFileSystem(url, targetList, model, targetOffset, targetKey, destFile, null, priority, placeholder, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `destFile`: local file to store the data into the given path
    private static void createImageToFileSystem(final String url, final Component targetList, final ListModel targetModel, final int targetOffset,
                                                final String targetKey, final String destFile, final Dimension toScale, final byte priority, final Image placeholderImage,
                                                final boolean maintainAspectRatio) {
        if (Display.getInstance().isEdt()) {
            Display.getInstance().scheduleBackgroundTask(new Runnable() {

                @Override
                public void run() {
                    createImageToFileSystem(url, targetList, targetModel, targetOffset,
                            targetKey, destFile, toScale, priority, placeholderImage, maintainAspectRatio);
                }
            });
            return;
        }


        //image not found on cache go and download from the url
        ImageDownloadService i = new ImageDownloadService(url, targetList, targetOffset, targetKey);
        i.targetModel = targetModel;
        i.maintainAspectRatio = maintainAspectRatio;
        Image im = cacheImage(null, false, destFile, toScale, placeholderImage, maintainAspectRatio);
        if (im != null) {
            i.setEntryInListModel(targetOffset, im);
            targetList.repaint();

            return;
        }
        i.cacheImages = true;
        i.destinationFile = destFile;
        i.toScale = toScale;
        i.placeholder = placeholderImage;
        i.setPriority(priority);
        i.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(i);
    }

    /// Binds an error listener that will fire an instance of NetworkEvent with an error
    /// for a specific fetch operation if applicable
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener
    public static synchronized void addErrorListener(ActionListener listener) {
        if (onErrorListeners == null) {
            onErrorListeners = new EventDispatcher();
        }
        onErrorListeners.addListener(listener);
    }

    /// Unbinds an error listener that will fire an instance of NetworkEvent with an error
    /// for a specific fetch operation if applicable
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener
    public static synchronized void removeErrorListener(ActionListener listener) {
        if (onErrorListeners == null) {
            return;
        }
        onErrorListeners.removeListener(listener);
        if (!onErrorListeners.hasListeners()) {
            onErrorListeners = null;
        }
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `scale`: the scale of the image to put in the List or null
    public static void createImageToStorage(String url, List targetList, int targetOffset,
                                            String targetKey, String cacheId, Dimension scale) {
        createImageToStorage(url, targetList, targetOffset, targetKey, cacheId, scale, PRIORITY_NORMAL);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `scale`: the scale of the image to put in the List or null
    public static void createImageToStorage(String url, Component targetList, int targetOffset,
                                            String targetKey, String cacheId, Dimension scale, byte priority) {
        createImageToStorage(url, targetList, null, targetOffset, targetKey, cacheId, false, scale, priority, null, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `placeholderImage`: the image placeholder
    public static void createImageToStorage(String url, Component targetList, int targetOffset,
                                            String targetKey, String cacheId, Image placeholderImage, byte priority) {
        createImageToStorage(url, targetList, null, targetOffset, targetKey, cacheId, false, null, priority, placeholderImage, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `model`: the model destination
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `placeholderImage`: the image placeholder
    public static void createImageToStorage(String url, Component targetList, ListModel model, int targetOffset,
                                            String targetKey, String cacheId, Image placeholderImage, byte priority) {
        createImageToStorage(url, targetList, model, targetOffset, targetKey, cacheId, false, null, priority, placeholderImage, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given list
    /// when the response arrives, it will cache the file locally as a file
    /// in the file storage.
    /// This assumes the GenericListCellRenderer style of
    /// list which relies on a map based model approach.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `targetList`: the list that should be updated when the data arrives
    ///
    /// - `targetModel`: the model
    ///
    /// - `targetOffset`: the offset within the list to insert the image
    ///
    /// - `targetKey`: the key for the map in the target offset
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `keep`: if set to true keeps the file in RAM once loaded
    ///
    /// - `scale`: the scale of the image to put in the List or null
    private static void createImageToStorage(final String url, final Component targetList, final ListModel targetModel, final int targetOffset,
                                             final String targetKey, final String cacheId, final boolean keep, final Dimension scale, final byte priority, final Image placeholderImage,
                                             final boolean maintainAspectRatio) {
        if (Display.getInstance().isEdt()) {
            Display.getInstance().scheduleBackgroundTask(new Runnable() {

                @Override
                public void run() {
                    createImageToStorage(url, targetList, targetModel, targetOffset,
                            targetKey, cacheId, keep, scale, priority, placeholderImage, maintainAspectRatio);
                }
            });
            return;
        }
        Image im = cacheImage(cacheId, keep, null, scale, placeholderImage, maintainAspectRatio);
        ImageDownloadService i = new ImageDownloadService(url, targetList, targetOffset, targetKey);
        i.targetModel = targetModel;
        i.maintainAspectRatio = maintainAspectRatio;
        if (im != null) {
            i.setEntryInListModel(targetOffset, im);
            targetList.repaint();

            return;
        }
        //image not found on cache go and download from the url
        i.cacheImages = true;
        i.cacheId = cacheId;
        i.keep = keep;
        i.toScale = scale;
        i.placeholder = placeholderImage;
        i.setPriority(priority);
        i.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(i);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally to the Storage
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `l`: @param l       the Label that should be updated when the data arrives
    /// to just use storage and the url as the key
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `toScale`: the scale dimension or null
    public static void createImageToStorage(String url, Label l, String cacheId, Dimension toScale) {
        createImageToStorage(url, l, cacheId, toScale, PRIORITY_NORMAL);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally to the Storage
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `l`: @param l        the Label that should be updated when the data arrives
    /// to just use storage and the url as the key
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `toScale`: the scale dimension or null
    ///
    /// - `priority`: the priority for the task
    public static void createImageToStorage(String url, Label l, String cacheId, Dimension toScale,
                                            byte priority) {
        createImageToStorage(url, l, cacheId, false, toScale, priority, null, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally to the Storage
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `l`: @param l           the Label that should be updated when the data arrives
    /// to just use storage and the url as the key
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `placeholder`: the image that will appear as a placeholder
    ///
    /// - `priority`: the priority for the task
    public static void createImageToStorage(String url, Label l, String cacheId, Image placeholder,
                                            byte priority) {
        createImageToStorage(url, l, cacheId, false, null, priority, placeholder, defaultMaintainAspectRatio);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally to the Storage
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `l`: @param l        the Label that should be updated when the data arrives
    /// to just use storage and the url as the key
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `toScale`: the scale dimension or null
    ///
    /// - `priority`: the priority for the task
    private static void createImageToStorage(final String url, final Label l, final String cacheId, final boolean keep, final Dimension toScale,
                                             final byte priority, final Image placeholder, final boolean maintainAspectRatio) {
        if (Display.getInstance().isEdt()) {
            Display.getInstance().scheduleBackgroundTask(new Runnable() {

                @Override
                public void run() {
                    createImageToStorage(url, l, cacheId, keep, toScale,
                            priority, placeholder, maintainAspectRatio);
                }
            });
            return;
        }

        Image im = cacheImage(cacheId, keep, null, toScale, placeholder, maintainAspectRatio);
        if (im != null) {
            if (!fastScale && toScale != null) {
                im = scaleImage(im, toScale, defaultMaintainAspectRatio);
            }
            final Image i = im;
            Display.getInstance().callSerially(new Runnable() {

                @Override
                public void run() {
                    l.setIcon(i);
                    // The top level, not the form. This is the cache-hit return, which
                    // bypasses the download-completion path entirely, so it needs the
                    // same resolution: in a Window the icon changed and the layout
                    // stayed sized for the placeholder.
                    com.codename1.ui.TopLevelContainer top = l.getTopLevelContainer();
                    if (top != null) {
                        top.asContainer().revalidate();
                    }
                }
            });
            return;
        }
        //image not found on cache go and download from the url
        ImageDownloadService i = new ImageDownloadService(url, l);
        i.maintainAspectRatio = maintainAspectRatio;
        i.setDuplicateSupported(true);
        i.cacheImages = true;
        i.toScale = toScale;
        i.cacheId = cacheId;
        i.placeholder = placeholder;
        i.setPriority(priority);
        i.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(i);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `callback`: the callback that should be updated when the data arrives
    ///
    /// - `destFile`: local file to store the data into the given path
    public static void createImageToFileSystem(String url, ActionListener callback, String destFile) {

        Image im = cacheImage(null, false, destFile, null, null, defaultMaintainAspectRatio);
        if (im != null) {
            callback.actionPerformed(new NetworkEvent(null, im));
            return;
        }
        //image not found on cache go and download from the url
        ImageDownloadService i = new ImageDownloadService(url, callback);
        i.cacheImages = true;
        i.destinationFile = destFile;
        i.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(i);
    }

    public static void createImageToStorage(String url, ActionListener callback, String cacheId) {
        createImageToStorage(url, callback, cacheId, false);
    }

    /// Constructs an image request that will automatically populate the given Label
    /// when the response arrives, it will cache the file locally.
    ///
    /// #### Parameters
    ///
    /// - `url`: the image URL
    ///
    /// - `callback`: the callback that should be updated when the data arrives
    ///
    /// - `cacheId`: a unique identifier to be used to store the image into storage
    ///
    /// - `keep`: if set to true keeps the file in RAM once loaded
    public static void createImageToStorage(String url, ActionListener callback, String cacheId, boolean keep) {

        Image im = cacheImage(cacheId, keep, null, null, null, defaultMaintainAspectRatio);
        if (im != null) {
            callback.actionPerformed(new NetworkEvent(null, im));
            return;
        }
        //image not found on cache go and download from the url
        ImageDownloadService i = new ImageDownloadService(url, callback);
        i.cacheImages = true;
        i.cacheId = cacheId;
        i.keep = keep;
        i.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(i);
    }

    private static Image cacheImage(String cacheKey, boolean keep, String destFile, Dimension scale, Image placeholderImage, boolean maintainAspectRatio) {
        if (destFile != null) {
            if (FileSystemStorage.getInstance().exists(destFile)) {
                Image f;
                if (placeholderImage != null) {
                    f = FileEncodedImageAsync.create(destFile, placeholderImage);
                } else {
                    if (fastScale && scale != null) {
                        int w = scale.getWidth();
                        int h = scale.getHeight();
                        if (maintainAspectRatio) {
                            f = FileEncodedImage.create(destFile, -1, -1);
                            float actualW = f.getWidth();
                            float actualH = f.getHeight();
                            float r2 = Math.min(((float) w) / actualW, ((float) h) / actualH);
                            w = fitted(actualW, r2);
                            h = fitted(actualH, r2);
                        }
                        f = FileEncodedImage.create(destFile, w, h);
                    } else {
                        f = FileEncodedImage.create(destFile, -1, -1);
                    }
                }
                return f;
            }
        } else if (cacheKey != null) {
            if (Storage.getInstance().exists(cacheKey)) {
                Image s;
                if (placeholderImage != null) {
                    s = StorageImageAsync.create(cacheKey, placeholderImage);
                } else {
                    if (fastScale && scale != null) {
                        int w = scale.getWidth();
                        int h = scale.getHeight();
                        if (maintainAspectRatio) {
                            s = StorageImage.create(cacheKey, -1, -1);
                            float actualW = s.getWidth();
                            float actualH = s.getHeight();
                            float r2 = Math.min(((float) w) / actualW, ((float) h) / actualH);
                            w = fitted(actualW, r2);
                            h = fitted(actualH, r2);
                        }
                        s = StorageImage.create(cacheKey, w, h, keep);
                    } else {
                        s = StorageImage.create(cacheKey, -1, -1, keep);
                    }

                    // due to the way the storage image works the data might be corrupted!
                    if (((StorageImage) s).getImageData() == null) {
                        return null;
                    }
                }
                return s;
            }
        }
        return null;
    }

    /// This method is invoked when an image finished downloading and should be set to an offset in the list
    /// model. This is useful for special cases with complex list model hierarchies or proxies.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the offset in the list given when creating the service
    ///
    /// - `img`: the image
    protected void setEntryInListModel(int offset, Image img) {
        Map h;
        ListModel model;
        if (targetModel != null) {
            model = targetModel;
        } else {
            if (targetList instanceof List) {
                model = ((List) targetList).getModel();
            } else {
                model = ((ContainerList) targetList).getModel();
            }
        }
        h = (Map) model.getItemAt(targetOffset);
        if (!fastScale && toScale != null) {
            img = scaleImage(img, toScale, maintainAspectRatio);
        }
        h.put(targetKey, img);
        if (model instanceof DefaultListModel) {
            ((DefaultListModel) model).setItem(targetOffset, h);
        }
    }

    private void init(String url) {
        setUrl(url);
        setPost(false);
        // The page that comes with an error is no image, and would be cached as one.
        setReadResponseForErrors(false);
        // The downloads fail silently, which keeps handleException from being
        // called. The listeners of this class are to be told all the same.
        addExceptionListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent event) {
                handleException(event.getError());
            }
        });
        if (defaultTimeout > -1) {
            setTimeout(defaultTimeout);
        }
    }

    /// {@inheritDoc}
    @Override
    protected void handleException(Exception err) {
        // Removing the last listener, on another thread, clears it.
        EventDispatcher listeners = onErrorListeners;
        if (listeners != null) {
            NetworkEvent ne = new NetworkEvent(this, err);
            listeners.fireActionEvent(ne);
        }
    }

    /// {@inheritDoc}
    @Override
    protected void handleErrorResponseCode(int code, String message) {
        // Removing the last listener, on another thread, clears it.
        EventDispatcher listeners = onErrorListeners;
        if (listeners != null) {
            NetworkEvent ne = new NetworkEvent(this, code, message);
            listeners.fireActionEvent(ne);
        }
    }

    /// {@inheritDoc}
    @Override
    protected void postResponse() {
        if (result == null) {
            return;
        }
        // Decoded now rather than while something is painted
        result.getWidth();
        Image image = result;

        if (toScale != null && (toScale.getWidth() != image.getWidth() || toScale.getHeight() != image.getHeight())) {
            image = scaleImage(image, toScale, maintainAspectRatio);
        }

        final Image i = image;
        if (parentLabel != null) {
            final Dimension pref = parentLabel.getPreferredSize();
            // One branch rather than two. These used to differ only in whether the
            // revalidate ran, chosen by whether the label was on a form -- so a label
            // in a Window took the branch that applies the icon and never reflows, and
            // the window stayed laid out for the placeholder's size. Resolving the top
            // level covers both, and does nothing when the label is detached.
            Display.getInstance().callSerially(new Runnable() {

                @Override
                public void run() {
                    if (isDownloadToStyles()) {
                        parentLabel.getUnselectedStyle().setBgImage(i);
                        parentLabel.getSelectedStyle().setBgImage(i);
                        parentLabel.getPressedStyle().setBgImage(i);
                    } else {
                        parentLabel.setIcon(i);
                    }
                    Dimension newPref = parentLabel.getPreferredSize();
                    // if the preferred size changed we need to reflow the UI
                    // this might not be necessary if the label already had an identically
                    // sized image in place or has a hardcoded preferred size.
                    if (pref.getWidth() != newPref.getWidth() || pref.getHeight() != newPref.getHeight()) {
                        com.codename1.ui.TopLevelContainer top =
                                parentLabel.getTopLevelContainer();
                        if (top != null) {
                            top.asContainer().revalidate();
                        }
                    }
                }
            });
            parentLabel.repaint();
            return;
        } else {
            if (targetList != null) {
                setEntryInListModel(targetOffset, image);

                // revalidate only once to avoid multiple revalidate refreshes during scroll
                if (targetList.getParent() != null) {
                    if (alwaysRevalidate) {
                        targetList.getParent().revalidate();
                    } else {
                        if (targetList.getClientProperty("$imgDSReval") == null) {
                            targetList.putClientProperty("$imgDSReval", Boolean.TRUE);
                            targetList.getParent().revalidate();
                        } else {
                            targetList.repaint();
                        }
                    }
                }
            }
        }

        // if this is a list cell renderer component
        fireResponseListener(new NetworkEvent(this, result));
    }

    /// {@inheritDoc}
    @Override
    protected void readResponse(InputStream response) throws IOException {
        // Whole, before any of it is cached: one that is killed just ends early.
        byte[] content = Util.readInputStream(response);
        if (shouldStop()) {
            return;
        }
        Image decoded = decode(content);
        InputStream input = new ByteArrayInputStream(content);
        int imageScaleWidth = -1;
        int imageScaleHeight = -1;
        if (fastScale) {
            if (toScale != null) {
                imageScaleWidth = toScale.getWidth();
                imageScaleHeight = toScale.getHeight();
            } else {
                if (placeholder != null) {
                    imageScaleWidth = placeholder.getWidth();
                    imageScaleHeight = placeholder.getHeight();
                }
            }
        }
        if (maintainAspectRatio && imageScaleWidth > 0 && imageScaleHeight > 0) {
            float actualW = decoded.getWidth();
            float actualH = decoded.getHeight();
            float r2 = Math.min(imageScaleWidth / actualW, imageScaleHeight / actualH);
            imageScaleWidth = fitted(actualW, r2);
            imageScaleHeight = fitted(actualH, r2);
        }
        if (cacheImages) {
            if (destinationFile != null) {
                result = FileEncodedImage.create(destinationFile, input, imageScaleWidth, imageScaleHeight);
            } else {
                EncodedImage e = EncodedImage.create(input);
                // workaround for http://stackoverflow.com/questions/35347353/label-image-scale-issue-in-codename-one-library-3-3/35354605
                if (imageScaleWidth > -1 || imageScaleHeight > -1) {
                    e = e.scaledEncoded(imageScaleWidth, imageScaleHeight);
                }

                result = StorageImage.create(cacheId, e.getImageData(), imageScaleWidth, imageScaleHeight, keep);
                //if the storage has failed create the image from the stream
                if (result == null) {
                    result = e;
                }
            }
        } else {
            result = EncodedImage.create(input);
        }
    }

    /// Fails when it is no image, such as the page of a network that wants a sign-in
    /// first. It would be kept and shown as one from then on.
    private static Image decode(byte[] content) throws IOException {
        try {
            return Image.createImage(content, 0, content.length);
        } catch (RuntimeException failure) {
            IOException error = new IOException("The server did not send an image");
            error.initCause(failure);
            throw error;
        }
    }

    /// Returns the image returned from the server, this method is useful for renderers
    ///
    /// #### Returns
    ///
    /// the result
    public EncodedImage getResult() {
        return result;
    }

    /// Downloads the image to the style objects associated with this component, effectively
    /// sets the bgImage property on all the styles for the component instead of invoking setIcon
    ///
    /// #### Returns
    ///
    /// the downloadToStyles
    public boolean isDownloadToStyles() {
        return downloadToStyles;
    }

    /// Downloads the image to the style objects associated with this component, effectively
    /// sets the bgImage property on all the styles for the component instead of invoking setIcon
    ///
    /// #### Parameters
    ///
    /// - `downloadToStyles`: the downloadToStyles to set
    public void setDownloadToStyles(boolean downloadToStyles) {
        this.downloadToStyles = downloadToStyles;
    }

    /// {@inheritDoc}
    @Override
    public boolean equals(Object o) {
        return (o instanceof ImageDownloadService) && ((ImageDownloadService) o).cacheId != null &&
                ((ImageDownloadService) o).cacheId.equals(cacheId);
    }

    /// {@inheritDoc}
    @Override
    public int hashCode() {
        return cacheId != null ? cacheId.hashCode() : 0;
    }

    /// #### Returns
    ///
    /// the maintainAspectRatio
    public boolean isMaintainAspectRatio() {
        return maintainAspectRatio;
    }

    /// #### Parameters
    ///
    /// - `maintainAspectRatio`: the maintainAspectRatio to set
    public void setMaintainAspectRatio(boolean maintainAspectRatio) {
        this.maintainAspectRatio = maintainAspectRatio;
    }
}
