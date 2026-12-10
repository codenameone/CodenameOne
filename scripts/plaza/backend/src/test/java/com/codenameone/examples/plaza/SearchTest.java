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
package com.codenameone.examples.plaza;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.plaza.account.Accounts;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// People search is a prefix scan of the indexed, folded display name.
@BackendTest
class SearchTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private String found(String viewer, String q) throws Exception {
        return mvc.perform(People.asMember(get("/api/people?q=" + q), viewer)).andReturn()
                .getResponse().getContentAsString();
    }

    @Test
    void aPrefixFindsAnAccountWhateverItsCaseAndWildcardsFindNothing() throws Exception {
        String viewer = People.member(accounts, "search-viewer");
        String who = People.member(accounts, "Zelda-Findable");
        assertTrue(found(viewer, "zeld").contains(who), found(viewer, "zeld"));
        assertTrue(found(viewer, "ZELDA-F").contains(who));
        assertTrue(found(viewer, "zelda-findable@").contains(who));
        assertFalse(found(viewer, "findable").contains(who));
        assertEquals("[]", found(viewer, "%25").trim());
        assertEquals("[]", found(viewer, "_").trim());
    }
}
