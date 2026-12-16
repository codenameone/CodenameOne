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
package com.codenameone.office.crash;

import com.codename1.crash.PiiScrubber;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The office scrubber masks what an office suite's exceptions carry -- paths, file names,
/// document titles, accounts, servers -- and leaves stack frames readable.
public class OfficeCrashScrubberTest {
    private final OfficeCrashScrubber s = new OfficeCrashScrubber((List<String> out) -> {
        out.add("Board minutes");
        out.add("jane.doe@example.com");
        out.add("jdoe");
        out.add(null);
        out.add("ab");
        out.add(OfficeCrashScrubber.hostOf("wss://user@office.acme.example:8443/ws/doc"));
    });

    @Test
    public void pathsAndFileNamesAreMasked() {
        String m = s.scrubMessage("java.io.FileNotFoundException: /Users/jdoe/Documents/Q3 plan.docx "
                + "(No such file or directory)");
        assertFalse(m.contains("Users") || m.contains("Q3") || m.contains("plan"), m);
        assertTrue(m.contains("[path]") && m.contains("(No such file or directory)"), m);
        assertEquals("cannot open [path]", s.scrubMessage("cannot open C:\\Users\\Jane\\Desktop\\x.xlsx"));
        assertEquals("cannot open [path]", s.scrubMessage("cannot open ~/notes.md"));
        assertEquals("open [path] failed", s.scrubMessage("open file:///home/jane/a.odt failed"));
        assertEquals("bad zip in [file].", s.scrubMessage("bad zip in salaries.xlsx."));
        assertEquals("rename to \"[path]\"", s.scrubMessage("rename to \"/tmp/my folder/a b\""));
        assertEquals("parse \"[file]\" at 3", s.scrubMessage("parse \"Annual report 2026.pptx\" at 3"));
    }

    @Test
    public void titlesUsersEmailsAndServersAreMasked() {
        String m = s.scrubMessage("Saving Board minutes for jane.doe@example.com to "
                + "https://office.example.com/api/doc?id=4 failed; relay wss://relay.example.com/ws/doc down; "
                + "user jdoe, colleague bob.smith@corp.example");
        assertFalse(m.contains("Board") || m.contains("jane") || m.contains("example.com")
                || m.contains("jdoe") || m.contains("bob"), m);
        assertTrue(m.contains("[private]") && m.contains("[url]") && m.contains("[email]"), m);
        // a secret is a whole word: "ab" is too short to mask, and "jdoe" leaves "jdoes" alone
        assertEquals("tab jdoes", s.scrubMessage("tab jdoes"));
        // core's digit masking still applies after ours
        assertEquals("id [num]", s.scrubMessage("id 12345678"));
    }

    @Test
    public void aServerNamedWithoutItsSchemeIsMasked() {
        assertEquals("office.acme.example", OfficeCrashScrubber.hostOf("wss://user@office.acme.example:8443/ws"));
        String m = s.scrubMessage("java.net.UnknownHostException: office.acme.example");
        assertEquals("java.net.UnknownHostException: [private]", m);
        m = s.scrubMessage("Failed to connect to office.acme.example/10.0.0.5:443");
        assertFalse(m.contains("acme") || m.contains("10.0.0.5"), m);
    }

    @Test
    public void framesStayReadableAndTheRawStackIsMasked() {
        String raw = "java.lang.IllegalStateException: Board minutes at /Users/jdoe/a.key\n"
                + "\tat com.codenameone.office.OfficeApp.lambda$open$3(OfficeApp.java:136)\n"
                + "\tat com.codename1.ui.Display.edtLoopImpl(Display.java:1200)\n";
        String out = s.scrubRawStack(raw);
        assertTrue(out.contains("OfficeApp.lambda$open$3(OfficeApp.java:136)"), out);
        assertTrue(out.contains("Display.edtLoopImpl(Display.java:1200)"), out);
        assertFalse(out.contains("Board") || out.contains("jdoe"), out);
        assertEquals("open", s.scrubFrame("com.codenameone.office.OfficeApp", "open"));
        assertEquals("[path]", s.scrubFrame("Synthetic", "/Users/jdoe/x.docx"));
        // the core scrubber kept the title, the path and the account: that is what this one adds
        String core = new PiiScrubber().scrubMessage("Board minutes at /Users/jdoe/a.key");
        assertTrue(core.contains("Board") && core.contains("/Users/jdoe"), core);
    }
}
