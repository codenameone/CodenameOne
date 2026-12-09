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

    @FormTest
    void addressBookFeedsSuggestions() {
        MailComposer c = new MailComposer();
        c.setAddressBook(java.util.Arrays.asList(new Participant("ann@example.com", "Ann")));
        assertTrue(c.getToInput().getTextField() instanceof com.codename1.ui.AutoCompleteTextField);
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
