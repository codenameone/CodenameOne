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
package com.codename1.components;

import com.codename1.l10n.SimpleDateFormat;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Participant;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.BrowserNavigationCallback;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.Base64;

import java.util.Date;
import java.util.List;

/// Shows one email: a header block with the sender's [Avatar], name, the
/// recipients and the date, the body, a pill per attachment showing its
/// kind, and, once [#addReplyListener(ActionListener)] has a listener, a bar
/// with Reply, Reply all and Forward.
///
/// An HTML body is shown in a [BrowserComponent] under a content security
/// policy that runs no script and loads nothing from the network: a remote
/// image is how a sender learns a message was opened.
/// [#setLoadRemoteImages(boolean)] lifts that for images once the reader
/// asks for them. Images the message carries itself (`cid:` references) are
/// always shown. A pressed link opens in the system browser, never inside the
/// message. A message with no HTML, or a platform with no native browser,
/// shows the plain text.
///
/// ```java
/// void showMail(Form form, ConversationMessage message) {
///     MailReader reader = new MailReader();
///     reader.addAttachmentListener(e -> System.out.println(reader.getSelectedAttachment().getName()));
///     reader.setMessage(message);
///     form.add(BorderLayout.CENTER, reader);
/// }
/// ```
///
/// UIIDs: `MailReader`, `MailHeader`, `MailSubject`, `MailFrom`, `MailRecipients`,
/// `MailDate`, `MailBody`, `MailAttachment`, `MailActions` for the reply bar
/// and `MailAction` for its buttons.
public class MailReader extends Container {
    private final EventDispatcher attachmentListeners = new EventDispatcher();
    private final EventDispatcher replyListeners = new EventDispatcher();
    private ReplyKind replyKind;
    private ConversationMessage message;
    private Attachment selectedAttachment;
    private boolean loadRemoteImages;

    /// Creates an empty reader.
    public MailReader() {
        super(new BorderLayout());
        setUIID("MailReader");
    }

    /// Shows `m`.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message
    public void setMessage(ConversationMessage m) {
        message = m;
        rebuild();
    }

    /// The message shown.
    ///
    /// #### Returns
    ///
    /// the message, or null
    public ConversationMessage getMessage() {
        return message;
    }

    /// Whether an HTML body may load images from the network. Off by default.
    ///
    /// #### Parameters
    ///
    /// - `load`: true to load them
    public void setLoadRemoteImages(boolean load) {
        if (loadRemoteImages != load) {
            loadRemoteImages = load;
            if (message != null) {
                rebuild();
            }
        }
    }

    /// Whether remote images load.
    ///
    /// #### Returns
    ///
    /// true when they do
    public boolean isLoadRemoteImages() {
        return loadRemoteImages;
    }

    /// Called when an attachment is pressed; [#getSelectedAttachment()] says which.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addAttachmentListener(ActionListener l) {
        attachmentListeners.addListener(l);
    }

    /// Stops calling `l`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeAttachmentListener(ActionListener l) {
        attachmentListeners.removeListener(l);
    }

    /// The attachment last pressed.
    ///
    /// #### Returns
    ///
    /// the attachment, or null
    public Attachment getSelectedAttachment() {
        return selectedAttachment;
    }

    /// What a reply button asks for.
    public enum ReplyKind {
        /// Reply to the sender.
        REPLY,
        /// Reply to the sender and every other recipient.
        REPLY_ALL,
        /// Forward the message.
        FORWARD
    }

    /// Listens for the Reply, Reply all and Forward buttons, which are shown
    /// only while a listener is attached. [#getReplyKind()] says which was
    /// pressed; [MailComposer#replyTo(ConversationMessage, boolean)] and
    /// [MailComposer#forward(ConversationMessage)] fill a composer for it.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener; the event's source is this reader
    public void addReplyListener(ActionListener l) {
        replyListeners.addListener(l);
        rebuild();
    }

    /// Stops listening for the reply buttons; the bar goes with the last
    /// listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: a listener added before
    public void removeReplyListener(ActionListener l) {
        replyListeners.removeListener(l);
        rebuild();
    }

    /// The reply button pressed last.
    ///
    /// #### Returns
    ///
    /// the kind, or null before any was pressed
    public ReplyKind getReplyKind() {
        return replyKind;
    }

    private void rebuild() {
        removeAll();
        if (message != null) {
            add(BorderLayout.NORTH, createHeader(message));
            add(BorderLayout.CENTER, createBody(message));
            Container south = new Container(BoxLayout.y());
            Component a = createAttachments(message);
            if (a != null) {
                south.add(a);
            }
            if (replyListeners.hasListeners()) {
                south.add(createReplyBar());
            }
            if (south.getComponentCount() > 0) {
                add(BorderLayout.SOUTH, south);
            }
        }
        revalidateLater();
    }

    /// Builds the header block. Override to change it.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message
    ///
    /// #### Returns
    ///
    /// the header
    protected Component createHeader(ConversationMessage m) {
        Container header = new Container(BoxLayout.y());
        header.setUIID("MailHeader");
        String subject = m.getSubject();
        header.add(new SpanLabel(subject == null ? "" : subject, "MailSubject"));
        Participant from = m.getSender();
        String name = from == null ? "" : displayName(from);
        Container who = new Container(new BorderLayout());
        who.add(BorderLayout.WEST, new Avatar(name, from == null ? null : from.getAvatar()));
        // The date shares the sender's line only, so a long recipient list
        // wraps across the full width instead of running under it.
        Container fromLine = new Container(new BorderLayout());
        fromLine.add(BorderLayout.CENTER, new Label(name, "MailFrom"));
        if (m.getTimestamp() > 0) {
            fromLine.add(BorderLayout.EAST, new Label(new SimpleDateFormat("MMM d, HH:mm")
                    .format(new Date(m.getTimestamp())), "MailDate"));
        }
        Container lines = BoxLayout.encloseY(fromLine);
        String to = recipients("To: ", m.getTo());
        if (to != null) {
            lines.add(new SpanLabel(to, "MailRecipients"));
        }
        String cc = recipients("Cc: ", m.getCc());
        if (cc != null) {
            lines.add(new SpanLabel(cc, "MailRecipients"));
        }
        who.add(BorderLayout.CENTER, lines);
        header.add(who);
        return header;
    }

    private static String displayName(Participant p) {
        String n = p.getDisplayName();
        return n == null || n.length() == 0 ? p.getId() : n;
    }

    static String recipients(String prefix, List<Participant> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(prefix);
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(displayName(list.get(i)));
        }
        return sb.toString();
    }

    /// Builds the body. Override to render it differently.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message
    ///
    /// #### Returns
    ///
    /// the body
    protected Component createBody(ConversationMessage m) {
        String html = m.getHtml();
        if (html != null && html.length() > 0 && BrowserComponent.isNativeBrowserSupported()) {
            BrowserComponent browser = new BrowserComponent();
            browser.setUIID("MailBody");
            browser.setBrowserNavigationCallback(new ExternalLinks());
            browser.setPage(page(html, m.getAttachments(), loadRemoteImages), null);
            return browser;
        }
        SpanLabel text = new SpanLabel(m.getText() == null ? "" : m.getText(), "MailBody");
        Container scroll = BoxLayout.encloseY(text);
        scroll.setScrollableY(true);
        return scroll;
    }

    /// The page itself loads from setPage, which is the one navigation let
    /// through. After it, an http, https or mailto navigation is a pressed
    /// link and opens outside the app; any other scheme (`file:`, `intent:`,
    /// an app's own) is refused, since nothing a mail links to should reach
    /// them from inside the app.
    static final class ExternalLinks implements BrowserNavigationCallback {
        private boolean loaded;

        @Override
        public boolean shouldNavigate(String url) {
            if (!loaded) {
                loaded = true;
                return true;
            }
            if (url.regionMatches(true, 0, "http:", 0, 5)
                    || url.regionMatches(true, 0, "https:", 0, 6)
                    || url.regionMatches(true, 0, "mailto:", 0, 7)) {
                CN.execute(url);
            }
            return false;
        }
    }

    /// `html` with a policy that forbids script and remote loads, and its
    /// `cid:` references replaced by the parts they name.
    static String page(String html, List<Attachment> parts, boolean remoteImages) {
        String img = remoteImages ? "img-src data: https: http:" : "img-src data:";
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html><head><meta charset=\"utf-8\">")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; ")
                .append(img).append("; style-src 'unsafe-inline'\">")
                .append("<meta name=\"viewport\" content=\"width=device-width\"></head><body>");
        sb.append(inlineParts(neutralizeHttpEquiv(html), parts));
        return sb.append("</body></html>").toString();
    }

    /// Renames every `http-equiv` in the sender's HTML so none takes effect.
    /// A `refresh` would navigate with no tap, opening the browser on a page
    /// the sender picked; the policy above is the only one the page needs.
    static String neutralizeHttpEquiv(String html) {
        String find = "http-equiv";
        int at = indexOfIgnoreCase(html, find, 0);
        if (at < 0) {
            return html;
        }
        StringBuilder sb = new StringBuilder(html.length() + 16);
        int from = 0;
        while (at >= 0) {
            sb.append(html, from, at).append("data-cn1-ignored");
            from = at + find.length();
            at = indexOfIgnoreCase(html, find, from);
        }
        return sb.append(html, from, html.length()).toString();
    }

    private static String inlineParts(String html, List<Attachment> parts) {
        String out = html;
        for (Attachment a : parts) {
            String id = a.getContentId();
            byte[] data = a.getData();
            if (id == null || data == null) {
                continue;
            }
            String ref = "cid:" + id;
            String type = a.getMimeType() == null ? "application/octet-stream" : a.getMimeType();
            String uri = "data:" + type + ";base64," + Base64.encodeNoNewline(data);
            int at = indexOfIgnoreCase(out, ref, 0);
            while (at >= 0) {
                out = out.substring(0, at) + uri + out.substring(at + ref.length());
                at = indexOfIgnoreCase(out, ref, at + uri.length());
            }
        }
        return out;
    }

    private static int indexOfIgnoreCase(String s, String find, int from) {
        for (int i = from; i + find.length() <= s.length(); i++) {
            if (s.regionMatches(true, i, find, 0, find.length())) {
                return i;
            }
        }
        return -1;
    }

    /// Builds the attachment row, or null when there is nothing to list. Parts
    /// shown inline in the body are left out.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message
    ///
    /// #### Returns
    ///
    /// the row, or null
    protected Component createAttachments(ConversationMessage m) {
        Container row = new Container(new FlowLayout());
        for (final Attachment a : m.getAttachments()) {
            if (a.getContentId() != null && m.getHtml() != null
                    && indexOfIgnoreCase(m.getHtml(), "cid:" + a.getContentId(), 0) >= 0) {
                continue;
            }
            Button b = new Button(a.getName() == null ? "attachment" : a.getName(),
                    "MailAttachment");
            FontImage.setMaterialIcon(b, MailComposer.iconFor(a.getMimeType()));
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    selectedAttachment = a;
                    attachmentListeners.fireActionEvent(new ActionEvent(MailReader.this));
                }
            });
            row.add(b);
        }
        return row.getComponentCount() == 0 ? null : row;
    }

    private Component createReplyBar() {
        Container bar = new Container(new GridLayout(1, 3));
        bar.setUIID("MailActions");
        bar.add(replyButton("Reply", FontImage.MATERIAL_REPLY, ReplyKind.REPLY));
        bar.add(replyButton("Reply all", FontImage.MATERIAL_REPLY_ALL, ReplyKind.REPLY_ALL));
        bar.add(replyButton("Forward", FontImage.MATERIAL_FORWARD, ReplyKind.FORWARD));
        return bar;
    }

    private Button replyButton(String text, char icon, final ReplyKind kind) {
        Button b = new Button(text, "MailAction");
        FontImage.setMaterialIcon(b, icon);
        b.setTextPosition(Component.BOTTOM);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                replyKind = kind;
                replyListeners.fireActionEvent(new ActionEvent(MailReader.this));
            }
        });
        return b;
    }
}
