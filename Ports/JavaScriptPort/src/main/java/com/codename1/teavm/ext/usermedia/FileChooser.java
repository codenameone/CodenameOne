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

package com.codename1.teavm.ext.usermedia;
import com.codename1.impl.html5.HTML5Implementation;
import com.codename1.impl.html5.JavaScriptRuntimeFacade;
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.Display;
import java.util.ArrayList;
import java.util.List;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.html5.js.JSBody;
import com.codename1.html5.js.browser.Window;
import com.codename1.html5.js.dom.Event;
import com.codename1.html5.js.dom.EventListener;
import com.codename1.html5.js.dom.HTMLButtonElement;
import com.codename1.html5.js.dom.HTMLInputElement;
import static com.codename1.impl.html5.HTML5Implementation.scaleCoord;
import com.codename1.io.Log;
import com.codename1.ui.Button;
import com.codename1.ui.FontImage;
import com.codename1.ui.plaf.UIManager;
public class FileChooser {

    
    private HTMLInputElement fileEl;
    private boolean multiple;
    private final ActionListener response;
    private final String accept;
    private final String capture;
    private boolean fixImageOrientation;
    
    public FileChooser(ActionListener response, String accept, String capture) {
        this.response = response;
        this.accept = accept;
        this.capture = capture;
    }
    
    @JSBody(params={}, script="return jQuery('<input type=\"file\"/>').get(0);")
    private static native HTMLInputElement createFileInput_();
    
    @JSBody(params={}, script="return jQuery('<input type=\"file\" multiple/>').get(0);")
    private static native HTMLInputElement createMultiFileInput_();
    
    // The input lives on the page and fileEl only refers to it, so these four
    // are bound in port.js and answered by the page (browser_bridge.js).
    private static native int nativeSelectedFileCount(HTMLInputElement el);

    private static native String nativeSelectedFileName(HTMLInputElement el, int index);

    // Copies a selected file into the file store under the given key. Returns
    // null, or the reason why the file was not stored.
    private static native String nativeStoreSelectedFile(HTMLInputElement el, int index, String key);

    // Opens the browser's file dialog: OPENED, NEEDS_CLICK when the page has no
    // user activation or the browser refused, UNKNOWN when it cannot tell.
    private static native int nativeOpenDialog(HTMLInputElement el);

    private static final int OPENED = 1;
    private static final int NEEDS_CLICK = 0;
    private static final int UNKNOWN = -1;

    private static int captureSeq = 0;

    /**
     * Where a picked file is stored: under its own name, in a folder of its own. Stored as
     * {@code cn1capture-N-<name>}, the file reached the app under that name, which an app shows
     * as the document's title and writes back to. The folder is named for the time of the pick,
     * because the counter starts again with the page and a later pick of another file by the
     * same name would have replaced the first.
     */
    static String capturePath(String home, String name) {
        String dir = home + "cn1capture-" + System.currentTimeMillis() + "-" + (captureSeq++);
        FileSystemStorage.getInstance().mkdir(dir);
        return dir + "/" + name;
    }

    /**
     * Stores the selected files in FileSystemStorage and returns their paths. A
     * file that the browser could not store has no path in the answer.
     */
    private String[] storeSelectedFiles() {
        List<String> paths = new ArrayList<String>();
        String home = FileSystemStorage.getInstance().getAppHomePath();
        int count = nativeSelectedFileCount(fileEl);
        for (int i = 0; i < count; i++) {
            String name = nativeSelectedFileName(fileEl, i);
            if (name == null || name.length() == 0) {
                name = "capture" + i;
            }
            String path = capturePath(home, name);
            String failure = nativeStoreSelectedFile(fileEl, i, JavaScriptRuntimeFacade.wrapFile(path));
            if (failure == null) {
                paths.add(path);
            } else {
                Log.p("The picked file " + name + " could not be stored: " + failure, Log.ERROR);
            }
        }
        return paths.toArray(new String[paths.size()]);
    }
    
    
    //@JSBody(params={"f"}, script="return f.name;")
    //private static native String getFileName(JSObject file);
    
   
    private HTMLInputElement createFileInput() {
        fileEl = multiple ? createMultiFileInput_() : createFileInput_();
        if (accept != null) {
            fileEl.setAttribute("accept", accept);
        }
        if (capture != null) {
            fileEl.setAttribute("capture", capture);
        }
        // A dismissed picker fires "cancel" rather than "change" (Chrome 113+,
        // Firefox 91+, Safari 16.4+). It runs the same path with no files, so
        // the response hears about a cancellation instead of never hearing at all.
        fileEl.addEventListener("cancel", new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                selectionFinished();
            }
        });
        fileEl.addEventListener("change", new EventListener() {

            @Override
            public void handleEvent(Event evt) {
                selectionFinished();
            }

        });
        return fileEl;
        
    }

    private boolean answered;

    private void selectionFinished() {
        if (answered) {
            return;
        }
        answered = true;
        // Run synchronously on the current (green) thread via run() rather
        // than start(): a java.lang.Thread never executes on the
        // single-threaded HTML5 worker, so the response listener (and the
        // invokeAndBlock'd Capture.capturePhoto() that waits on it) would
        // otherwise hang forever. The body only does cooperative,
        // host-bridge work, so it's safe inline.
        //
        // The selected <input>.files live on the MAIN thread; the page stores
        // them as ordinary files the app can open normally.
        new Thread() {
            public void run() {
                removeButton();
                String[] stored = new String[0];
                try {
                    stored = storeSelectedFiles();
                    if (fileEl.getParentNode() != null) {
                        fileEl.getParentNode().removeChild(fileEl);
                    }
                } catch (Throwable t) {
                    // Whatever went wrong, the application is waiting for an answer.
                    Log.e(t);
                }
                // A dialog that was dismissed and files that could not be stored
                // are answered alike, with no source.
                final Object source;
                if (stored.length == 0) {
                    source = null;
                } else if (multiple) {
                    source = stored;
                } else {
                    source = stored[0];
                }
                Display.getInstance().callSerially(new Runnable() {
                    public void run() {
                        response.actionPerformed(new ActionEvent(source));
                    }
                });
            }
        }.run();
    }
    
    
    HTMLButtonElement clickBtn;

    private void removeButton() {
        if (clickBtn != null) {
            clickBtn.getParentNode().removeChild(clickBtn);
            clickBtn = null;
        }
    }
    
    public void showDialog() {
        Log.p("Showing file dialog");
        // Each showDialog() is a new dialog with a fresh input; the guard only
        // stops change and cancel from both answering the same one.
        answered = false;
        createFileInput();

        final Window win = Window.current();
        win.getDocument().getBody().appendChild(fileEl);
        // The click that led here usually still allows it. Otherwise only a new
        // click does, so the user gets a button to click.
        if (nativeOpenDialog(fileEl) == OPENED) {
            return;
        }
        EventListener l = new EventListener() {

            @Override
            public void handleEvent(Event evt) {
                int opened = nativeOpenDialog(fileEl);
                if (opened == NEEDS_CLICK) {
                    // This click came through too late; the button stays for another.
                    return;
                }
                if (opened == UNKNOWN) {
                    fileEl.click();
                }
                removeButton();
            }

        };
        String browseText;
        Button nativeButton = new Button();
        if (this.capture != null) {
            browseText = UIManager.getInstance().localize("FileChooser.Camera", "Click to Access Camera");
            nativeButton.setText(browseText);
            nativeButton.setMaterialIcon(FontImage.MATERIAL_CAMERA);
        } else {
            browseText = UIManager.getInstance().localize("FileChooser.Browse", "Click to browse...");
            nativeButton.setText(browseText);
            nativeButton.setMaterialIcon(FontImage.MATERIAL_FILE_UPLOAD);
        }
        nativeButton.setWidth(nativeButton.getPreferredW());
        nativeButton.setHeight(nativeButton.getPreferredH());
        
        HTMLButtonElement btn = showButton("", l);
        btn.getStyle().setProperty("position", "absolute");
        btn.getStyle().setProperty("top", "0");
        btn.getStyle().setProperty("left", "0");
        btn.getStyle().setProperty("width", ""+scaleCoord(HTML5Implementation.displayWidthPx())+"px");
        btn.getStyle().setProperty("height", ""+scaleCoord(HTML5Implementation.displayHeightPx())+"px");
        btn.getStyle().setProperty("padding", "0");
        btn.getStyle().setProperty("margin", "0");
        //btn.getStyle().setProperty("font-size", "2em");
        btn.getStyle().setProperty("opacity", "0.85");
        HTML5Implementation.attachImageToElement(
                (HTML5Implementation.NativeImage)nativeButton.toImage().getImage(), btn,
                scaleCoord(nativeButton.getWidth())+"px", scaleCoord(nativeButton.getHeight())+"px");

        // The text above is an image, so a screen reader needs it here.
        btn.setAttribute("aria-label", browseText);

        clickBtn = btn;
    }
    
    @JSBody(params={"label","l"}, script="return jQuery('<button class=\"btn btn-default\">'+label+'</button>').click(l).appendTo(jQuery('body')).get(0);")
    private native static HTMLButtonElement showButton(String label, EventListener l);

    /**
     * @return the multiple
     */
    public boolean isMultiple() {
        return multiple;
    }

    /**
     * @param multiple the multiple to set
     */
    public void setMultiple(boolean multiple) {
        this.multiple = multiple;
    }
    
    /**
     * @return the fixImageOrientation
     */
    public boolean isFixImageOrientation() {
        return fixImageOrientation;
    }

    /**
     * @param fixImageOrientation the fixImageOrientation to set
     */
    public void setFixImageOrientation(boolean fixImageOrientation) {
        this.fixImageOrientation = fixImageOrientation;
    }
    
}
