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
package com.codenameone.office.ui;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;

/// Google Docs, Sheets, Slides and Drive in a browser inside the app, signed in as the person
/// signs in to Google in any browser: once, on Google's own page, the session kept between
/// runs. The real document is edited here, on Google; nothing needs a client id or a server.
///
/// "Open a copy here" downloads the open document in an office format on that same session,
/// through Google's own export address with the browser's cookies, and hands it to the native
/// editor.
///
/// While Google asks the person to sign in, the page's own sign-in field or button is ringed
/// on the page itself, pointing at what to click, instead of a description of it.
public final class GoogleDocsWindow {

    /// Called with a downloaded copy of the open document.
    public interface CopyHandler {
        /// A copy arrived.
        ///
        /// #### Parameters
        ///
        /// - `fileName`: the document's title with the extension of its format
        /// - `data`: the file
        void opened(String fileName, byte[] data);
    }

    /// Where the Google Drive entry opens; a test points it at a local server.
    static String driveHome = "https://drive.google.com/drive/my-drive";

    // Google serves its full editors to a desktop browser and a phone layout (or an app
    // download page) to the port's default agent
    private static final String DESKTOP_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36";

    // the page script that rings what to click while Google asks to sign in: the e-mail or
    // password field and the button after it, or the page's "Sign in" link. Marked by id so
    // a test (and a second load) finds it
    static final String SIGN_IN_POINTER = "(function(){"
            + "var d=document;if(!d.body){return;}"
            + "var old=d.getElementById('cn1-signin-pointer');if(old){old.remove();}"
            + "var t=d.querySelector('input[type=email]:not([type=hidden]),input[type=password],"
            + "#identifierId');"
            + "var b=d.querySelector('#identifierNext button,#identifierNext,#passwordNext button,#passwordNext,"
            + "button[type=submit]');"
            + "if(!t){var as=d.querySelectorAll('a,button');for(var i=0;i<as.length;i++){"
            + "var s=(as[i].textContent||'').trim().toLowerCase();"
            + "if(s==='sign in'||s==='sign-in'||s==='log in'){t=as[i];break;}}}"
            + "if(!t){return;}"
            + "var w=d.createElement('div');w.id='cn1-signin-pointer';"
            + "w.style.cssText='position:absolute;left:0;top:0;width:0;height:0;z-index:2147483647;pointer-events:none';"
            + "function ring(e,label){var r=e.getBoundingClientRect();"
            + "var o=d.createElement('div');o.className='cn1-ring';"
            + "o.style.cssText='position:absolute;box-sizing:border-box;border:3px solid #1a73e8;border-radius:10px;"
            + "box-shadow:0 0 0 6px rgba(26,115,232,.25);transition:opacity .3s;left:'+(r.left+scrollX-6)+'px;top:'"
            + "+(r.top+scrollY-6)+'px;width:'+(r.width+12)+'px;height:'+(r.height+12)+'px';w.appendChild(o);"
            + "if(label){var c=d.createElement('div');c.className='cn1-callout';c.textContent=label;"
            + "c.style.cssText='position:absolute;font:600 13px system-ui,sans-serif;color:#fff;background:#1a73e8;"
            + "padding:6px 10px;border-radius:8px;white-space:nowrap;left:'+(r.left+scrollX)+'px;top:'"
            + "+(r.top+scrollY-38)+'px';w.appendChild(c);}}"
            + "ring(t,'Sign in to Google here, once');if(b&&b!==t){ring(b,null);}"
            + "d.body.appendChild(w);})()";

    private final Form form;
    private final Form previous;
    private final BrowserComponent browser = new BrowserComponent();
    private final Label title = new Label("", "DocTitle");
    private final Button copy = new Button("Open a copy here", "RaisedButton");
    private final CopyHandler onCopy;
    private String fallbackTitle;
    private boolean busy;

    private GoogleDocsWindow(String url, String docTitle, CopyHandler onCopy) {
        this.onCopy = onCopy;
        this.fallbackTitle = docTitle;
        previous = CN.getCurrentForm();
        form = new Form(docTitle == null ? "Google Drive" : docTitle, new BorderLayout());
        form.setName("GoogleDocsWindow");
        form.setScrollable(false);
        Button back = new Button("", "BarIcon");
        FontImage.setMaterialIcon(back, FontImage.MATERIAL_ARROW_BACK);
        back.setName("GoogleDocs-back");
        back.addActionListener(e -> close());
        Button outside = new Button("Open in browser", "Button");
        outside.setName("GoogleDocs-external");
        outside.addActionListener(e -> {
            String now = browser.getURL();
            CN.execute(now == null ? url : now);
        });
        copy.setName("GoogleDocs-copy");
        copy.addActionListener(e -> openCopy());
        title.setText(docTitle == null ? "Google Drive" : docTitle);
        Container actions = FlowLayout.encloseRightMiddle(outside, copy);
        Container bar = BorderLayout.centerEastWest(title, actions, back);
        bar.setUIID("CommandBar");
        bar.setName("GoogleDocs-bar");
        form.add(BorderLayout.NORTH, bar);
        browser.setName("GoogleDocs-browser");
        form.add(BorderLayout.CENTER, browser);
        browser.addWebEventListener(BrowserComponent.onLoad, e -> loaded());
        Command esc = Command.create("Back", null, e -> close());
        form.setBackCommand(esc);
        refresh(url);
        browser.setURL(url);
    }

    /// Opens a Google document, or Google Drive, in the app's browser.
    ///
    /// #### Parameters
    ///
    /// - `url`: the document's address (a shortcut's `url`), or null for Google Drive
    /// - `docTitle`: the title to show until the page names itself, or null
    /// - `onCopy`: receives "Open a copy here"
    ///
    /// #### Returns
    ///
    /// the window, already showing
    public static GoogleDocsWindow open(String url, String docTitle, CopyHandler onCopy) {
        // set before the first browser starts, which is when the port reads it
        if (Display.getInstance().getProperty("user-agent", null) == null && CN.isDesktop()) {
            Display.getInstance().setProperty("user-agent", DESKTOP_AGENT);
        }
        GoogleDocsWindow w = new GoogleDocsWindow(url == null ? driveHome : url, docTitle, onCopy);
        w.form.show();
        return w;
    }

    /// The window's form.
    ///
    /// #### Returns
    ///
    /// the form
    public Form getForm() {
        return form;
    }

    /// The browser the documents open in.
    ///
    /// #### Returns
    ///
    /// the browser
    public BrowserComponent getBrowser() {
        return browser;
    }

    /// Goes back to where the window was opened from.
    public void close() {
        if (previous != null) {
            previous.showBack();
        }
    }

    private void loaded() {
        String url = browser.getURL();
        refresh(url);
        String t = browser.getTitle();
        if (t != null && t.trim().length() > 0) {
            title.setText(t.trim());
        } else if (fallbackTitle != null) {
            title.setText(fallbackTitle);
        }
        form.getContentPane().revalidateLater();
        browser.execute(SIGN_IN_POINTER);
    }

    private void refresh(String url) {
        boolean doc = exportUrl(url) != null;
        copy.setVisible(doc);
        copy.setHidden(!doc);
        form.getContentPane().revalidateLater();
    }

    /// The address that downloads the Google document at `url` in an office format: Docs as
    /// docx, Sheets as xlsx, Slides as pptx, on the same host the document is served from.
    ///
    /// #### Parameters
    ///
    /// - `url`: a document's address, `.../document/d/<id>/edit` and the like
    ///
    /// #### Returns
    ///
    /// the export address, or null when `url` is not a Docs, Sheets or Slides document
    public static String exportUrl(String url) {
        if (url == null) {
            return null;
        }
        String ext = formatOf(url);
        int d = url.indexOf("/d/");
        if (ext == null || d < 0) {
            return null;
        }
        int end = d + 3;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        if (end == d + 3) {
            return null;
        }
        return url.substring(0, end) + "/export?format=" + ext;
    }

    // the office format a document address exports to, from the kind of document it names
    static String formatOf(String url) {
        if (url == null) {
            return null;
        }
        if (url.indexOf("/document/") >= 0) {
            return "docx";
        }
        if (url.indexOf("/spreadsheets/") >= 0) {
            return "xlsx";
        }
        if (url.indexOf("/presentation/") >= 0) {
            return "pptx";
        }
        return null;
    }

    private void openCopy() {
        final String url = browser.getURL();
        final String export = exportUrl(url);
        if (export == null || busy) {
            return;
        }
        busy = true;
        copy.setEnabled(false);
        copy.setText("Downloading...");
        String t = withoutGoogleSuffix(title.getText());
        final String name = (t == null || t.length() == 0 ? "Untitled" : t) + "." + formatOf(url);
        download(export, 0, name);
    }

    private void finished() {
        busy = false;
        copy.setEnabled(true);
        copy.setText("Open a copy here");
    }

    // one request on the browser's session; a redirect is followed with the cookies the
    // browser holds for where it leads, as the browser itself would, never with the first
    // host's
    private void download(final String url, final int hops, final String name) {
        browser.getCookies(url, cookies -> {
            final ExportRequest r = new ExportRequest(url, cookies);
            NetworkManager.getInstance().addToQueueAndWait(r);
            if (r.location != null && hops < 8) {
                download(r.location, hops + 1, name);
                return;
            }
            finished();
            byte[] data = r.getResponseData();
            if (r.getResponseCode() == 200 && data != null && data.length > 0 && !looksLikePage(data)) {
                // the file name Google sends with the download is the name the copy has
                // anywhere else it is saved; the page title only stands in without one
                onCopy.opened(r.fileName != null ? r.fileName : name, data);
            } else {
                com.codename1.ui.Dialog.show("Cannot open a copy", "Google did not send the document. "
                        + "Make sure it is open here and you are signed in, then try again.", "OK", null);
            }
        });
    }

    // a sign-in page instead of a file: an expired session
    private static boolean looksLikePage(byte[] data) {
        int n = Math.min(data.length, 256);
        for (int i = 0; i < n; i++) {
            if (data[i] == '<') {
                return i + 1 < n && (data[i + 1] == '!' || data[i + 1] == 'h' || data[i + 1] == 'H');
            }
            if (data[i] > ' ') {
                return false;
            }
        }
        return false;
    }

    /// The page title with the product name a Google editor appends (`Plan - Google Docs`)
    /// taken off, so a copy is named after the document and not after the tab.
    static String withoutGoogleSuffix(String t) {
        if (t == null) {
            return null;
        }
        t = t.trim();
        String[] suffixes = {" - Google Docs", " - Google Sheets", " - Google Slides", " - Google Drive"};
        for (String sfx : suffixes) {
            if (t.endsWith(sfx)) {
                return t.substring(0, t.length() - sfx.length()).trim();
            }
        }
        return t;
    }

    /// The file name in a `Content-Disposition` header, or null: the RFC 5987
    /// `filename*=UTF-8''...` form first, which carries names that are not ASCII, then
    /// the plain `filename="..."`. Any directory part is dropped.
    static String fileNameFromDisposition(String h) {
        if (h == null) {
            return null;
        }
        String name = null;
        int star = indexOfParam(h, "filename*=");
        if (star >= 0) {
            String v = paramValue(h, star + 10);
            int q = v.indexOf("''");
            if (q >= 0) {
                v = v.substring(q + 2);
            }
            try {
                name = com.codename1.io.Util.decode(v, "UTF-8", false);
            } catch (RuntimeException e) {
                name = v;
            }
        }
        if (name == null || name.length() == 0) {
            int plain = indexOfParam(h, "filename=");
            if (plain >= 0) {
                name = paramValue(h, plain + 9);
            }
        }
        if (name == null) {
            return null;
        }
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1).trim();
        return name.length() == 0 ? null : name;
    }

    private static int indexOfParam(String h, String key) {
        for (int i = 0; i + key.length() <= h.length(); i++) {
            if (h.regionMatches(true, i, key, 0, key.length())
                    && (i == 0 || h.charAt(i - 1) == ';' || h.charAt(i - 1) == ' ')) {
                return i;
            }
        }
        return -1;
    }

    private static String paramValue(String h, int from) {
        if (from < h.length() && h.charAt(from) == '"') {
            int end = h.indexOf('"', from + 1);
            return end < 0 ? h.substring(from + 1) : h.substring(from + 1, end);
        }
        int end = h.indexOf(';', from);
        return (end < 0 ? h.substring(from) : h.substring(from, end)).trim();
    }

    private static final class ExportRequest extends ConnectionRequest {
        String location;
        String fileName;

        @Override
        protected void readHeaders(Object connection) throws java.io.IOException {
            super.readHeaders(connection);
            fileName = fileNameFromDisposition(getHeader(connection, "content-disposition"));
        }

        ExportRequest(String url, String cookies) {
            super(url, false);
            setFollowRedirects(false);
            setCookiesEnabled(false);
            setFailSilently(true);
            setReadResponseForErrors(true);
            setDuplicateSupported(true);
            if (cookies != null && cookies.length() > 0) {
                addRequestHeader("Cookie", cookies);
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            // a redirect with following off arrives here; the caller follows it
        }

        @Override
        protected void readErrorCodeHeaders(Object connection) throws java.io.IOException {
            int code = getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String l = getHeader(connection, "location");
                if (l != null) {
                    location = l.startsWith("http://") || l.startsWith("https://") ? l
                            : com.codename1.io.Util.relativeToAbsolute(getUrl(), l);
                }
            }
        }
    }
}
