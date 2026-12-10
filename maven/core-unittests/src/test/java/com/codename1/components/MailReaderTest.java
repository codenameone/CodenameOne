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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import java.util.Arrays;
import java.util.Collections;

class MailReaderTest extends UITestBase {
    @FormTest
    void pageForbidsScriptAndRemoteImagesUnlessAsked() {
        String p = MailReader.page("<p>hi</p>", Collections.<Attachment>emptyList(), false);
        assertTrue(p.contains("default-src 'none'"));
        assertTrue(p.contains("img-src data:;"));
        assertFalse(p.contains("https:"));
        assertTrue(p.contains("<p>hi</p>"));
        assertTrue(MailReader.page("x", Collections.<Attachment>emptyList(), true)
                .contains("img-src data: https: http:"));
    }

    @FormTest
    void cidReferencesBecomeDataUris() {
        Attachment logo = new Attachment("logo.png", "image/png", new byte[] {1, 2, 3});
        logo.setContentId("logo@x");
        String p = MailReader.page("<img src=\"cid:logo@x\"><img src=\"CID:logo@x\">",
                Arrays.asList(logo), false);
        assertFalse(p.contains("cid:"));
        assertFalse(p.contains("CID:"));
        assertEquals(2, p.split("data:image/png;base64,AQID", -1).length - 1);
    }

    @FormTest
    void recipientsUseDisplayNamesOrAddresses() {
        assertEquals("To: Ann, bob@example.com", MailReader.recipients("To: ", Arrays.asList(
                new Participant("ann@example.com", "Ann"),
                new Participant("bob@example.com", null))));
        assertNull(MailReader.recipients("Cc: ", Collections.<Participant>emptyList()));
    }

    @FormTest
    void attachmentButtonsFireAndInlinePartsAreHidden() {
        ConversationMessage m = new ConversationMessage("1", "c",
                new Participant("ann@example.com", "Ann"), Direction.INCOMING, "body");
        m.setSubject("Report");
        m.setHtml("<img src=\"cid:i1\">");
        Attachment inline = new Attachment("i.png", "image/png", new byte[] {1});
        inline.setContentId("i1");
        Attachment pdf = new Attachment("report.pdf", "application/pdf", new byte[] {2});
        m.addAttachment(inline);
        m.addAttachment(pdf);
        MailReader r = new MailReader();
        final Attachment[] got = new Attachment[1];
        r.addAttachmentListener(e -> got[0] = r.getSelectedAttachment());
        r.setMessage(m);
        assertNull(find(r, "i.png"), "an inline image is not listed as an attachment");
        find(r, "report.pdf").released();
        assertSame(pdf, got[0]);
    }

    @FormTest
    void theSendersMetaRefreshIsInert() {
        String p = MailReader.page("<meta HTTP-EQUIV=\"refresh\" content=\"0;url=https://x\">",
                Collections.<Attachment>emptyList(), false);
        assertFalse(p.contains("HTTP-EQUIV"), p);
        assertTrue(p.contains("Content-Security-Policy"), "our own policy stays");
    }

    @FormTest
    void onlyTheFirstLoadNavigatesInsideTheReader() {
        MailReader.ExternalLinks links = new MailReader.ExternalLinks();
        assertTrue(links.shouldNavigate("about:blank"));
        assertFalse(links.shouldNavigate("file:///etc/passwd"));
        assertFalse(links.shouldNavigate("intent://scan#Intent;end"));
        assertFalse(links.shouldNavigate("myapp://pay"));
    }

    private static Button find(com.codename1.ui.Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof Button && text.equals(((Button) k).getText())) {
                return (Button) k;
            }
            if (k instanceof com.codename1.ui.Container) {
                Button b = find((com.codename1.ui.Container) k, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    @FormTest
    void theReplyBarAppearsOnlyWithAListener() {
        MailReader reader = new MailReader();
        reader.setMessage(new com.codename1.messaging.ConversationMessage("1", "c",
                new com.codename1.messaging.Participant("ann@example.com", "Ann"),
                com.codename1.messaging.Direction.INCOMING, "hi"));
        assertNull(find(reader, "Reply all"), "no listener, no buttons that do nothing");
        int[] fired = new int[1];
        reader.addReplyListener(e -> fired[0]++);
        find(reader, "Reply all").pressed();
        find(reader, "Reply all").released();
        assertEquals(1, fired[0]);
        assertEquals(MailReader.ReplyKind.REPLY_ALL, reader.getReplyKind());
    }
}
