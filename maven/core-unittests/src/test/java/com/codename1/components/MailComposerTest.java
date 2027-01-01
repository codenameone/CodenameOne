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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.mail.Address;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Participant;
import java.util.List;

class MailComposerTest extends UITestBase {
    @FormTest
    void parseListKeepsCommasInsideQuotesAndAngles() {
        List<Address> l = Address.parseList("\"Doe, Jane\" <jane@example.com>; bob@example.com,, ");
        assertEquals(2, l.size());
        assertEquals("Doe, Jane", l.get(0).getName());
        assertEquals("jane@example.com", l.get(0).getSpec());
        assertEquals("bob@example.com", l.get(1).getSpec());
        assertTrue(Address.parseList(null).isEmpty());
        List<Address> escaped = Address.parseList("\"Jane \\\"J, D\\\" Doe\" <jane@example.com>, bob@example.com");
        assertEquals(2, escaped.size(), "a comma after an escaped quote is still quoted");
        assertEquals("jane@example.com", escaped.get(0).getSpec());
    }

    @FormTest
    void typedAddressesBecomeChipsAndInvalidOnesAreKeptAsErrors() {
        MailComposer c = new MailComposer();
        ChipInput to = c.getToInput();
        to.getTextField().setText("Ann <ann@example.com>,");
        assertEquals(1, to.getValues().size());
        to.addValue("nonsense");
        assertEquals(2, to.getValues().size(), "an invalid entry stays for the user to fix");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                c::getDraft);
        assertTrue(e.getMessage().startsWith("To: "), e.getMessage());
        to.removeValue("nonsense");
        to.getTextField().setText("bob@example.com");
        Draft d = c.getDraft();
        assertEquals(2, d.getTo().size(), "text still in the field counts");
        assertEquals("Ann", d.getTo().get(0).getDisplayName());
        assertEquals("bob@example.com", d.getTo().get(1).getId());
    }

    @FormTest
    void draftCarriesFieldsAndNeedsARecipient() {
        MailComposer c = new MailComposer();
        c.getToInput().addValue("Ann <ann@example.com>");
        c.getBccInput().addValue("audit@example.com");
        c.getSubjectField().setText("Hi");
        c.getBodyArea().setText("Body");
        c.addAttachment(new Attachment("a.txt", "text/plain", new byte[] {1}));
        Draft d = c.getDraft();
        assertEquals("audit@example.com", d.getBcc().get(0).getId());
        assertEquals("Hi", d.getSubject());
        assertEquals("Body", d.getText());
        assertEquals(1, d.getAttachments().size());
        c.getToInput().clearValues();
        c.getBccInput().clearValues();
        assertThrows(IllegalArgumentException.class, c::getDraft);
    }

    private static com.codename1.ui.List<?> findList(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.List) {
                return (com.codename1.ui.List<?>) k;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.List<?> l = findList((com.codename1.ui.Container) k);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    @FormTest
    void pickingASuggestionCommitsTheWholeAddress() throws Exception {
        MailComposer c = new MailComposer();
        c.setAddressBook(java.util.Arrays.asList(new Participant("ann@example.com", "Ann Lee")));
        com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, c);
        f.show();
        flushSerialCalls();
        com.codename1.ui.AutoCompleteTextField field =
                (com.codename1.ui.AutoCompleteTextField) c.getToInput().getTextField();
        field.setText("\"Ann");
        field.showPopup();
        flushSerialCalls();
        com.codename1.ui.List<?> list = findList(f.getLayeredPane(field.getClass(), true));
        assertNotNull(list, "the suggestions popup");
        list.setSelectedIndex(0);
        // What a tap on the suggestion fires.
        java.lang.reflect.Method fire = com.codename1.ui.List.class.getDeclaredMethod("fireActionEvent");
        fire.setAccessible(true);
        fire.invoke(list);
        flushSerialCalls();
        assertEquals(java.util.Arrays.asList("\"Ann Lee\" <ann@example.com>"), c.getToInput().getValues(),
                "the picked address, not the typed prefix");
        assertEquals("", field.getText());
    }

    @FormTest
    void aCommaInsideAQuotedNameDoesNotSplitIt() {
        MailComposer c = new MailComposer();
        c.getToInput().getTextField().setText("\"Doe, Jane\" <jane@example.com>, bob@example.com,");
        assertEquals(java.util.Arrays.asList("\"Doe, Jane\" <jane@example.com>", "bob@example.com"),
                c.getToInput().getValues());
        Draft d = c.getDraft();
        assertEquals("Doe, Jane", d.getTo().get(0).getDisplayName());
    }

    @FormTest
    void aRecipientAddedToBccIsNeverHidden() {
        MailComposer c = new MailComposer();
        com.codename1.ui.Container bccRow = c.getBccInput().getParent();
        assertTrue(bccRow.isHidden());
        c.getBccInput().addValue("audit@example.com");
        assertFalse(bccRow.isHidden());
    }

    @FormTest
    void replyAllQuotesAndAddressesEveryoneButMe() {
        Participant ann = new Participant("ann@example.com", "Ann");
        Participant me = new Participant("me@example.com", "Me");
        me.setSelf(true);
        Participant cy = new Participant("cy@example.com", null);
        ConversationMessage m = new ConversationMessage("<1@x>", "c", ann, Direction.INCOMING,
                "one\ntwo <three>");
        m.setSubject("Re: Plans");
        m.addTo(me);
        m.addCc(cy);
        MailComposer c = new MailComposer();
        c.replyTo(m, true);
        assertEquals(java.util.Arrays.asList("\"Ann\" <ann@example.com>"), c.getToInput().getValues());
        assertEquals(java.util.Arrays.asList("cy@example.com"), c.getCcInput().getValues());
        assertEquals("Re: Plans", c.getSubjectField().getText());
        assertTrue(c.getBodyArea().getText().contains("Ann wrote:\n> one\n> two <three>\n"));
        assertEquals("<1@x>", c.getDraft().getReplyToId());
        assertEquals("Fwd: x", MailComposer.prefixed("Fwd: ", "x"));
    }
}
