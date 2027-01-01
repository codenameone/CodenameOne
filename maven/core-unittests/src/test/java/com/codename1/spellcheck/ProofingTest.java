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
package com.codename1.spellcheck;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Hunspell dictionaries, the spell and grammar checkers, and proofing in `DocumentView`.
class ProofingTest extends UITestBase {
    static final String AFF = "SET UTF-8\nTRY esianrtolcdugmphbyfvkwz\n"
            + "SFX S Y 1\nSFX S 0 s .\n"
            + "SFX D Y 2\nSFX D 0 ed [^e]\nSFX D 0 d e\n"
            + "PFX U Y 1\nPFX U 0 un .\n"
            + "REP 1\nREP f ph\nMAP 1\nMAP e\u00e9\nFORBIDDENWORD !\n";
    static final String DIC = "9\nhello/S\nworld/S\nwalk/DSU\nlike/DU\ncaf\u00e9\nParis\n"
            + "phone/S\nwrong/S\nwrongs/!\nsee\n";

    static HunspellDictionary dict() throws Exception {
        return HunspellDictionary.fromBytes(AFF.getBytes("UTF-8"), DIC.getBytes("UTF-8"));
    }

    @Test
    void checksRootsAffixesCaseAndForbiddenWords() throws Exception {
        HunspellDictionary d = dict();
        assertEquals(10, d.size());
        assertTrue(d.check("hello"));
        assertTrue(d.check("hellos"));
        assertTrue(d.check("walked"));
        assertTrue(d.check("liked"));
        assertTrue(d.check("unwalked"));
        assertTrue(d.check("Hello"));
        assertTrue(d.check("PARIS"));
        assertFalse(d.check("paris"));
        assertTrue(d.check("wrong"));
        assertFalse(d.check("wrongs"));
        assertFalse(d.check("helo"));
    }

    @Test
    void suggestsByTypoRepMapAndCase() throws Exception {
        HunspellDictionary d = dict();
        assertTrue(d.suggest("helo", 5).contains("hello"));
        assertEquals("World", d.suggest("Wrold", 5).get(0));
        assertTrue(d.suggest("fone", 5).contains("phone"));
        assertEquals("caf\u00e9", d.suggest("cafe", 5).get(0));
        assertEquals("hello world", d.suggest("helloworld", 5).get(0));
    }

    @Test
    void spellCheckerSkipsWhatIsNotAWord() throws Exception {
        SpellChecker s = SpellChecker.create(dict());
        assertTrue(s.isCorrect("NASA"));
        assertTrue(s.isCorrect("x"));
        assertTrue(s.isCorrect("abc123"));
        assertTrue(s.isCorrect("hello-world"));
        assertTrue(s.isCorrect("world's"));
        assertFalse(s.isCorrect("codenameone"));
        s.addWord("Codenameone");
        assertTrue(s.isCorrect("codenameone"));
        assertEquals("Codenameone", s.suggest("Codenameon", 3).get(0));
        s.ignore("zork");
        assertTrue(s.isCorrect("zork"));
        String text = "Hello wrold, see http://foo.bar and me@x.com";
        List<ProofIssue> issues = s.check(text);
        assertEquals(2, issues.size(), issues.toString());
        assertEquals("wrold", text.substring(issues.get(0).start, issues.get(0).end));
        assertEquals("and", text.substring(issues.get(1).start, issues.get(1).end));
        assertNull(SpellChecker.platform("en_US"));
    }

    @Test
    void grammarRules() {
        String text = "this is is an test.  ok , fine a apple";
        List<ProofIssue> issues = GrammarChecker.english().check(text);
        List<String> found = new ArrayList<String>();
        for (ProofIssue i : issues) {
            found.add(text.substring(i.start, i.end) + "->" + i.suggestions.get(0));
        }
        assertTrue(found.containsAll(Arrays.asList("is is->is", "an->a", "a->an", "this->This",
                "ok->Ok", "  -> ", " ,->,")), found.toString());
        assertEquals(7, issues.size(), found.toString());
        assertTrue(GrammarChecker.english().check("An hour and a unicorn. A user.").isEmpty());
    }

    @Test
    void forLanguageReadsTheDictionaryTheBuildAdded() {
        SpellChecker s = SpellChecker.forLanguage("xx-TEST");
        assertNotNull(s);
        assertTrue(s.isCorrect("hellos"));
        assertFalse(s.isCorrect("helo"));
        // each call gets its own checker: words added in one editor stay there
        SpellChecker other = SpellChecker.forLanguage("xx_TEST");
        assertNotSame(s, other);
        s.addWord("helo");
        assertTrue(s.isCorrect("helo"));
        assertFalse(other.isCorrect("helo"));
        assertEquals(Arrays.asList("xx_TEST"), SpellChecker.getBundledLanguages());
        assertNull(SpellChecker.forLanguage("zz_NONE"));
    }

    /// A device names its language without a region (L10NManager.getLanguage() is "en" on
    /// Android, iOS and in a browser) and a build bundles regional dictionaries ("en_US"), so
    /// asking for the device's language found nothing and no misspelling was ever marked.
    @Test
    void aLanguageWithoutItsRegionFindsTheBundledDictionaryOfThatLanguage() {
        SpellChecker bare = SpellChecker.forLanguage("xx");
        assertNotNull(bare, "the device's bare language reads the regional dictionary the build added");
        assertTrue(bare.isCorrect("hellos"));
        assertFalse(bare.isCorrect("helo"));
        SpellChecker otherRegion = SpellChecker.forLanguage("xx-OTHER");
        assertNotNull(otherRegion, "another region of the language reads it too, rather than nothing");
        assertTrue(otherRegion.isCorrect("hellos"));
        assertNull(SpellChecker.forLanguage("zz"), "a language with no dictionary still has none");
        assertNull(SpellChecker.forLanguage("x"), "a prefix of a language is not that language");
        assertNull(SpellChecker.forLanguage(""));
    }

    // "caf\u00e9" and "na\u00efve" were marked as misspelled: the English lists hold "cafe" and
    // "naive", and an accented spelling of a borrowed word is a correct variant there. Where a
    // dictionary's letters are plain Latin, an accented word is known when its plain form is;
    // a language that writes accents itself keeps telling them apart.
    @Test
    void anAccentedSpellingOfAKnownEnglishWordIsCorrect() throws Exception {
        String dic = "3\ncafe/S\nnaive\nresume/S\n";
        SpellChecker english = SpellChecker.create(HunspellDictionary.fromBytes(
                "SET UTF-8\nTRY esianrtolcdugmphbyfvkwz\nSFX S Y 1\nSFX S 0 s .\n".getBytes("UTF-8"),
                dic.getBytes("UTF-8")));
        assertTrue(english.isCorrect("caf\u00e9"));
        assertTrue(english.isCorrect("caf\u00e9s"), "with its suffix");
        assertTrue(english.isCorrect("Caf\u00e9"), "capitalised");
        assertTrue(english.isCorrect("na\u00efve"));
        assertTrue(english.isCorrect("r\u00e9sum\u00e9"));
        assertTrue(english.isCorrect("cafe\u0301"), "with a combining accent");
        assertFalse(english.isCorrect("caf\u00e9x"), "an accent does not excuse a misspelling");
        SpellChecker accented = SpellChecker.create(HunspellDictionary.fromBytes(
                "SET UTF-8\nTRY esianrtolcdugmphbyfvkwz\u00e9\u00e8\n".getBytes("UTF-8"), dic.getBytes("UTF-8")));
        assertFalse(accented.isCorrect("caf\u00e9"), "a language with accents of its own tells them apart");
    }

    @Test
    void anAccentedSpellingTheListForbidsIsWrong() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                "SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\n".getBytes("UTF-8"),
                "3\ncafe\ncaf\u00e9/!\nnaive\n".getBytes("UTF-8")));
        assertFalse(c.isCorrect("caf\u00e9"));
        assertFalse(c.isCorrect("cafe\u0301"), "nor with the accent as a character of its own");
        assertTrue(c.isCorrect("nai\u0308ve"));
        assertTrue(c.isCorrect("na\u00efve"), "one it does not list is a variant");
    }

    @Test
    void aFormOfAForbiddenSpellingIsWrongToo() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                ("SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nPFX R Y 1\nPFX R 0 re .\n"
                        + "SFX S Y 1\nSFX S 0 s/T .\nSFX T Y 1\nSFX T 0 x .\n").getBytes("UTF-8"),
                "3\ncafe/RS\ncaf\u00e9/RS!\nnaive/S\n".getBytes("UTF-8")));
        assertTrue(c.isCorrect("cafes"));
        assertFalse(c.isCorrect("caf\u00e9s"));
        assertFalse(c.isCorrect("recaf\u00e9"));
        assertFalse(c.isCorrect("recaf\u00e9s"));
        assertTrue(c.isCorrect("cafesx"));
        assertFalse(c.isCorrect("caf\u00e9sx"), "nor with a suffix on the suffix");
        assertTrue(c.isCorrect("na\u00efves"));
    }

    @Test
    void anAccentAfterItsLetterIsComposed() {
        assertEquals("\u00c0\u00e9\u00ee\u00f1\u00fc\u00e5\u00c7\u00fd\u00ff",
                SpellChecker.composed("A\u0300e\u0301i\u0302n\u0303u\u0308a\u030aC\u0327y\u0301y\u0308"));
        assertEquals("b\u0301 plain", SpellChecker.composed("b\u0301 plain"), "no such letter");
    }

    @Test
    void aCapitalOrACompoundDoesNotHideAForbiddenSpelling() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                ("SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nCOMPOUNDFLAG C\nCOMPOUNDMIN 3\n")
                        .getBytes("UTF-8"),
                "6\nCafe\nCaf\u00e9/!\ncafe/C\ncaf\u00e9/C!\nman/C\nnaive/C\n".getBytes("UTF-8")));
        assertFalse(c.isCorrect("Caf\u00c9"));
        assertTrue(c.isCorrect("cafeman"));
        assertFalse(c.isCorrect("caf\u00e9man"));
        assertTrue(c.isCorrect("na\u00efveman"), "no part of it is forbidden");
    }

    private static SpellChecker english(String words) throws Exception {
        return SpellChecker.create(HunspellDictionary.fromBytes(
                "SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nCOMPOUNDFLAG C\nCOMPOUNDMIN 3\n"
                        .getBytes("UTF-8"), words.getBytes("UTF-8")));
    }

    @Test
    void aCompoundIsForbiddenOnlyByAPartOfIt() throws Exception {
        SpellChecker c = english("5\ncafe/C\ncaf\u00e9/C\nman/C\nbad/!\nold/C!\n");
        assertTrue(c.isCorrect("caf\u00e9man"));
        assertTrue(c.isCorrect("cafe\u0301man"), "the same word with the accent as a character of its own");
        assertTrue(c.isCorrect("cafemanman"));
        assertFalse(c.isCorrect("cafeold"));
        assertFalse(c.isCorrect("oldmancafe"));
    }

    @Test
    void aCompoundOfOneRepeatedPartIsLookedAtOnce() throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            b.append("aaa");
        }
        // Each way to divide it was tried: 2^39 of them, so with that this never ends.
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> {
            SpellChecker allowed = english("2\naaa/C\naaaaaa/C\n");
            assertFalse(allowed.isCorrect(b + "x"));
            assertTrue(allowed.isCorrect(b.toString()));
            SpellChecker forbidden = english("2\naaa/C!\naaaaaa/C!\n");
            assertFalse(forbidden.isCorrect(b + "x"));
            assertFalse(forbidden.isCorrect(b + "\u00e9"));
            // the plain spelling is a word here, so the accented one is looked at for a forbidden part
            SpellChecker mixed = english("3\naaa/C!\naaaaaa/C\neaa/C\n");
            assertTrue(mixed.isCorrect(b + "eaa"));
            assertTrue(mixed.isCorrect(b + "\u00e9aa"));
        });
    }

    @Test
    void aFormOfAForbiddenWordIsNoPartOfACompound() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                ("SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nCOMPOUNDFLAG C\nSFX S Y 1\nSFX S 0 s .\n")
                        .getBytes("UTF-8"), "4\ncafe/CS\ncaf\u00e9/CS!\nman/C\nnaive/CS\n".getBytes("UTF-8")));
        assertTrue(c.isCorrect("cafesman"));
        assertFalse(c.isCorrect("caf\u00e9sman"));
        assertFalse(c.isCorrect("mancaf\u00e9s"));
        assertTrue(c.isCorrect("na\u00efvesman"), "no word it forbids");
    }

    @Test
    void aSpellingForbiddenWithItsAccentApartIsWrong() throws Exception {
        SpellChecker c = english("3\ncafe\ncafe\u0301/!\nnaive\n");
        assertFalse(c.isCorrect("cafe\u0301"));
        assertTrue(c.isCorrect("nai\u0308ve"));
    }

    @Test
    void aWordListedWholeIsNoCompoundOfAForbiddenPart() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                ("SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nCOMPOUNDFLAG C\nCOMPOUNDMIN 3\n"
                        + "SFX S Y 1\nSFX S 0 s .\n").getBytes("UTF-8"),
                "4\ncaf\u00e9/CS!\nman/C\ncaf\u00e9sman\ncafesman\n".getBytes("UTF-8")));
        assertTrue(c.isCorrect("caf\u00e9sman"));
        assertTrue(c.isCorrect("cafe\u0301sman"), "the same word with the accent as a character of its own");
        assertFalse(c.isCorrect("caf\u00e9man"));
    }

    @Test
    void aCompoundOfAllowedPartsIsRightHoweverItsAccentIsWritten() throws Exception {
        SpellChecker c = SpellChecker.create(HunspellDictionary.fromBytes(
                "SET UTF-8\nTRY abcdefghijklmnopqrstuvwxyz\nFORBIDDENWORD !\nCOMPOUNDFLAG C\nCOMPOUNDMIN 3\n".getBytes("UTF-8"),
                "6\ncaf/C\n\u00e9man/C\ncaf\u00e9/C!\nman/C\ncafe/C\neman/C\n".getBytes("UTF-8")));
        assertTrue(c.isCorrect("caf\u00e9man"));
        assertTrue(c.isCorrect("cafe\u0301man"));
    }
}
