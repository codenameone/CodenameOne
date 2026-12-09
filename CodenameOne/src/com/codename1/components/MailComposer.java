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

import com.codename1.mail.Address;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.List;

/// Writes an email: To, Cc and Bcc fields, a subject, the body and the
/// attachments, producing a [Draft] for [com.codename1.messaging.MessagingAccount#send].
///
/// Address fields take a comma-separated list such as
/// `Ann <ann@example.com>, bob@example.com`, parsed by
/// [Address#parseList(String)]; [#getDraft()] refuses a field that does not
/// parse, naming the entry. [#replyTo(ConversationMessage, boolean)] and
/// [#forward(ConversationMessage)] fill it from a received message.
///
/// ```java
/// void compose(Form form, MessagingAccount account) {
///     MailComposer composer = new MailComposer();
///     composer.addSendListener(e -> account.send(null, composer.getDraft()));
///     form.add(BorderLayout.CENTER, composer);
/// }
/// ```
///
/// UIIDs: `MailComposer`, `MailComposerField`, `MailComposerLabel`,
/// `MailComposerBody`, `MailAttachment` and `MailComposerSend`.
public class MailComposer extends Container {
    private final TextField to = field(null);
    private final TextField cc = field(null);
    private final TextField bcc = field(null);
    private final TextField subject = field(null);
    private final TextArea body = new TextArea(8, 40);
    private final Container attachmentRow = new Container(new FlowLayout());
    private final List<Attachment> attachments = new ArrayList<Attachment>();
    private final EventDispatcher sendListeners = new EventDispatcher();
    private String replyToId;
    private String threadId;

    /// Creates an empty composer.
    public MailComposer() {
        super(new BorderLayout());
        setUIID("MailComposer");
        body.setUIID("MailComposerBody");
        body.setGrowByContent(true);
        // Every label is as wide as the widest, so the fields start in one column.
        Label[] labels = {new Label("To", "MailComposerLabel"), new Label("Cc", "MailComposerLabel"),
            new Label("Bcc", "MailComposerLabel"), new Label("Subject", "MailComposerLabel")};
        Component.setSameWidth(labels);
        Container fields = BoxLayout.encloseY(row(labels[0], to), row(labels[1], cc),
                row(labels[2], bcc), row(labels[3], subject));
        Button send = new Button("Send", "MailComposerSend");
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                sendListeners.fireActionEvent(new ActionEvent(MailComposer.this));
            }
        });
        add(BorderLayout.NORTH, fields);
        Container center = BoxLayout.encloseY(body);
        center.setScrollableY(true);
        add(BorderLayout.CENTER, center);
        // Send sits at the end of the bottom bar, after the attachments.
        Container bottom = new Container(new BorderLayout());
        bottom.add(BorderLayout.CENTER, attachmentRow);
        bottom.add(BorderLayout.EAST, send);
        add(BorderLayout.SOUTH, bottom);
    }

    private static TextField field(String hint) {
        TextField f = new TextField("", hint, 30, TextArea.ANY);
        f.setUIID("MailComposerField");
        return f;
    }

    private static Container row(Label label, TextField f) {
        Container c = new Container(new BorderLayout());
        c.add(BorderLayout.WEST, label);
        c.add(BorderLayout.CENTER, f);
        return c;
    }

    /// Called when Send is pressed; build the message with [#getDraft()].
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSendListener(ActionListener l) {
        sendListeners.addListener(l);
    }

    /// Stops calling `l`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSendListener(ActionListener l) {
        sendListeners.removeListener(l);
    }

    /// The To field.
    ///
    /// #### Returns
    ///
    /// the field
    public TextField getToField() {
        return to;
    }

    /// The Cc field.
    ///
    /// #### Returns
    ///
    /// the field
    public TextField getCcField() {
        return cc;
    }

    /// The Bcc field.
    ///
    /// #### Returns
    ///
    /// the field
    public TextField getBccField() {
        return bcc;
    }

    /// The subject field.
    ///
    /// #### Returns
    ///
    /// the field
    public TextField getSubjectField() {
        return subject;
    }

    /// The body.
    ///
    /// #### Returns
    ///
    /// the text area
    public TextArea getBodyArea() {
        return body;
    }

    /// Attaches `a`, shown as a button that removes it again.
    ///
    /// #### Parameters
    ///
    /// - `a`: the attachment
    public void addAttachment(final Attachment a) {
        attachments.add(a);
        final Button b = new Button((a.getName() == null ? "attachment" : a.getName())
                + "  \u00d7", "MailAttachment");
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                attachments.remove(a);
                attachmentRow.removeComponent(b);
                revalidateLater();
            }
        });
        attachmentRow.add(b);
        revalidateLater();
    }

    /// The attachments, in order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Attachment> getAttachments() {
        return new ArrayList<Attachment>(attachments);
    }

    /// Fills the composer to answer `m`: its sender, and with `all` its other
    /// recipients in Cc; the subject with one `Re: `; the body quoting it.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message answered
    ///
    /// - `all`: true to reply to all
    public void replyTo(ConversationMessage m, boolean all) {
        List<Participant> recipients = new ArrayList<Participant>();
        if (m.getSender() != null) {
            recipients.add(m.getSender());
        }
        to.setText(format(recipients));
        if (all) {
            List<Participant> rest = new ArrayList<Participant>();
            addOthers(rest, m.getTo(), recipients);
            addOthers(rest, m.getCc(), recipients);
            cc.setText(format(rest));
        }
        subject.setText(prefixed("Re: ", m.getSubject()));
        body.setText("\n\n" + quote(m));
        replyToId = m.getId();
        threadId = m.getThreadId();
    }

    /// Fills the composer to forward `m`: the subject with one `Fwd: `, the
    /// body quoting it, and its attachments.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message forwarded
    public void forward(ConversationMessage m) {
        subject.setText(prefixed("Fwd: ", m.getSubject()));
        body.setText("\n\n" + quote(m));
        for (Attachment a : m.getAttachments()) {
            addAttachment(a);
        }
    }

    private static void addOthers(List<Participant> into, List<Participant> from,
            List<Participant> skip) {
        for (Participant p : from) {
            if (!p.isSelf() && !skip.contains(p) && !into.contains(p)) {
                into.add(p);
            }
        }
    }

    static String prefixed(String prefix, String s) {
        String v = s == null ? "" : s;
        return v.regionMatches(true, 0, prefix, 0, prefix.length()) ? v : prefix + v;
    }

    private static String quote(ConversationMessage m) {
        StringBuilder sb = new StringBuilder();
        String who = m.getSender() == null ? "" : m.getSender().getDisplayName();
        sb.append(who == null ? "" : who).append(" wrote:\n");
        String text = m.getText() == null ? "" : m.getText();
        int start = 0;
        while (start <= text.length()) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? text.length() : nl;
            sb.append("> ").append(text.substring(start, end)).append('\n');
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return sb.toString();
    }

    static String format(List<Participant> list) {
        StringBuilder sb = new StringBuilder();
        for (Participant p : list) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String n = p.getDisplayName();
            if (n != null && n.length() > 0 && !n.equals(p.getId())) {
                sb.append('"').append(n.replace("\"", "")).append("\" <").append(p.getId())
                        .append('>');
            } else {
                sb.append(p.getId());
            }
        }
        return sb.toString();
    }

    /// The message as written.
    ///
    /// #### Returns
    ///
    /// the draft
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when an address field does not parse, or
    ///   there is no recipient
    public Draft getDraft() {
        Draft d = new Draft(body.getText());
        d.setSubject(subject.getText());
        d.setReplyToId(replyToId);
        d.setThreadId(threadId);
        for (Participant p : participants("To", to)) {
            d.addTo(p);
        }
        for (Participant p : participants("Cc", cc)) {
            d.addCc(p);
        }
        for (Participant p : participants("Bcc", bcc)) {
            d.addBcc(p);
        }
        if (d.getTo().isEmpty() && d.getCc().isEmpty() && d.getBcc().isEmpty()) {
            throw new IllegalArgumentException("Add at least one recipient");
        }
        for (Attachment a : attachments) {
            d.addAttachment(a);
        }
        return d;
    }

    private static List<Participant> participants(String name, TextField f) {
        List<Participant> out = new ArrayList<Participant>();
        List<Address> list;
        try {
            list = Address.parseList(f.getText());
        } catch (IllegalArgumentException err) {
            throw new IllegalArgumentException(name + ": " + err.getMessage(), err);
        }
        for (Address a : list) {
            if (!Address.isValid(a.getSpec())) {
                throw new IllegalArgumentException(name + ": \"" + a.getSpec()
                        + "\" is not an email address");
            }
            out.add(new Participant(a.getSpec(), a.getName()));
        }
        return out;
    }
}
