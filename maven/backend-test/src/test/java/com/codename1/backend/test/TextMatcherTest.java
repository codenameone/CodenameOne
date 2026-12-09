package com.codename1.backend.test;

import static com.codename1.backend.test.TextMatcher.allOf;
import static com.codename1.backend.test.TextMatcher.anyOf;
import static com.codename1.backend.test.TextMatcher.containsString;
import static com.codename1.backend.test.TextMatcher.endsWith;
import static com.codename1.backend.test.TextMatcher.equalTo;
import static com.codename1.backend.test.TextMatcher.not;
import static com.codename1.backend.test.TextMatcher.nullValue;
import static com.codename1.backend.test.TextMatcher.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// The Hamcrest-named text matchers Spring's MockMvc takes, and the failure
/// message each overload gives.
class TextMatcherTest {
    @Test
    void eachMatcherMatchesWhatItNames() {
        assertTrue(containsString("ell").matches("hello"));
        assertFalse(containsString("x").matches("hello"));
        assertFalse(containsString("x").matches(null));
        assertTrue(startsWith("he").matches("hello"));
        assertFalse(startsWith("lo").matches("hello"));
        assertTrue(endsWith("lo").matches("hello"));
        assertTrue(equalTo("a").matches("a"));
        assertFalse(equalTo("a").matches("A"));
        assertTrue(nullValue().matches(null));
        assertFalse(nullValue().matches(""));
        assertTrue(not(containsString("x")).matches("hello"));
        assertTrue(not(containsString("x")).matches(null));
        assertTrue(allOf(containsString("h"), not(containsString("action="))).matches("<form method=\"post\">h"));
        assertFalse(allOf(containsString("h"), containsString("z")).matches("h"));
        assertTrue(anyOf(containsString("z"), containsString("h")).matches("h"));
        assertFalse(anyOf(containsString("z")).matches("h"));
    }

    @Test
    void aMismatchNamesTheExpectationAndTheValue() {
        AssertionError e = assertThrows(AssertionError.class,
                () -> TextMatcher.check("Response content", allOf(containsString("a"), not(startsWith("b"))), "bcd"));
        assertEquals("Response content: expected (a string containing \"a\" and not a string starting with \"b\")"
                + " but was \"bcd\"", e.getMessage());
        e = assertThrows(AssertionError.class, () -> TextMatcher.check("Header", containsString("a"), null));
        assertTrue(e.getMessage().endsWith("but was null"), e.getMessage());
        TextMatcher.check("Response content", containsString("c"), "bcd");
    }
}
