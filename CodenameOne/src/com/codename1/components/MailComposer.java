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
import com.codename1.ui.AutoCompleteTextField;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.List;

/// Writes an email: recipients as chips, a subject, a rich text body and the
/// attachments, producing a [Draft] for [com.codename1.messaging.MessagingAccount#send].
///
/// Each address field is a [ChipInput]: an address the user types or picks
/// from the suggestions becomes a chip showing the person's name and avatar,
/// and one that is not a valid address is marked as an error.
/// [#setAddressBook(List)] supplies the suggestions, for instance the
/// participants of the account's conversations. Cc and Bcc stay folded until
/// the user asks for them or a reply fills them.
///
/// [#replyTo(ConversationMessage, boolean)] and
/// [#forward(ConversationMessage)] fill the composer from a received message,
/// quoting it.
///
/// ```java
/// void compose(Form form, MessagingAccount account, Conversation thread) {
///     MailComposer composer = new MailComposer();
///     composer.addSendListener(e -> account.send(thread, composer.getDraft()));
///     composer.addAttachListener(e -> {
///         // let the user pick a file, then composer.addAttachment(...)
///     });
///     form.add(BorderLayout.CENTER, composer);
/// }
/// ```
///
/// UIIDs: `MailComposer`, `MailComposerField`, `MailComposerLabel`,
/// `MailComposerBody`, `MailComposerRow`, `MailComposerBar`,
/// `MailComposerTool`, `MailComposerSend`; recipients and attachments use the `Chip` UIIDs, and an
/// invalid address `ChipError` when the theme defines it.
public class MailComposer extends Container {
    private final DefaultListModel<String> book = new DefaultListModel<String>();
    private final AddressInput to = new AddressInput(book);
    private final AddressInput cc = new AddressInput(book);
    private final AddressInput bcc = new AddressInput(book);
    private final TextField subject = new TextField("", null, 30, TextArea.ANY);
    private final TextArea body = new TextArea(8, 40);
    private final Container ccRow;
    private final Container bccRow;
    private final Button ccToggle = new Button("Cc/Bcc", "MailComposerLabel");
    private final Container attachmentRow = new Container(new FlowLayout());
    private final List<Attachment> attachments = new ArrayList<Attachment>();
    private final EventDispatcher sendListeners = new EventDispatcher();
    private final EventDispatcher attachListeners = new EventDispatcher();
    private String replyToId;
    private String threadId;

    /// An empty composer.
    public MailComposer() {
        super(new BorderLayout());
        setUIID("MailComposer");
        subject.setUIID("MailComposerField");
        body.setUIID("MailComposerBody");
        body.setGrowByContent(true);
        body.setHint("Message");
        // Every label is as wide as the widest, so the fields start in one column.
        Label[] labels = {new Label("To", "MailComposerLabel"), new Label("Cc", "MailComposerLabel"),
            new Label("Bcc", "MailComposerLabel"), new Label("Subject", "MailComposerLabel")};
        Component.setSameWidth(labels);
        Container toRow = row(labels[0], to);
        toRow.add(BorderLayout.EAST, ccToggle);
        ccRow = row(labels[1], cc);
        bccRow = row(labels[2], bcc);
        ccRow.setHidden(true);
        bccRow.setHidden(true);
        ccToggle.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                showCopies();
                cc.getTextField().startEditingAsync();
            }
        });
        // A recipient is never hidden: an app or a paste that fills Cc or Bcc
        // unfolds them, so nobody is copied without the user seeing it.
        ActionListener unfold = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (!cc.getValues().isEmpty() || !bcc.getValues().isEmpty()) {
                    showCopies();
                }
            }
        };
        cc.addActionListener(unfold);
        bcc.addActionListener(unfold);
        Container header = BoxLayout.encloseY(toRow, ccRow, bccRow, row(labels[3], subject));
        header.setUIID("MailComposerHeader");
        attachmentRow.setUIID("Container");
        Container center = BoxLayout.encloseY(body);
        center.setScrollableY(true);
        add(BorderLayout.NORTH, header);
        add(BorderLayout.CENTER, center);
        // The attachments stay in view above the bar, however long the body.
        add(BorderLayout.SOUTH, BoxLayout.encloseY(attachmentRow, bar()));
    }

    private Container bar() {
        Container tools = new Container(new FlowLayout());
        tools.add(tool(FontImage.MATERIAL_ATTACH_FILE, "Attach", new Runnable() {
            @Override
            public void run() {
                attachListeners.fireActionEvent(new ActionEvent(MailComposer.this));
            }
        }));
        Button send = new Button("Send", "MailComposerSend");
        FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND);
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                sendListeners.fireActionEvent(new ActionEvent(MailComposer.this));
            }
        });
        Container bar = new Container(new BorderLayout());
        bar.setUIID("MailComposerBar");
        bar.add(BorderLayout.CENTER, tools);
        bar.add(BorderLayout.EAST, send);
        return bar;
    }

    private static Button tool(char icon, String name, final Runnable action) {
        Button b = new Button("", "MailComposerTool");
        FontImage.setMaterialIcon(b, icon);
        b.setAccessibilityText(name);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                action.run();
            }
        });
        return b;
    }

    private static Container row(Label label, Component field) {
        Container c = new Container(new BorderLayout());
        c.setUIID("MailComposerRow");
        // On the first line of a row that wraps chips onto several.
        c.add(BorderLayout.WEST, BorderLayout.north(label));
        c.add(BorderLayout.CENTER, field);
        return c;
    }

    private void showCopies() {
        ccRow.setHidden(false);
        bccRow.setHidden(false);
        ccToggle.setHidden(true);
        revalidateLater();
    }

    /// Listens for the Send button. Call [#getDraft()] in the
    /// listener to get what to send.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener; the event's source is this composer
    public void addSendListener(ActionListener l) {
        sendListeners.addListener(l);
    }

    /// Stops listening for the Send button.
    ///
    /// #### Parameters
    ///
    /// - `l`: a listener added before
    public void removeSendListener(ActionListener l) {
        sendListeners.removeListener(l);
    }

    /// Listens for the attach button. The composer picks no files itself: the
    /// listener chooses one, from the gallery or the file system, and passes
    /// it to [#addAttachment(Attachment)].
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener; the event's source is this composer
    public void addAttachListener(ActionListener l) {
        attachListeners.addListener(l);
    }

    /// Stops listening for the attach button.
    ///
    /// #### Parameters
    ///
    /// - `l`: a listener added before
    public void removeAttachListener(ActionListener l) {
        attachListeners.removeListener(l);
    }

    /// The people suggested as the user types an address: the account's
    /// contacts, or the participants of its conversations. Nothing is read
    /// from the device's address book, which would ask for a permission.
    ///
    /// #### Parameters
    ///
    /// - `people`: the suggestions; ids are email addresses
    public void setAddressBook(List<Participant> people) {
        book.removeAll();
        if (people != null) {
            for (Participant p : people) {
                book.addItem(format(p));
            }
        }
    }

    /// The To recipients' chip input.
    ///
    /// #### Returns
    ///
    /// the input; its values are addresses such as `"Ann" <ann@example.com>`
    public ChipInput getToInput() {
        return to;
    }

    /// The Cc recipients' chip input.
    ///
    /// #### Returns
    ///
    /// the input
    public ChipInput getCcInput() {
        return cc;
    }

    /// The Bcc recipients' chip input.
    ///
    /// #### Returns
    ///
    /// the input
    public ChipInput getBccInput() {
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

    /// Adds an attachment, shown as a chip the user can remove.
    ///
    /// #### Parameters
    ///
    /// - `a`: the attachment
    public void addAttachment(final Attachment a) {
        attachments.add(a);
        final Chip chip = new Chip(a.getName() == null ? "attachment" : a.getName())
                .setRemovable(true);
        chip.setUIID("MailAttachment");
        FontImage.setMaterialIcon(chip.getTextLabel(), iconFor(a.getMimeType()));
        chip.addRemoveListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                attachments.remove(a);
                attachmentRow.removeComponent(chip);
                revalidateLater();
            }
        });
        attachmentRow.add(chip);
        revalidateLater();
    }

    static char iconFor(String mimeType) {
        String t = mimeType == null ? "" : mimeType;
        if (t.regionMatches(true, 0, "image/", 0, 6)) {
            return FontImage.MATERIAL_IMAGE;
        }
        if (t.equalsIgnoreCase("application/pdf")) {
            return FontImage.MATERIAL_PICTURE_AS_PDF;
        }
        return FontImage.MATERIAL_INSERT_DRIVE_FILE;
    }

    /// The attachments added so far.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Attachment> getAttachments() {
        return new ArrayList<Attachment>(attachments);
    }

    /// Fills the composer to reply to `m`: the sender (and with `all` the
    /// other recipients, in Cc), a "Re:" subject, the original quoted, and
    /// the threading headers.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message replied to
    ///
    /// - `all`: true to reply to everyone on it
    public void replyTo(ConversationMessage m, boolean all) {
        List<Participant> recipients = new ArrayList<Participant>();
        if (m.getSender() != null) {
            recipients.add(m.getSender());
        }
        to.clearValues();
        for (Participant p : recipients) {
            to.addValue(format(p));
        }
        if (all) {
            List<Participant> rest = new ArrayList<Participant>();
            addOthers(rest, m.getTo(), recipients);
            addOthers(rest, m.getCc(), recipients);
            cc.clearValues();
            for (Participant p : rest) {
                cc.addValue(format(p));
            }
            if (!rest.isEmpty()) {
                showCopies();
            }
        }
        subject.setText(prefixed("Re: ", m.getSubject()));
        body.setText("\n\n" + quote(m));
        replyToId = m.getId();
        threadId = m.getThreadId();
    }

    /// Fills the composer to forward `m`: a "Fwd:" subject, the original
    /// quoted, and its attachments.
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

    /// The text a reply or forward of `m` quotes: "Name wrote:" and every
    /// line of the original prefixed with "> ".
    ///
    /// #### Parameters
    ///
    /// - `m`: the message quoted
    ///
    /// #### Returns
    ///
    /// the quote, ending in a newline
    public static String quote(ConversationMessage m) {
        StringBuilder sb = new StringBuilder();
        String who = m.getSender() == null ? null : m.getSender().getDisplayName();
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

    static String format(Participant p) {
        String n = p.getDisplayName();
        if (n != null && n.length() > 0 && !n.equals(p.getId())) {
            return '"' + n.replace("\"", "") + "\" <" + p.getId() + '>';
        }
        return p.getId();
    }

    /// Builds the draft from what the user entered. Text still typed in an
    /// address field counts as a recipient.
    ///
    /// #### Returns
    ///
    /// the draft
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: naming the field, when an address is not
    ///   valid or there is no recipient at all
    public Draft getDraft() {
        to.commit();
        cc.commit();
        bcc.commit();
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

    private static List<Participant> participants(String name, ChipInput input) {
        List<Participant> out = new ArrayList<Participant>();
        for (String v : input.getValues()) {
            Address a = parse(v);
            if (a == null) {
                throw new IllegalArgumentException(name + ": \"" + v + "\" is not an email address");
            }
            out.add(new Participant(a.getSpec(), a.getName()));
        }
        return out;
    }

    /// The address in `value`, or null when it is not one.
    static Address parse(String value) {
        Address a;
        try {
            a = Address.parse(value);
        } catch (IllegalArgumentException err) {
            return null;
        }
        return Address.isValid(a.getSpec()) ? a : null;
    }

    /// A chip input for addresses: suggestions from the address book, and
    /// chips that show the person rather than the raw address.
    static final class AddressInput extends ChipInput {
        AddressInput(DefaultListModel<String> book) {
            super(new AutoCompleteTextField(book));
            getTextField().setUIID("MailComposerField");
            getTextField().setConstraint(TextArea.EMAILADDR);
            // Narrow, so an empty field sits after the last chip instead of
            // taking a line of its own; the text scrolls as it grows.
            getTextField().setColumns(5);
            // Not a space: a display name has spaces ("Ann Lee <ann@example.com>").
            setSeparators(",;");
        }

        @Override
        protected boolean isSeparatorAt(String text, int index) {
            if (!super.isSeparatorAt(text, index)) {
                return false;
            }
            // Not inside a quoted name ("Doe, Jane") or an angle address.
            boolean quoted = false;
            int angle = 0;
            int i = 0;
            while (i < index) {
                char c = text.charAt(i++);
                if (c == '\\' && quoted) {
                    // An escaped character inside quotes, skipped with it.
                    i++;
                } else if (c == '"') {
                    quoted = !quoted;
                } else if (!quoted && c == '<') {
                    angle++;
                } else if (!quoted && c == '>' && angle > 0) {
                    angle--;
                }
            }
            return !quoted && angle == 0;
        }

        @Override
        protected Chip createChip(String value) {
            Address a = parse(value);
            String name = a == null ? value : a.getName() != null && a.getName().length() > 0
                    ? a.getName() : a.getSpec();
            Chip chip = super.createChip(value);
            chip.setText(name);
            if (a == null) {
                // Kept, so the user sees what to fix, and marked as an error.
                if (getUIManager().isThemeStyleDefined("ChipError")) {
                    chip.setUIID("ChipError");
                    chip.getTextLabel().getAllStyles().setFgColor(chip.getStyle().getFgColor());
                } else {
                    Style s = chip.getAllStyles();
                    s.setBgColor(0xfde7e9);
                    chip.getTextLabel().getAllStyles().setFgColor(0xb3261e);
                }
                FontImage.setMaterialIcon(chip.getTextLabel(), FontImage.MATERIAL_ERROR_OUTLINE);
            } else {
                Avatar avatar = new Avatar(name, null);
                avatar.setSize(3.5f);
                chip.add(BorderLayout.WEST, avatar);
            }
            return chip;
        }
    }
}
