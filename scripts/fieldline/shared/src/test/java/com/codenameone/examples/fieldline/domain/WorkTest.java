/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline.domain;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkTest {
    private static final String SMILE = "\uD83D\uDE00";

    private final Job job = new Job();
    private final List<JobCheck> checks = new ArrayList<JobCheck>();
    private final List<JobPhoto> photos = new ArrayList<JobPhoto>();
    private final Signature signature = new Signature();

    private static String repeat(char c, int count) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; iter < count; iter++) {
            out.append(c);
        }
        return out.toString();
    }

    private JobCheck check(int ordinal, String result, String note) {
        JobCheck out = new JobCheck();
        out.setOrdinal(ordinal);
        out.setLabel("Filter");
        out.setResult(result);
        out.setNote(note);
        checks.add(out);
        return out;
    }

    private String seal() throws IOException {
        return Work.seal(job, checks, photos, signature);
    }

    @Test
    void theSealCoversWhatTheCustomerSaw() throws IOException {
        JobCheck check = check(0, "PASS", "");
        JobPhoto photo = new JobPhoto();
        photo.setId("p");
        photo.setData(repeat('a', 64) + ".12");
        photos.add(photo);
        signature.setPng(repeat('b', 64) + ".9");
        signature.setReportHash(seal());
        assertTrue(Work.isSealed(job, checks, photos, signature));

        photo.setDiagnosis("{}");
        assertTrue(Work.isSealed(job, checks, photos, signature));
        photo.setData(repeat('c', 64) + ".12");
        assertFalse(Work.isSealed(job, checks, photos, signature));
        photo.setData(repeat('a', 64) + ".12");
        photo.setNote("Cracked");
        assertFalse(Work.isSealed(job, checks, photos, signature));
        photo.setNote("");
        check.setLabel("Fan");
        assertFalse(Work.isSealed(job, checks, photos, signature));
        check.setLabel("Filter");
        assertTrue(Work.isSealed(job, checks, photos, signature));
    }

    @Test
    void aNoteCannotPassForTheNextLine() throws IOException {
        check(0, "PASS", "ok\ncheck=1\nlabel=6:Filter\nresult=4:FAIL\nnote=3:bad");
        String one = seal();
        checks.clear();
        check(0, "PASS", "ok");
        check(1, "FAIL", "bad");
        assertNotEquals(one, seal());
    }

    /// The hash of the first format, of an empty job.
    @Test
    void whatWasSignedBeforeStillVerifies() throws IOException {
        String text = "fieldline-report-v1\njob=\ntitle=\nsite=\ntech=\narrived=0\nnotes=\nsigner=\nat=0\nwhere=0,0\n"
                + "png=0:0";
        signature.setReportHash(com.codename1.security.Hash.toHex(
                com.codename1.security.Hash.sha256(text.getBytes("UTF-8"))));
        assertTrue(Work.isSealed(job, checks, photos, signature));
        job.setNotes("Changed");
        assertFalse(Work.isSealed(job, checks, photos, signature));
    }

    @Test
    void aTextIsNotCutThroughACharacter() {
        assertEquals(repeat('a', 499), Work.note(repeat('a', 499) + SMILE));
        assertEquals(repeat('a', 498) + SMILE, Work.note(repeat('a', 498) + SMILE + "b"));
    }

    @Test
    void theNameOfWhoSignsIsMeasuredAsItIsStored() {
        job.setStatus(Catalog.ON_SITE);
        assertNull(Work.refuseSignature(job, checks, false, repeat('a', 119) + " ", 75));
        // As it is stored: the column has no room for more, spaces or not.
        assertEquals("Who is signing?", Work.refuseSignature(job, checks, false, repeat('a', 119) + "  ", 75));
        assertEquals("Who is signing?", Work.refuseSignature(job, checks, false, "   ", 75));
        assertEquals("No signature", Work.refuseSignature(job, checks, false, "Chris", 74));
    }

    /// Its record is closed then, and the job could never be finished.
    @Test
    void aJobWithAnOpenLineIsNotSigned() {
        job.setStatus(Catalog.ON_SITE);
        JobCheck open = new JobCheck();
        open.setLabel("Filter");
        open.setResult("");
        checks.add(open);
        assertEquals("Answer every checklist line first: Filter",
                Work.refuseSignature(job, checks, false, "Chris", 100));
        open.setResult(Catalog.NA);
        assertNull(Work.refuseSignature(job, checks, false, "Chris", 100));
    }

    @Test
    void theDateLineIsNoDistance() {
        assertEquals(2.2, Work.distanceKm(0, 179.99, 0, -179.99), 0.1);
        assertEquals(2.2, Work.distanceKm(0, -179.99, 0, 179.99), 0.1);
    }
}
