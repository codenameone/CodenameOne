/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

package java.lang;

import java.util.Arrays;

/**
 * The Character class wraps a value of the primitive type char in an object. An object of type Character contains a single field whose type is char.
 * In addition, this class provides several methods for determining the type of a character and converting characters from uppercase to lowercase and vice versa.
 * Character information is based on the Unicode Standard, version 3.0. However, in order to reduce footprint, by default the character property and case conversion operations in CLDC are available only for the ISO Latin-1 range of characters. Other Unicode character blocks can be supported as necessary.
 * Since: JDK1.0, CLDC 1.0
 */
public final class Character implements Comparable<Character>, java.io.Serializable {
    /**
     * The maximum radix available for conversion to and from Strings.
     * See Also:Integer.toString(int, int), Integer.valueOf(java.lang.String), Constant Field Values
     */
    public static final int MAX_RADIX=36;

    /**
     * The constant value of this field is the largest value of type char.
     * Since: JDK1.0.2 See Also:Constant Field Values
     */
    public static final char MAX_VALUE=(char)65535;

    /**
     * The minimum radix available for conversion to and from Strings.
     * See Also:Integer.toString(int, int), Integer.valueOf(java.lang.String), Constant Field Values
     */
    public static final int MIN_RADIX=2;

    /**
     * The constant value of this field is the smallest value of type char.
     * Since: JDK1.0.2 See Also:Constant Field Values
     */
    public static final char MIN_VALUE=(char)0;
    
    
    /**
     * <p>
     * Minimum value of a high surrogate or leading surrogate unit in UTF-16
     * encoding - <code>'\uD800'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MIN_HIGH_SURROGATE = '\uD800';

    /**
     * <p>
     * Maximum value of a high surrogate or leading surrogate unit in UTF-16
     * encoding - <code>'\uDBFF'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MAX_HIGH_SURROGATE = '\uDBFF';

    /**
     * <p>
     * Minimum value of a low surrogate or trailing surrogate unit in UTF-16
     * encoding - <code>'\uDC00'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MIN_LOW_SURROGATE = '\uDC00';

    /**
     * Maximum value of a low surrogate or trailing surrogate unit in UTF-16
     * encoding - <code>'\uDFFF'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MAX_LOW_SURROGATE = '\uDFFF';

    /**
     * <p>
     * Minimum value of a surrogate unit in UTF-16 encoding - <code>'\uD800'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MIN_SURROGATE = '\uD800';

    /**
     * <p>
     * Maximum value of a surrogate unit in UTF-16 encoding - <code>'\uDFFF'</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final char MAX_SURROGATE = '\uDFFF';

    /**
     * <p>
     * Minimum value of a supplementary code point - <code>U+010000</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final int MIN_SUPPLEMENTARY_CODE_POINT = 0x10000;

    /**
     * <p>
     * Minimum code point value - <code>U+0000</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final int MIN_CODE_POINT = 0x000000;

    /**
     * <p>
     * Maximum code point value - <code>U+10FFFF</code>.
     * </p>
     * 
     * @since 1.5
     */
    public static final int MAX_CODE_POINT = 0x10FFFF;

    /**
     * <p>
     * Constant for the number of bits to represent a <code>char</code> in
     * two's compliment form.
     * </p>
     * 
     * @since 1.5
     */
    public static final int SIZE = 16;
    
    //public static final int MIN_RADIX = 2;
    //public static final int MAX_RADIX = 36;
    //public static final char MIN_VALUE = '\0';
    //public static final char MAX_VALUE = '\uFFFF';
    public static final Class<Character> TYPE = char.class;
    public static final byte UNASSIGNED = 0;
    public static final byte UPPERCASE_LETTER = 1;
    public static final byte LOWERCASE_LETTER = 2;
    public static final byte TITLECASE_LETTER = 3;
    public static final byte MODIFIER_LETTER = 4;
    public static final byte OTHER_LETTER = 5;
    public static final byte NON_SPACING_MARK = 6;
    public static final byte ENCLOSING_MARK = 7;
    public static final byte COMBINING_SPACING_MARK = 8;
    public static final byte DECIMAL_DIGIT_NUMBER = 9;
    public static final byte LETTER_NUMBER = 10;
    public static final byte OTHER_NUMBER = 11;
    public static final byte SPACE_SEPARATOR = 12;
    public static final byte LINE_SEPARATOR = 13;
    public static final byte PARAGRAPH_SEPARATOR = 14;
    public static final byte CONTROL = 15;
    public static final byte FORMAT = 16;
    public static final byte PRIVATE_USE = 17;
    public static final byte SURROGATE = 19;
    public static final byte DASH_PUNCTUATION = 20;
    public static final byte START_PUNCTUATION = 21;
    public static final byte END_PUNCTUATION = 22;
    public static final byte CONNECTOR_PUNCTUATION = 23;
    public static final byte OTHER_PUNCTUATION = 24;
    public static final byte MATH_SYMBOL = 25;
    public static final byte CURRENCY_SYMBOL = 26;
    public static final byte MODIFIER_SYMBOL = 27;
    public static final byte OTHER_SYMBOL = 28;
    public static final byte INITIAL_QUOTE_PUNCTUATION = 29;
    public static final byte FINAL_QUOTE_PUNCTUATION = 30;
    public static final byte DIRECTIONALITY_UNDEFINED = -1;
    public static final byte DIRECTIONALITY_LEFT_TO_RIGHT = 0;
    public static final byte DIRECTIONALITY_RIGHT_TO_LEFT = 1;
    public static final byte DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC = 2;
    public static final byte DIRECTIONALITY_EUROPEAN_NUMBER = 3;
    public static final byte DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR = 4;
    public static final byte DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR = 5;
    public static final byte DIRECTIONALITY_ARABIC_NUMBER = 6;
    public static final byte DIRECTIONALITY_COMMON_NUMBER_SEPARATOR = 7;
    public static final byte DIRECTIONALITY_NONSPACING_MARK = 8;
    public static final byte DIRECTIONALITY_BOUNDARY_NEUTRAL = 9;
    public static final byte DIRECTIONALITY_PARAGRAPH_SEPARATOR = 10;
    public static final byte DIRECTIONALITY_SEGMENT_SEPARATOR = 11;
    public static final byte DIRECTIONALITY_WHITESPACE = 12;
    public static final byte DIRECTIONALITY_OTHER_NEUTRALS = 13;
    public static final byte DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING = 14;
    public static final byte DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE = 15;
    public static final byte DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING = 16;
    public static final byte DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE = 17;
    public static final byte DIRECTIONALITY_POP_DIRECTIONAL_FORMAT = 18;

    private static final int SURROGATE_NEUTRAL_BIT_MASK = 0xF800;
    private static final int SURROGATE_BITS = 0xD800;
    private static final int SURROGATE_BIT_MASK = 0xFC00;
    private static final int SURROGATE_BIT_INV_MASK = 0x03FF;
    private static final int HIGH_SURROGATE_BITS = 0xD800;
    private static final int LOW_SURROGATE_BITS = 0xDC00;
    private static final int MEANINGFUL_SURROGATE_BITS = 10;
    

    private char value;
    
    /**
     * Constructs a Character object and initializes it so that it represents the primitive value argument.
     * value - value for the new Character object.
     */
    public Character(char value){
         this.value = value;
    }

    /**
     * Returns the value of this Character object.
     */
    public char charValue(){
        return cn1Value();
    }

    /**
     * Returns this Character's value, transparently handling both heap-allocated and
     * tagged-immediate representations. All value reads route here -- Character is final, so
     * a plain `return value;` getter would be inlined into a raw field load off a tagged
     * pointer, which has no fields.
     */
    private native char cn1Value();

    /**
     * Returns the numeric value of the character ch in the specified radix.
     */
    public static int digit(char ch, int radix){
        return digit((int) ch, radix);
    }
    
    /**
     * Convenience method to determine the value of the character
     * {@code codePoint} in the supplied radix. The value of {@code radix} must
     * be between MIN_RADIX and MAX_RADIX.
     *
     * @param codePoint
     *            the character, including supplementary characters.
     * @param radix
     *            the radix.
     * @return if {@code radix} lies between {@link #MIN_RADIX} and
     *         {@link #MAX_RADIX} then the value of the character in the radix;
     *         -1 otherwise.
     */
    public static int digit(int codePoint, int radix) {
        if (radix < MIN_RADIX || radix > MAX_RADIX) {
            return -1;
        }
        if (codePoint < 128) {
            // Optimized for ASCII
            int result = -1;
            if ('0' <= codePoint && codePoint <= '9') {
                result = codePoint - '0';
            } else if ('a' <= codePoint && codePoint <= 'z') {
                result = 10 + (codePoint - 'a');
            } else if ('A' <= codePoint && codePoint <= 'Z') {
                result = 10 + (codePoint - 'A');
            }
            return result < radix ? result : -1;
        }
        // Was "return codePoint", so digit of e-acute in radix 10 answered 233. A
        // decimal digit of another script, or a fullwidth Latin letter, has
        // the value the JDK gives it; everything else is not a digit.
        int result = decimalDigitValue(codePoint);
        if (result < 0) {
            if (codePoint >= 0xff21 && codePoint <= 0xff3a) {
                result = 10 + (codePoint - 0xff21);
            } else if (codePoint >= 0xff41 && codePoint <= 0xff5a) {
                result = 10 + (codePoint - 0xff41);
            }
        }
        return result >= 0 && result < radix ? result : -1;
    }

    /// The zero of every block of ten decimal digits this runtime knows,
    /// ASCII aside: Arabic-Indic, Extended Arabic-Indic, the Indic scripts,
    /// Thai, Lao, Tibetan, Myanmar and the fullwidth forms.
    private static final int[] DECIMAL_ZEROS = {
        0x0660, 0x06f0, 0x07c0, 0x0966, 0x09e6, 0x0a66, 0x0ae6, 0x0b66, 0x0be6,
        0x0c66, 0x0ce6, 0x0d66, 0x0de6, 0x0e50, 0x0ed0, 0x0f20, 0x1040, 0x1090,
        0x17e0, 0x1810, 0xff10
    };

    private static int decimalDigitValue(int codePoint) {
        if (codePoint >= '0' && codePoint <= '9') {
            return codePoint - '0';
        }
        if (codePoint < 0x0660 || codePoint > 0xff19) {
            return -1;
        }
        for (int i = 0; i < DECIMAL_ZEROS.length; i++) {
            int zero = DECIMAL_ZEROS[i];
            if (codePoint >= zero && codePoint <= zero + 9) {
                return codePoint - zero;
            }
        }
        return -1;
    }


    /**
     * Compares this object against the specified object. The result is true if and only if the argument is not null and is a Character object that represents the same char value as this object.
     */
    public boolean equals(java.lang.Object obj){
        return obj != null && obj.getClass() == getClass() && ((Character)obj).cn1Value() == cn1Value();
    }

    /**
     * Returns a hash code for this Character.
     */
    public int hashCode(){
        return cn1Value();
    }
    
    static boolean isLetterCompat(char ch) {
        return isLetter(ch);
    }

    static boolean isLetterCompat(int codePoint) {
        return isLetter(codePoint);
    }

    static boolean isDigitCompat(char ch) {
        return isDigit(ch);
    }

    static boolean isDigitCompat(int codePoint) {
        return isDigit(codePoint);
    }

    static boolean isLetterOrDigitCompat(char ch) {
        return isLetterOrDigit(ch);
    }

    static boolean isLetterOrDigitCompat(int codePoint) {
        return isLetterOrDigit(codePoint);
    }

    public static boolean isLetterOrDigit(char ch) {
        return isLetterOrDigit((int) ch);
    }

    public static boolean isLetterOrDigit(int codePoint) {
        switch (getType(codePoint)) {
            case UPPERCASE_LETTER:
            case LOWERCASE_LETTER:
            case TITLECASE_LETTER:
            case MODIFIER_LETTER:
            case OTHER_LETTER:
            case DECIMAL_DIGIT_NUMBER:
                return true;
            default:
                return false;
        }
    }
    
    public static boolean isLetter(char ch) {
        return isLetter((int) ch);
    }

    public static boolean isLetter(int codePoint) {
        switch (getType(codePoint)) {
            case UPPERCASE_LETTER:
            case LOWERCASE_LETTER:
            case TITLECASE_LETTER:
            case MODIFIER_LETTER:
            case OTHER_LETTER:
                return true;
            default:
                return false;
        }
    }
    
    public static boolean isJavaIdentifierStart(char ch) {
        return isJavaIdentifierStart((int) ch);
    }

    public static boolean isJavaIdentifierStart(int codePoint) {
        switch (getType(codePoint)) {
            case UPPERCASE_LETTER:
            case LOWERCASE_LETTER:
            case TITLECASE_LETTER:
            case MODIFIER_LETTER:
            case OTHER_LETTER:
            case LETTER_NUMBER:
            case CONNECTOR_PUNCTUATION:
            case CURRENCY_SYMBOL:
                return true;
            default:
                // No ignorable fallback here, unlike isJavaIdentifierPart. An
                // identifier-ignorable character is allowed inside a name but
                // never as its first character, and with getType now answering
                // CONTROL for the ASCII controls, the old fallback let
                // U+0000 through U+0008 start an identifier.
                return false;
        }
    }

    public static boolean isJavaIdentifierPart(char ch) {
        return isJavaIdentifierPart((int) ch);
    }

    public static boolean isJavaIdentifierPart(int codePoint) {
        switch (getType(codePoint)) {
            case UPPERCASE_LETTER:
            case LOWERCASE_LETTER:
            case TITLECASE_LETTER:
            case MODIFIER_LETTER:
            case OTHER_LETTER:
            case LETTER_NUMBER:
            case DECIMAL_DIGIT_NUMBER:
            case COMBINING_SPACING_MARK:
            case NON_SPACING_MARK:
            case CONNECTOR_PUNCTUATION:
            case CURRENCY_SYMBOL:
                return true;
            default:
                return isIdentifierIgnorable(codePoint);
        }
    }

    
    public static boolean isIdentifierIgnorable(char ch) {
        return isIdentifierIgnorable((int) ch);
    }

    public static boolean isIdentifierIgnorable(int codePoint) {
        if (codePoint >= 0x00 && codePoint <= 0x08 || codePoint >= 0x0E && codePoint <= 0x1B
                || codePoint >= 0x7F && codePoint <= 0x9F) {
            return true;
        }
        return getType(codePoint) == FORMAT;
    }
    

    /**
     * Determines if the specified character is a digit.
     */
    public static boolean isDigit(char ch){
        return isDigit((int) ch);
    }

    /**
     * Indicates whether the specified code point is a digit.
     *
     * @param codePoint
     *            the code point to check.
     * @return {@code true} if {@code codePoint} is a digit; {@code false}
     *         otherwise.
     */
    public static boolean isDigit(int codePoint) {
        // Optimized case for ASCII
        if ('0' <= codePoint && codePoint <= '9') {
            return true;
        }
        if (codePoint < 1632) {
            return false;
        }
        return decimalDigitValue(codePoint) >= 0;
    }

    /**
     * Determines if the specified character is a lowercase character.
     * Note that by default CLDC only supports the ISO Latin-1 range of characters.
     * Of the ISO Latin-1 characters (character codes 0x0000 through 0x00FF), the following are lowercase:
     * a b c d e f g h i j k l m n o p q r s t u v w x y z u00DF u00E0 u00E1 u00E2 u00E3 u00E4 u00E5 u00E6 u00E7 u00E8 u00E9 u00EA u00EB u00EC u00ED u00EE u00EF u00F0 u00F1 u00F2 u00F3 u00F4 u00F5 u00F6 u00F8 u00F9 u00FA u00FB u00FC u00FD u00FE u00FF
     */
    public static boolean isLowerCase(char ch){
        return isLowerCase((int) ch);
    }

    /**
     * Indicates whether the specified code point is a lower case letter.
     *
     * @param codePoint
     *            the code point to check.
     * @return {@code true} if {@code codePoint} is a lower case letter;
     *         {@code false} otherwise.
     */
    public static boolean isLowerCase(int codePoint) {
        // Optimized case for ASCII
        if ('a' <= codePoint && codePoint <= 'z') {
            return true;
        }
        if (codePoint < 128) {
            return false;
        }
        // Answer over the rest of the range this class documents as supported.
        // Returning false for every code point above 127 contradicted both that
        // documentation and getType, which now classifies Latin-1 properly --
        // isLowerCase would have said false for a character getType calls a
        // LOWERCASE_LETTER.
        //
        // The two ordinal indicators are lowercase without being in category
        // Ll: Unicode gives them the derived Other_Lowercase property, and the
        // JDK agrees, so a plain category test would disagree with it on
        // exactly these two code points.
        if (codePoint == 0x00AA || codePoint == 0x00BA) {
            return true;
        }
        if (codePoint < LATIN1_TYPES.length) {
            return LATIN1_TYPES[codePoint] == LOWERCASE_LETTER;
        }
        //return isLowerCaseImpl(codePoint);
        return false;
    }

    /**
     * Determines if the specified character is an uppercase character.
     * Note that by default CLDC only supports the ISO Latin-1 range of characters.
     * Of the ISO Latin-1 characters (character codes 0x0000 through 0x00FF), the following are uppercase:
     * A B C D E F G H I J K L M N O P Q R S T U V W X Y Z u00C0 u00C1 u00C2 u00C3 u00C4 u00C5 u00C6 u00C7 u00C8 u00C9 u00CA u00CB u00CC u00CD u00CE u00CF u00D0 u00D1 u00D2 u00D3 u00D4 u00D5 u00D6 u00D8 u00D9 u00DA u00DB u00DC u00DD u00DE
     */
    public static boolean isUpperCase(char ch){
        return isUpperCase((int) ch);
    }

    /**
     * Indicates whether the specified code point is an upper case letter.
     *
     * @param codePoint
     *            the code point to check.
     * @return {@code true} if {@code codePoint} is a upper case letter;
     *         {@code false} otherwise.
     */
    public static boolean isUpperCase(int codePoint) {
        // Optimized case for ASCII
        if ('A' <= codePoint && codePoint <= 'Z') {
            return true;
        }
        if (codePoint < 128) {
            return false;
        }
        // See isLowerCase: answer over the documented Latin-1 range rather than
        // reporting false for every assigned character above ASCII.
        if (codePoint < LATIN1_TYPES.length) {
            return LATIN1_TYPES[codePoint] == UPPERCASE_LETTER;
        }
        /*return isUpperCaseImpl(codePoint);*/
        return false;
    }

    /**
     * The given character is mapped to its lowercase equivalent; if the character has no lowercase equivalent, the character itself is returned.
     * Note that by default CLDC only supports the ISO Latin-1 range of characters.
     */
    public static native char toLowerCase(char ch);

    /**
     * Returns the lower case equivalent for the specified code point if it is
     * an upper case letter. Otherwise, the specified code point is returned
     * unchanged.
     *
     * @param codePoint
     *            the code point to check.
     * @return if {@code codePoint} is an upper case character then its lower
     *         case counterpart, otherwise just {@code codePoint}.
     */
    public static native int toLowerCase(int codePoint);
    
    /**
     * Returns a String object representing this character's value. Converts this Character object to a string. The result is a string whose length is 1. The string's sole component is the primitive char value represented by this object.
     */
    public java.lang.String toString(){
        return new String(new char[] {cn1Value()});
    }

    /**
     * Converts the character argument to uppercase; if the character has no uppercase equivalent, the character itself is returned.
     * Note that by default CLDC only supports the ISO Latin-1 range of characters.
     */
    public static char toUpperCase(char ch){
        return (char) toUpperCase((int) ch);
    }

    /**
     * Returns the upper case equivalent for the specified code point if the
     * code point is a lower case letter. Otherwise, the specified code point is
     * returned unchanged.
     *
     * @param codePoint
     *            the code point to convert.
     * @return if {@code codePoint} is a lower case character then its upper
     *         case counterpart, otherwise just {@code codePoint}.
     */
    public static int toUpperCase(int codePoint) {
        // Optimized case for ASCII
        if ('a' <= codePoint && codePoint <= 'z') {
            return (char) (codePoint - ('a' - 'A'));
        }
        // The rest of Latin-1, which this class documents as supported. The
        // sharp s has no single-char upper case and stays; the micro sign and
        // y with diaeresis map outside the range, as they do in the JDK.
        // (The sharp s is U+00DF, below this range's start.)
        if (codePoint >= 0xe0 && codePoint <= 0xfe && codePoint != 0xf7) {
            return codePoint - 0x20;
        }
        if (codePoint == 0xb5) {
            return 0x39c;
        }
        if (codePoint == 0xff) {
            return 0x178;
        }
        /*if (codePoint < 181) {
            return codePoint;
        }
        return toUpperCaseImpl(codePoint);*/
        return codePoint;
    }



    /**
     * <p>
     * A test for determining if the <code>codePoint</code> is a valid Unicode
     * code point.
     * </p>
     * 
     * @param codePoint The code point to test.
     * @return A boolean value.
     * @since 1.5
     */
    public static boolean isValidCodePoint(int codePoint) {
        return (MIN_CODE_POINT <= codePoint && MAX_CODE_POINT >= codePoint);
    }



    /**
     * <p>
     * A test for determining if the <code>codePoint</code> is within the
     * supplementary code point range.
     * </p>
     * 
     * @param codePoint The code point to test.
     * @return A boolean value.
     * @since 1.5
     */
    public static boolean isSupplementaryCodePoint(int codePoint) {
        return (MIN_SUPPLEMENTARY_CODE_POINT <= codePoint && MAX_CODE_POINT >= codePoint);
    }

    /**
     * <p>
     * A test for determining if the <code>char</code> is a high
     * surrogate/leading surrogate unit that's used for representing
     * supplementary characters in UTF-16 encoding.
     * </p>
     * 
     * @param ch The <code>char</code> unit to test.
     * @return A boolean value.
     * @since 1.5
     * @see #isLowSurrogate(char)
     */
    public static boolean isHighSurrogate(char ch) {
        return (MIN_HIGH_SURROGATE <= ch && MAX_HIGH_SURROGATE >= ch);
    }

    public static char highSurrogate(int codePoint) {
        codePoint -= MIN_SUPPLEMENTARY_CODE_POINT;
        return (char) (HIGH_SURROGATE_BITS | (codePoint >> MEANINGFUL_SURROGATE_BITS) & SURROGATE_BIT_INV_MASK);
    }

    public static char lowSurrogate(int codePoint) {
        return (char) (LOW_SURROGATE_BITS | codePoint & SURROGATE_BIT_INV_MASK);
    }


    /**
     * <p>
     * A test for determining if the <code>char</code> is a high
     * surrogate/leading surrogate unit that's used for representing
     * supplementary characters in UTF-16 encoding.
     * </p>
     * 
     * @param ch The <code>char</code> unit to test.
     * @return A boolean value.
     * @since 1.5
     * @see #isHighSurrogate(char)
     */
    public static boolean isLowSurrogate(char ch) {
        return (MIN_LOW_SURROGATE <= ch && MAX_LOW_SURROGATE >= ch);
    }

    /**
     * <p>
     * A test for determining if the <code>char</code> pair is a valid
     * surrogate pair.
     * </p>
     * 
     * @param high The high surrogate unit to test.
     * @param low The low surrogate unit to test.
     * @return A boolean value.
     * @since 1.5
     * @see #isHighSurrogate(char)
     * @see #isLowSurrogate(char)
     */
    public static boolean isSurrogatePair(char high, char low) {
        return (isHighSurrogate(high) && isLowSurrogate(low));
    }

    /**
     * <p>
     * Calculates the number of <code>char</code> values required to represent
     * the Unicode code point. This method only tests if the
     * <code>codePoint</code> is greater than or equal to <code>0x10000</code>,
     * in which case <code>2</code> is returned, otherwise <code>1</code>.
     * To test if the code point is valid, use the
     * {@link #isValidCodePoint(int)} method.
     * </p>
     * 
     * @param codePoint The code point to test.
     * @return An <code>int</code> value of 2 or 1.
     * @since 1.5
     * @see #isValidCodePoint(int)
     * @see #isSupplementaryCodePoint(int)
     */
    public static int charCount(int codePoint) {
        return (codePoint >= 0x10000 ? 2 : 1);
    }

    /**
     * <p>
     * Converts a surrogate pair into a Unicode code point. This method assume
     * that the pair are valid surrogates. If the pair are NOT valid surrogates,
     * then the result is indeterminate. The
     * {@link #isSurrogatePair(char, char)} method should be used prior to this
     * method to validate the pair.
     * </p>
     * 
     * @param high The high surrogate unit.
     * @param low The low surrogate unit.
     * @return The decoded code point.
     * @since 1.5
     * @see #isSurrogatePair(char, char)
     */
    public static int toCodePoint(char high, char low) {
        // See RFC 2781, Section 2.2
        // http://www.faqs.org/rfcs/rfc2781.html
        int h = (high & 0x3FF) << 10;
        int l = low & 0x3FF;
        return (h | l) + 0x10000;
    }

    /**
     * <p>
     * Returns the code point at the index in the <code>CharSequence</code>.
     * If <code>char</code> unit at the index is a high-surrogate unit, the
     * next index is less than the length of the sequence and the
     * <code>char</code> unit at the next index is a low surrogate unit, then
     * the code point represented by the pair is returned; otherwise the
     * <code>char</code> unit at the index is returned.
     * </p>
     * 
     * @param seq The sequence of <code>char</code> units.
     * @param index The index into the <code>seq</code> to retrieve and
     *        convert.
     * @return The Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if the <code>index</code> is negative
     *         or greater than or equal to <code>seq.length()</code>.
     * @since 1.5
     */
    public static int codePointAt(CharSequence seq, int index) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length();
        if (index < 0 || index >= len) {
            throw new IndexOutOfBoundsException();
        }

        char high = seq.charAt(index++);
        if (index >= len) {
            return high;
        }
        char low = seq.charAt(index);
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return high;
    }

    /**
     * <p>
     * Returns the code point at the index in the <code>char[]</code>. If
     * <code>char</code> unit at the index is a high-surrogate unit, the next
     * index is less than the length of the sequence and the <code>char</code>
     * unit at the next index is a low surrogate unit, then the code point
     * represented by the pair is returned; otherwise the <code>char</code>
     * unit at the index is returned.
     * </p>
     * 
     * @param seq The sequence of <code>char</code> units.
     * @param index The index into the <code>seq</code> to retrieve and
     *        convert.
     * @return The Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if the <code>index</code> is negative
     *         or greater than or equal to <code>seq.length()</code>.
     * @since 1.5
     */
    public static int codePointAt(char[] seq, int index) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length;
        if (index < 0 || index >= len) {
            throw new IndexOutOfBoundsException();
        }

        char high = seq[index++];
        if (index >= len) {
            return high;
        }
        char low = seq[index];
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return high;
    }

    /**
     * <p>
     * Returns the code point at the index in the <code>char[]</code> that's
     * within the limit. If <code>char</code> unit at the index is a
     * high-surrogate unit, the next index is less than the <code>limit</code>
     * and the <code>char</code> unit at the next index is a low surrogate
     * unit, then the code point represented by the pair is returned; otherwise
     * the <code>char</code> unit at the index is returned.
     * </p>
     * 
     * @param seq The sequence of <code>char</code> units.
     * @param index The index into the <code>seq</code> to retrieve and
     *        convert.
     * @param limit The exclusive index into the <code>seq</code> that marks
     *        the end of the units that can be used.
     * @return The Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if the <code>index</code> is
     *         negative, greater than or equal to <code>limit</code>,
     *         <code>limit</code> is negative or <code>limit</code> is
     *         greater than the length of <code>seq</code>.
     * @since 1.5
     */
    public static int codePointAt(char[] seq, int index, int limit) {
        if (index < 0 || index >= limit || limit < 0 || limit > seq.length) {
            throw new IndexOutOfBoundsException();
        }       

        char high = seq[index++];
        if (index >= limit) {
            return high;
        }
        char low = seq[index];
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return high;
    }

    /**
     * <p>
     * Returns the Unicode code point that proceeds the <code>index</code> in
     * the <code>CharSequence</code>. If the <code>char</code> unit at
     * <code>index - 1</code> is within the low surrogate range, the value
     * <code>index - 2</code> isn't negative and the <code>char</code> unit
     * at <code>index - 2</code> is within the high surrogate range, then the
     * supplementary code point made up of the surrogate pair is returned;
     * otherwise, the <code>char</code> value at <code>index - 1</code> is
     * returned.
     * </p>
     * 
     * @param seq The <code>CharSequence</code> to search.
     * @param index The index into the <code>seq</code>.
     * @return A Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>index</code> is less than 1
     *         or greater than <code>seq.length()</code>.
     * @since 1.5
     */
    public static int codePointBefore(CharSequence seq, int index) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length();
        if (index < 1 || index > len) {
            throw new IndexOutOfBoundsException();
        }

        char low = seq.charAt(--index);
        if (--index < 0) {
            return low;
        }
        char high = seq.charAt(index);
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return low;
    }

    /**
     * <p>
     * Returns the Unicode code point that proceeds the <code>index</code> in
     * the <code>char[]</code>. If the <code>char</code> unit at
     * <code>index - 1</code> is within the low surrogate range, the value
     * <code>index - 2</code> isn't negative and the <code>char</code> unit
     * at <code>index - 2</code> is within the high surrogate range, then the
     * supplementary code point made up of the surrogate pair is returned;
     * otherwise, the <code>char</code> value at <code>index - 1</code> is
     * returned.
     * </p>
     * 
     * @param seq The <code>char[]</code> to search.
     * @param index The index into the <code>seq</code>.
     * @return A Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>index</code> is less than 1
     *         or greater than <code>seq.length</code>.
     * @since 1.5
     */
    public static int codePointBefore(char[] seq, int index) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length;
        if (index < 1 || index > len) {
            throw new IndexOutOfBoundsException();
        }

        char low = seq[--index];
        if (--index < 0) {
            return low;
        }
        char high = seq[index];
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return low;
    }

    /**
     * <p>
     * Returns the Unicode code point that proceeds the <code>index</code> in
     * the <code>char[]</code> and isn't less than <code>start</code>. If
     * the <code>char</code> unit at <code>index - 1</code> is within the
     * low surrogate range, the value <code>index - 2</code> isn't less than
     * <code>start</code> and the <code>char</code> unit at
     * <code>index - 2</code> is within the high surrogate range, then the
     * supplementary code point made up of the surrogate pair is returned;
     * otherwise, the <code>char</code> value at <code>index - 1</code> is
     * returned.
     * </p>
     * 
     * @param seq The <code>char[]</code> to search.
     * @param index The index into the <code>seq</code>.
     * @return A Unicode code point.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>index</code> is less than or
     *         equal to <code>start</code>, <code>index</code> is greater
     *         than <code>seq.length</code>, <code>start</code> is not
     *         negative and <code>start</code> is greater than
     *         <code>seq.length</code>.
     * @since 1.5
     */
    public static int codePointBefore(char[] seq, int index, int start) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length;
        if (index <= start || index > len || start < 0 || start >= len) {
            throw new IndexOutOfBoundsException();
        }

        char low = seq[--index];
        if (--index < start) {
            return low;
        }
        char high = seq[index];
        if (isSurrogatePair(high, low)) {
            return toCodePoint(high, low);
        }
        return low;
    }

    /**
     * <p>
     * Converts the Unicode code point, <code>codePoint</code>, into a UTF-16
     * encoded sequence and copies the value(s) into the
     * <code>char[]</code> <code>dst</code>, starting at the index
     * <code>dstIndex</code>.
     * </p>
     * 
     * @param codePoint The Unicode code point to encode.
     * @param dst The <code>char[]</code> to copy the encoded value into.
     * @param dstIndex The index to start copying into <code>dst</code>.
     * @return The number of <code>char</code> value units copied into
     *         <code>dst</code>.
     * @throws IllegalArgumentException if <code>codePoint</code> is not a
     *         valid Unicode code point.
     * @throws NullPointerException if <code>dst</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>dstIndex</code> is negative,
     *         greater than or equal to <code>dst.length</code> or equals
     *         <code>dst.length - 1</code> when <code>codePoint</code> is a
     *         {@link #isSupplementaryCodePoint(int) supplementary code point}.
     * @since 1.5
     */
    public static int toChars(int codePoint, char[] dst, int dstIndex) {
        if (!isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException();
        }
        if (dst == null) {
            throw new NullPointerException();
        }
        if (dstIndex < 0 || dstIndex >= dst.length) {
            throw new IndexOutOfBoundsException();
        }

        if (isSupplementaryCodePoint(codePoint)) {
            if (dstIndex == dst.length - 1) {
                throw new IndexOutOfBoundsException();
            }
            // See RFC 2781, Section 2.1
            // http://www.faqs.org/rfcs/rfc2781.html
            int cpPrime = codePoint - 0x10000;
            int high = 0xD800 | ((cpPrime >> 10) & 0x3FF);
            int low = 0xDC00 | (cpPrime & 0x3FF);
            dst[dstIndex] = (char) high;
            dst[dstIndex + 1] = (char) low;
            return 2;
        }

        dst[dstIndex] = (char) codePoint;
        return 1;
    }

    /**
     * <p>
     * Converts the Unicode code point, <code>codePoint</code>, into a UTF-16
     * encoded sequence that is returned as a <code>char[]</code>.
     * </p>
     * 
     * @param codePoint The Unicode code point to encode.
     * @return The UTF-16 encoded <code>char</code> sequence; if code point is
     *         a {@link #isSupplementaryCodePoint(int) supplementary code point},
     *         then a 2 <code>char</code> array is returned, otherwise a 1
     *         <code>char</code> array is returned.
     * @throws IllegalArgumentException if <code>codePoint</code> is not a
     *         valid Unicode code point.
     * @since 1.5
     */
    public static char[] toChars(int codePoint) {
        if (!isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException();
        }

        if (isSupplementaryCodePoint(codePoint)) {
            int cpPrime = codePoint - 0x10000;
            int high = 0xD800 | ((cpPrime >> 10) & 0x3FF);
            int low = 0xDC00 | (cpPrime & 0x3FF);
            return new char[] { (char) high, (char) low };
        }
        return new char[] { (char) codePoint };
    }

    /**
     * <p>
     * Counts the number of Unicode code points in the subsequence of the
     * <code>CharSequence</code>, as delineated by the
     * <code>beginIndex</code> and <code>endIndex</code>. Any surrogate
     * values with missing pair values will be counted as 1 code point.
     * </p>
     * 
     * @param seq The <code>CharSequence</code> to look through.
     * @param beginIndex The inclusive index to begin counting at.
     * @param endIndex The exclusive index to stop counting at.
     * @return The number of Unicode code points.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>beginIndex</code> is
     *         negative, greater than <code>seq.length()</code> or greater
     *         than <code>endIndex</code>.
     * @since 1.5
     */
    public static int codePointCount(CharSequence seq, int beginIndex,
            int endIndex) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length();
        if (beginIndex < 0 || endIndex > len || beginIndex > endIndex) {
            throw new IndexOutOfBoundsException();
        }

        int result = 0;
        for (int i = beginIndex; i < endIndex; i++) {
            char c = seq.charAt(i);
            if (isHighSurrogate(c)) {
                if (++i < endIndex) {
                    c = seq.charAt(i);
                    if (!isLowSurrogate(c)) {
                        result++;
                    }
                }
            }
            result++;
        }
        return result;
    }

    /**
     * <p>
     * Counts the number of Unicode code points in the subsequence of the
     * <code>char[]</code>, as delineated by the <code>offset</code> and
     * <code>count</code>. Any surrogate values with missing pair values will
     * be counted as 1 code point.
     * </p>
     * 
     * @param seq The <code>char[]</code> to look through.
     * @param offset The inclusive index to begin counting at.
     * @param count The number of <code>char</code> values to look through in
     *        <code>seq</code>.
     * @return The number of Unicode code points.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>offset</code> or
     *         <code>count</code> is negative or if <code>endIndex</code> is
     *         greater than <code>seq.length</code>.
     * @since 1.5
     */
    public static int codePointCount(char[] seq, int offset, int count) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length;
        int endIndex = offset + count;
        if (offset < 0 || count < 0 || endIndex > len) {
            throw new IndexOutOfBoundsException();
        }

        int result = 0;
        for (int i = offset; i < endIndex; i++) {
            char c = seq[i];
            if (isHighSurrogate(c)) {
                if (++i < endIndex) {
                    c = seq[i];
                    if (!isLowSurrogate(c)) {
                        result++;
                    }
                }
            }
            result++;
        }
        return result;
    }

    /**
     * <p>
     * Determines the index into the <code>CharSequence</code> that is offset
     * (measured in code points and specified by <code>codePointOffset</code>),
     * from the <code>index</code> argument.
     * </p>
     * 
     * @param seq The <code>CharSequence</code> to find the index within.
     * @param index The index to begin from, within the
     *        <code>CharSequence</code>.
     * @param codePointOffset The number of code points to look back or
     *        forwards; may be a negative or positive value.
     * @return The calculated index that is <code>codePointOffset</code> code
     *         points from <code>index</code>.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>index</code> is negative,
     *         greater than <code>seq.length()</code>, there aren't enough
     *         values in <code>seq</code> after <code>index</code> or before
     *         <code>index</code> if <code>codePointOffset</code> is
     *         negative.
     * @since 1.5
     */
    public static int offsetByCodePoints(CharSequence seq, int index,
            int codePointOffset) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int len = seq.length();
        if (index < 0 || index > len) {
            throw new IndexOutOfBoundsException();
        }

        if (codePointOffset == 0) {
            return index;
        }

        if (codePointOffset > 0) {
            int codePoints = codePointOffset;
            int i = index;
            while (codePoints > 0) {
                codePoints--;
                if (i >= len) {
                    throw new IndexOutOfBoundsException();
                }
                if (isHighSurrogate(seq.charAt(i))) {
                    int next = i + 1;
                    if (next < len && isLowSurrogate(seq.charAt(next))) {
                        i++;
                    }
                }
                i++;
            }
            return i;
        }

        int codePoints = -codePointOffset;
        int i = index;
        while (codePoints > 0) {
            codePoints--;
            i--;
            if (i < 0) {
                throw new IndexOutOfBoundsException();
            }
            if (isLowSurrogate(seq.charAt(i))) {
                int prev = i - 1;
                if (prev >= 0 && isHighSurrogate(seq.charAt(prev))) {
                    i--;
                }
            }
        }
        return i;
    }

    /**
     * <p>
     * Determines the index into the <code>char[]</code> that is offset
     * (measured in code points and specified by <code>codePointOffset</code>),
     * from the <code>index</code> argument and is within the subsequence as
     * delineated by <code>start</code> and <code>count</code>.
     * </p>
     * 
     * @param seq The <code>char[]</code> to find the index within.
     * 
     * @param index The index to begin from, within the <code>char[]</code>.
     * @param codePointOffset The number of code points to look back or
     *        forwards; may be a negative or positive value.
     * @param start The inclusive index that marks the beginning of the
     *        subsequence.
     * @param count The number of <code>char</code> values to include within
     *        the subsequence.
     * @return The calculated index that is <code>codePointOffset</code> code
     *         points from <code>index</code>.
     * @throws NullPointerException if <code>seq</code> is <code>null</code>.
     * @throws IndexOutOfBoundsException if <code>start</code> or
     *         <code>count</code> is negative, <code>start + count</code>
     *         greater than <code>seq.length</code>, <code>index</code> is
     *         less than <code>start</code>, <code>index</code> is greater
     *         than <code>start + count</code> or there aren't enough values
     *         in <code>seq</code> after <code>index</code> or before
     *         <code>index</code> if <code>codePointOffset</code> is
     *         negative.
     * @since 1.5
     */
    public static int offsetByCodePoints(char[] seq, int start, int count,
            int index, int codePointOffset) {
        if (seq == null) {
            throw new NullPointerException();
        }
        int end = start + count;
        if (start < 0 || count < 0 || end > seq.length || index < start
                || index > end) {
            throw new IndexOutOfBoundsException();
        }

        if (codePointOffset == 0) {
            return index;
        }

        if (codePointOffset > 0) {
            int codePoints = codePointOffset;
            int i = index;
            while (codePoints > 0) {
                codePoints--;
                if (i >= end) {
                    throw new IndexOutOfBoundsException();
                }
                if (isHighSurrogate(seq[i])) {
                    int next = i + 1;
                    if (next < end && isLowSurrogate(seq[next])) {
                        i++;
                    }
                }
                i++;
            }
            return i;
        }

        int codePoints = -codePointOffset;
        int i = index;
        while (codePoints > 0) {
            codePoints--;
            i--;
            if (i < start) {
                throw new IndexOutOfBoundsException();
            }
            if (isLowSurrogate(seq[i])) {
                int prev = i - 1;
                if (prev >= start && isHighSurrogate(seq[prev])) {
                    i--;
                }
            }
        }
        return i;
    }

    /**
     * Reverse the order of the first and second bytes in character
     * @param c
     *            the character
     * @return    the character with reordered bytes.
     */
    public static char reverseBytes(char c) {
        return (char)((c<<8) | (c>>8));
    }


    /**
     * Returns the object instance of i
     * @param i the primitive
     * @return object instance
     */
    // Native so the tagged build can return an immediate without allocating. The off path
    // (and 32-bit-pointer targets) calls valueOfHeap, preserving the cache.
    public static native Character valueOf(char i);

    static Character valueOfHeap(char i) {
        if (i <= 127) {
            return CharacterCache.cache[i];
        }
        return new Character(i);
    }

    /** Cache of boxed values for 0..127, mirroring the JDK's CharacterCache. */
    private static final class CharacterCache {
        static final Character[] cache = new Character[128];
        static {
            for (int j = 0; j < 128; j++) {
                cache[j] = new Character((char) j);
            }
        }
        private CharacterCache() {}
    }

    /**
     * See {@link #isWhitespace(int)}.
     */
    public static boolean isWhitespace(char c) {
        return isWhitespace((int) c);
    }

    /// Whether the char is a Unicode space separator, line separator or
    /// paragraph separator. Unlike `isWhitespace` this includes the
    /// no-break spaces and excludes the ASCII control characters.
    public static boolean isSpaceChar(char c) {
        return isSpaceChar((int) c);
    }

    /// Whether the code point is a Unicode space separator, line separator or
    /// paragraph separator.
    public static boolean isSpaceChar(int codePoint) {
        return codePoint == 0x20 || codePoint == 0xa0 || codePoint == 0x1680
                || codePoint >= 0x2000 && codePoint <= 0x200a
                || codePoint == 0x2028 || codePoint == 0x2029 || codePoint == 0x202f
                || codePoint == 0x205f || codePoint == 0x3000;
    }

    public static byte getDirectionality(char ch) {
        throw new UnsupportedOperationException("Character.getDirectionality() not supported on this platform");
    }
    
    public static int getType(char c) {
        return getType((int) c);
    }

    public static boolean isBmpCodePoint(int codePoint) {
        // U+0000 is in the Basic Multilingual Plane; this used to say "> 0".
        return codePoint >= 0 && codePoint <= MAX_VALUE;
    }
    
    public static boolean isSurrogate(char ch) {
        return isHighSurrogate(ch) || isLowSurrogate(ch);
    }
    
    /**
     * General category of every ISO Latin-1 code point, indexed by code point.
     *
     * This table used to be absent altogether and getType threw
     * UnsupportedOperationException, which meant isLetter, isLetterOrDigit,
     * isJavaIdentifierStart, isJavaIdentifierPart and isIdentifierIgnorable
     * threw for every input on the ports that use this runtime.
     *
     * It covers Latin-1 rather than just ASCII because that is the range this
     * class documents as supported (see the class comment and isLowerCase /
     * isUpperCase / toLowerCase). Stopping at 127 answered UNASSIGNED for
     * assigned characters, so isLetter('e' with an acute) and
     * isJavaIdentifierStart came back false and a currency sign such as the
     * pound got the wrong category.
     *
     * The 0x80-0xFF rows are not hand-written: they were generated from
     * java.lang.Character.getType on a reference JDK and are verified against
     * it -- CharacterLatin1TypeTest walks all 256 code points and compares.
     */
    private static final byte[] LATIN1_TYPES = {
        /* 00-0f */ CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL,
                    CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL,
        /* 10-1f */ CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL,
                    CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL, CONTROL,
        /* ' '!"# */ SPACE_SEPARATOR, OTHER_PUNCTUATION, OTHER_PUNCTUATION, OTHER_PUNCTUATION,
        /* $%&' */   CURRENCY_SYMBOL, OTHER_PUNCTUATION, OTHER_PUNCTUATION, OTHER_PUNCTUATION,
        /* ()*+ */   START_PUNCTUATION, END_PUNCTUATION, OTHER_PUNCTUATION, MATH_SYMBOL,
        /* ,-./ */   OTHER_PUNCTUATION, DASH_PUNCTUATION, OTHER_PUNCTUATION, OTHER_PUNCTUATION,
        /* 0-7 */    DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER,
                     DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER,
        /* 89:; */   DECIMAL_DIGIT_NUMBER, DECIMAL_DIGIT_NUMBER, OTHER_PUNCTUATION, OTHER_PUNCTUATION,
        /* <=>? */   MATH_SYMBOL, MATH_SYMBOL, MATH_SYMBOL, OTHER_PUNCTUATION,
        /* @A-G */   OTHER_PUNCTUATION, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
                     UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* H-O */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
                     UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* P-W */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
                     UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* XYZ[ */   UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, START_PUNCTUATION,
        /* \]^_ */   OTHER_PUNCTUATION, END_PUNCTUATION, MODIFIER_SYMBOL, CONNECTOR_PUNCTUATION,
        /* `a-g */   MODIFIER_SYMBOL, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
                     LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* h-o */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
                     LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* p-w */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
                     LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* xyz{ */   LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, START_PUNCTUATION,
        /* |}~del */ MATH_SYMBOL, END_PUNCTUATION, MATH_SYMBOL, CONTROL,
        /* 0x80-0x83 */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x84-0x87 */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x88-0x8B */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x8C-0x8F */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x90-0x93 */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x94-0x97 */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x98-0x9B */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0x9C-0x9F */    CONTROL, CONTROL, CONTROL, CONTROL,
        /* 0xA0-0xA3 */    SPACE_SEPARATOR, OTHER_PUNCTUATION, CURRENCY_SYMBOL, CURRENCY_SYMBOL,
        /* 0xA4-0xA7 */    CURRENCY_SYMBOL, CURRENCY_SYMBOL, OTHER_SYMBOL, OTHER_PUNCTUATION,
        /* 0xA8-0xAB */    MODIFIER_SYMBOL, OTHER_SYMBOL, OTHER_LETTER, INITIAL_QUOTE_PUNCTUATION,
        /* 0xAC-0xAF */    MATH_SYMBOL, FORMAT, OTHER_SYMBOL, MODIFIER_SYMBOL,
        /* 0xB0-0xB3 */    OTHER_SYMBOL, MATH_SYMBOL, OTHER_NUMBER, OTHER_NUMBER,
        /* 0xB4-0xB7 */    MODIFIER_SYMBOL, LOWERCASE_LETTER, OTHER_PUNCTUATION, OTHER_PUNCTUATION,
        /* 0xB8-0xBB */    MODIFIER_SYMBOL, OTHER_NUMBER, OTHER_LETTER, FINAL_QUOTE_PUNCTUATION,
        /* 0xBC-0xBF */    OTHER_NUMBER, OTHER_NUMBER, OTHER_NUMBER, OTHER_PUNCTUATION,
        /* 0xC0-0xC3 */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xC4-0xC7 */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xC8-0xCB */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xCC-0xCF */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xD0-0xD3 */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xD4-0xD7 */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, MATH_SYMBOL,
        /* 0xD8-0xDB */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER,
        /* 0xDC-0xDF */    UPPERCASE_LETTER, UPPERCASE_LETTER, UPPERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xE0-0xE3 */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xE4-0xE7 */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xE8-0xEB */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xEC-0xEF */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xF0-0xF3 */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xF4-0xF7 */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, MATH_SYMBOL,
        /* 0xF8-0xFB */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER,
        /* 0xFC-0xFF */    LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER, LOWERCASE_LETTER
    };

    public static int getType(int codePoint) {
        if (isBmpCodePoint(codePoint) && isSurrogate((char) codePoint)) {
            return SURROGATE;
        }
        if (codePoint >= 0 && codePoint < LATIN1_TYPES.length) {
            return LATIN1_TYPES[codePoint];
        }
        // Above ASCII this runtime carries no category table, so answer from
        // the primitives it does implement instead of failing the call. The
        // code points isWhitespace() knows about individually are named here:
        // they are not all separators, and the two that are come from
        // different categories.
        if (codePoint == 0x2028) {
            return LINE_SEPARATOR;
        }
        if (codePoint == 0x2029) {
            return PARAGRAPH_SEPARATOR;
        }
        if (codePoint == 0x180E) {
            return FORMAT;
        }
        if (isLowerCase(codePoint)) {
            return LOWERCASE_LETTER;
        }
        if (isUpperCase(codePoint)) {
            return UPPERCASE_LETTER;
        }
        if (isDigit(codePoint)) {
            return DECIMAL_DIGIT_NUMBER;
        }
        if (isTitleCaseLetter(codePoint)) {
            return TITLECASE_LETTER;
        }
        if (isSpaceChar(codePoint) || isWhitespace(codePoint)) {
            return SPACE_SEPARATOR;
        }
        if (isScriptLetter(codePoint)) {
            // Without a case table above Latin-1 the letters of the scripts
            // below cannot be told apart by case, but they are letters: this
            // is what makes isLetter, isLetterOrDigit and the identifier tests
            // answer for Greek, Cyrillic, Hebrew, Arabic, the CJK ideographs,
            // kana and Hangul.
            return OTHER_LETTER;
        }
        return UNASSIGNED;
    }

    private static boolean isTitleCaseLetter(int c) {
        return c == 0x1c5 || c == 0x1c8 || c == 0x1cb || c == 0x1f2
                || c >= 0x1f88 && c <= 0x1f8f || c >= 0x1f98 && c <= 0x1f9f
                || c >= 0x1fa8 && c <= 0x1faf || c == 0x1fbc || c == 0x1fcc || c == 0x1ffc;
    }

    // The letters of the scripts above Latin-1, as inclusive [first, last]
    // pairs in ascending order: the maximal runs that Character.isLetter
    // answers true for in JDK 21 (Unicode 15), inside the Latin Extended,
    // Greek, Cyrillic, Armenian, Hebrew, Arabic, Devanagari, Thai, Georgian,
    // Latin and Greek Extended Additional, kana, CJK, Hangul, fullwidth Latin
    // and CJK extension B-G blocks. Generated from the JDK's own data rather
    // than written by hand, so the unassigned holes and the symbols between
    // the letters are left out exactly; scripts outside those blocks are not
    // covered at all. Every block is taken whole, so a letter of an
    // advertised script cannot be missing; regenerate with a loop over those
    // block ranges calling Character.isLetter on JDK 21.
    private static final int[] SCRIPT_LETTERS = {
            0x100, 0x24f, 0x370, 0x374, 0x376, 0x377, 0x37a, 0x37d,
            0x37f, 0x37f, 0x386, 0x386, 0x388, 0x38a, 0x38c, 0x38c,
            0x38e, 0x3a1, 0x3a3, 0x3f5, 0x3f7, 0x481, 0x48a, 0x52f,
            0x531, 0x556, 0x559, 0x559, 0x560, 0x588, 0x5d0, 0x5ea,
            0x5ef, 0x5f2, 0x620, 0x64a, 0x66e, 0x66f, 0x671, 0x6d3,
            0x6d5, 0x6d5, 0x6e5, 0x6e6, 0x6ee, 0x6ef, 0x6fa, 0x6fc,
            0x6ff, 0x6ff, 0x904, 0x939, 0x93d, 0x93d, 0x950, 0x950,
            0x958, 0x961, 0x971, 0x97f, 0xe01, 0xe30, 0xe32, 0xe33,
            0xe40, 0xe46, 0x10a0, 0x10c5, 0x10c7, 0x10c7, 0x10cd, 0x10cd,
            0x10d0, 0x10fa, 0x10fc, 0x10ff, 0x1e00, 0x1f15, 0x1f18, 0x1f1d,
            0x1f20, 0x1f45, 0x1f48, 0x1f4d, 0x1f50, 0x1f57, 0x1f59, 0x1f59,
            0x1f5b, 0x1f5b, 0x1f5d, 0x1f5d, 0x1f5f, 0x1f7d, 0x1f80, 0x1fb4,
            0x1fb6, 0x1fbc, 0x1fbe, 0x1fbe, 0x1fc2, 0x1fc4, 0x1fc6, 0x1fcc,
            0x1fd0, 0x1fd3, 0x1fd6, 0x1fdb, 0x1fe0, 0x1fec, 0x1ff2, 0x1ff4,
            0x1ff6, 0x1ffc, 0x3041, 0x3096, 0x309d, 0x309f, 0x30a1, 0x30fa,
            0x30fc, 0x30ff, 0x3400, 0x4dbf, 0x4e00, 0x9fff, 0xac00, 0xd7a3,
            0xf900, 0xfa6d, 0xfa70, 0xfad9, 0xff21, 0xff3a, 0xff41, 0xff5a,
            0xff66, 0xffbe, 0xffc2, 0xffc7, 0xffca, 0xffcf, 0xffd2, 0xffd7,
            0xffda, 0xffdc, 0x20000, 0x2a6df, 0x2a700, 0x2b739, 0x2b740, 0x2b81d,
            0x2b820, 0x2cea1, 0x2ceb0, 0x2ebe0, 0x2f800, 0x2fa1d, 0x30000, 0x3134a
    };

    private static boolean isScriptLetter(int c) {
        int lo = 0;
        int hi = SCRIPT_LETTERS.length / 2 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (c < SCRIPT_LETTERS[2 * mid]) {
                hi = mid - 1;
            } else if (c > SCRIPT_LETTERS[2 * mid + 1]) {
                lo = mid + 1;
            } else {
                return true;
            }
        }
        return false;
    }
    
    /**
     * Returns true if the given code point is a Unicode whitespace character.
     * The exact set of characters considered as whitespace varies with Unicode version.
     * Note that non-breaking spaces are not considered whitespace.
     * Note also that line separators are considered whitespace; see {@link #isSpaceChar}
     * for an alternative.
     */
    public static boolean isWhitespace(int codePoint) {
        // We don't just call into icu4c because of the JNI overhead. Ideally we'd fix that.
        // Any ASCII whitespace character?
        if ((codePoint >= 0x1c && codePoint <= 0x20) || (codePoint >= 0x09 && codePoint <= 0x0d)) {
            return true;
        }
        if (codePoint < 0x1000) {
            return false;
        }
        // OGHAM SPACE MARK. MONGOLIAN VOWEL SEPARATOR (U+180E) has been a
        // format character, not a space, since Unicode 6.3.
        if (codePoint == 0x1680) {
            return true;
        }
        if (codePoint < 0x2000) {
            return false;
        }
        // Exclude General Punctuation's non-breaking spaces (which includes FIGURE SPACE).
        if (codePoint == 0x2007 || codePoint == 0x202f) {
            return false;
        }
        if (codePoint <= 0xffff) {
            // Other whitespace from General Punctuation...
            return codePoint <= 0x200a || codePoint == 0x2028 || codePoint == 0x2029 || codePoint == 0x205f ||
                codePoint == 0x3000; // ...or CJK Symbols and Punctuation?
        }
        // Let icu4c worry about non-BMP code points.
        return false;
    }

    public int compareTo(Character another) {
        // Was toString().compareTo(String.valueOf(another.value)), which allocated two
        // Strings per comparison -- on the TreeMap path, for every probe. String.compareTo
        // of two length-one strings IS c1 - c2, so this is the same value with no garbage.
        return cn1Value() - another.cn1Value();
    }

    private static String _codepointToString(int cp) {
        StringBuilder sb = new StringBuilder();
        if (isBmpCodePoint(cp)) {
            sb.append((char) cp);
        } else if (isValidCodePoint(cp)) {
            sb.append(highSurrogate(cp));
            sb.append(lowSurrogate(cp));
        } else {
            sb.append('?');
        }
        return sb.toString();
    }

    public static int toTitleCase(int codePoint) {
        return _codepointToString(codePoint).charAt(0);
    }

    public static char toTitleCase(char c) {
        return String.valueOf(c).toUpperCase().charAt(0);
    }

    // ---------------------------------------------------------------------
    // The members of the JDK's Character the class did not have, in plain
    // Java over the classification above.
    // ---------------------------------------------------------------------

    /// The size of a char in bytes.
    public static final int BYTES = 2;

    /// Throws the JDK's exception for a value that is not a code point.
    static void checkCodePoint(int codePoint) {
        if (!isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("Not a valid Unicode code point: 0x" + upperHex(codePoint));
        }
    }

    private static String upperHex(int value) {
        String digits = "0123456789ABCDEF";
        char[] out = new char[8];
        int at = 8;
        do {
            out[--at] = digits.charAt(value & 0xf);
            value >>>= 4;
        } while (value != 0);
        return new String(out, at, 8 - at);
    }

    /// A one-char string of `c`.
    public static String toString(char c) {
        return String.valueOf(c);
    }

    /// The string of the code point: one char, or a surrogate pair.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: if it is not a valid code point
    public static String toString(int codePoint) {
        checkCodePoint(codePoint);
        if (codePoint < MIN_SUPPLEMENTARY_CODE_POINT) {
            return String.valueOf((char) codePoint);
        }
        return new String(new char[] {highSurrogate(codePoint), lowSurrogate(codePoint)});
    }

    /// The char itself, as the JDK hashes it.
    public static int hashCode(char value) {
        return value;
    }

    /// `x - y`.
    public static int compare(char x, char y) {
        return x - y;
    }

    /// Whether the char is an ISO control character: U+0000 to U+001F or
    /// U+007F to U+009F.
    public static boolean isISOControl(char ch) {
        return isISOControl((int) ch);
    }

    /// Whether the code point is an ISO control character.
    public static boolean isISOControl(int codePoint) {
        return codePoint >= 0 && codePoint <= 0x1f || codePoint >= 0x7f && codePoint <= 0x9f;
    }

    /// The char of `digit` in `radix`, a lower case letter from 10 on, or
    /// U+0000 when either is out of range.
    public static char forDigit(int digit, int radix) {
        if (radix < MIN_RADIX || radix > MAX_RADIX || digit < 0 || digit >= radix) {
            return '\0';
        }
        return (char) (digit < 10 ? '0' + digit : 'a' + digit - 10);
    }

    /// The value of a digit, or of a Latin letter read as a digit of base
    /// 36, or of a numeric symbol this runtime knows (superscripts,
    /// subscripts, Roman numerals, circled numbers); -2 for a vulgar fraction,
    /// which has a value but not an integral one; otherwise -1.
    public static int getNumericValue(char ch) {
        return getNumericValue((int) ch);
    }

    /// The value of a digit, or of a Latin letter read as a digit of base
    /// 36, or of a numeric symbol this runtime knows (superscripts,
    /// subscripts, Roman numerals, circled numbers); -2 for a vulgar fraction,
    /// which has a value but not an integral one; otherwise -1.
    public static int getNumericValue(int codePoint) {
        int value = digit(codePoint, MAX_RADIX);
        return value >= 0 || codePoint < 0xb2 ? value : numericSymbolValue(codePoint);
    }

    /// Ranges of numeric symbols as {first, last, value of first}; each code
    /// point after the first is worth one more. A first value of -2 marks a
    /// range of fractions, all of them -2.
    private static final int[] NUMERIC_RANGES = {
        0x00b2, 0x00b3, 2,
        0x00b9, 0x00b9, 1,
        0x00bc, 0x00be, -2,
        0x2070, 0x2070, 0,
        0x2074, 0x2079, 4,
        0x2080, 0x2089, 0,
        0x2150, 0x215e, -2,
        0x215f, 0x215f, 1,
        0x2160, 0x216b, 1,
        0x2170, 0x217b, 1,
        0x2460, 0x2473, 1,
        0x2474, 0x2487, 1,
        0x2488, 0x249b, 1,
        0x24ea, 0x24ea, 0,
        0x24eb, 0x24f4, 11,
        0x24f5, 0x24fe, 1,
        0x24ff, 0x24ff, 0,
        0x2776, 0x277f, 1,
        0x2780, 0x2789, 1,
        0x278a, 0x2793, 1
    };

    private static int numericSymbolValue(int codePoint) {
        for (int i = 0; i < NUMERIC_RANGES.length; i += 3) {
            if (codePoint >= NUMERIC_RANGES[i] && codePoint <= NUMERIC_RANGES[i + 1]) {
                int first = NUMERIC_RANGES[i + 2];
                return first == -2 ? -2 : first + codePoint - NUMERIC_RANGES[i];
            }
        }
        // The Roman numerals past twelve: L, C, D and M, upper and lower case.
        if (codePoint >= 0x216c && codePoint <= 0x216f || codePoint >= 0x217c && codePoint <= 0x217f) {
            int k = (codePoint - 0x216c) % 16;
            return k == 0 ? 50 : k == 1 ? 100 : k == 2 ? 500 : 1000;
        }
        return -1;
    }

    /// Whether the code point is alphabetic. This runtime answers as for
    /// `isLetter`.
    public static boolean isAlphabetic(int codePoint) {
        return isLetter(codePoint);
    }

    /// Whether the char has a category in this runtime's classification.
    public static boolean isDefined(char ch) {
        return isDefined((int) ch);
    }

    /// Whether the code point has a category in this runtime's
    /// classification. Above Latin-1 that classification is partial, so an
    /// assigned symbol it does not know answers false.
    public static boolean isDefined(int codePoint) {
        return getType(codePoint) != UNASSIGNED;
    }

    /// Whether the code point is a CJK ideograph.
    ///
    /// The blocks whole, unassigned gaps included: which code points inside
    /// them are assigned moves with every Unicode release (JDK 8 and JDK 21
    /// answer differently), and this runtime carries no per-version table.
    public static boolean isIdeographic(int codePoint) {
        return codePoint >= 0x3400 && codePoint <= 0x4dbf || codePoint >= 0x4e00 && codePoint <= 0x9fff
                || codePoint >= 0xf900 && codePoint <= 0xfaff || codePoint >= 0x20000 && codePoint <= 0x3134a
                || codePoint == 0x3006 || codePoint == 0x3007 || codePoint >= 0x3021 && codePoint <= 0x3029
                || codePoint >= 0x3038 && codePoint <= 0x303a;
    }

    /// Whether the char is a title case letter.
    public static boolean isTitleCase(char ch) {
        return isTitleCaseLetter(ch);
    }

    /// Whether the code point is a title case letter.
    public static boolean isTitleCase(int codePoint) {
        return isTitleCaseLetter(codePoint);
    }

    /// Whether the char is mirrored in right-to-left text: the ASCII
    /// brackets and the guillemets.
    public static boolean isMirrored(char ch) {
        return isMirrored((int) ch);
    }

    /// Whether the code point is mirrored in right-to-left text. This
    /// runtime knows the ASCII brackets and the guillemets.
    public static boolean isMirrored(int codePoint) {
        switch (codePoint) {
            case '(':
            case ')':
            case '<':
            case '>':
            case '[':
            case ']':
            case '{':
            case '}':
            case 0xab:
            case 0xbb:
                return true;
            default:
                return false;
        }
    }

    /// The ISO-LATIN-1 white space of the old JDK: tab, line feed, form feed,
    /// carriage return and space.
    @Deprecated
    public static boolean isSpace(char ch) {
        return ch == ' ' || ch == '\t' || ch == '\n' || ch == '\f' || ch == '\r';
    }

    /// As `isJavaIdentifierStart(char)`.
    @Deprecated
    public static boolean isJavaLetter(char ch) {
        return isJavaIdentifierStart(ch);
    }

    /// As `isJavaIdentifierPart(char)`.
    @Deprecated
    public static boolean isJavaLetterOrDigit(char ch) {
        return isJavaIdentifierPart(ch);
    }

    /// Whether the char may start a Unicode identifier.
    public static boolean isUnicodeIdentifierStart(char ch) {
        return isUnicodeIdentifierStart((int) ch);
    }

    /// Whether the code point may start a Unicode identifier: a letter.
    public static boolean isUnicodeIdentifierStart(int codePoint) {
        return isLetter(codePoint);
    }

    /// Whether the char may continue a Unicode identifier.
    public static boolean isUnicodeIdentifierPart(char ch) {
        return isUnicodeIdentifierPart((int) ch);
    }

    /// Whether the code point may continue a Unicode identifier: a letter, a
    /// digit, connecting punctuation or an ignorable character.
    public static boolean isUnicodeIdentifierPart(int codePoint) {
        return isLetterOrDigit(codePoint) || getType(codePoint) == CONNECTOR_PUNCTUATION
                || isIdentifierIgnorable(codePoint);
    }
}


class UnicodeHelper {
    private UnicodeHelper() {
    }

    static char hexDigit(int value) {
        return value < 10 ? (char) ('0' + value) : (char) ('A' + value);
    }

    static int valueOfHexDigit(char digit) {
        return digit <= '9' ? digit - '0' : digit - 'A' + 10;
    }

    public static class Range {
        public final int start;
        public final int end;
        public final byte[] data;

        public Range(int start, int end, byte[] data) {
            this.start = start;
            this.end = end;
            this.data = data;
        }
    }

    public static String encodeIntPairsDiff(int[] data) {
        StringBuilder sb = new StringBuilder();
        Base46.encodeUnsigned(sb, data.length / 2);
        int lastKey = 0;
        int lastValue = 0;
        for (int i = 0; i < data.length; i += 2) {
            int key = data[i];
            int value = data[i + 1];
            Base46.encode(sb, key - lastKey);
            Base46.encode(sb, value - lastValue);
            lastKey = key;
            lastValue = value;
        }
        return sb.toString();
    }

    public static int[] decodeIntPairsDiff(String text) {
        CharFlow flow = new CharFlow(text.toCharArray());
        int sz = Base46.decodeUnsigned(flow);
        int[] data = new int[sz * 2];
        int j = 0;
        int lastKey = 0;
        int lastValue = 0;
        for (int i = 0; i < sz; i++) {
            lastKey += Base46.decode(flow);
            lastValue += Base46.decode(flow);
            data[j++] = lastKey;
            data[j++] = lastValue;
        }
        return data;
    }

    public static String encodeIntDiff(int[] data) {
        StringBuilder sb = new StringBuilder();
        Base46.encodeUnsigned(sb, data.length);
        int last = 0;
        for (int i = 0; i < data.length; i++) {
            int v = data[i];
            Base46.encode(sb, v - last);
            last = v;
        }
        return sb.toString();
    }

    public static int[] decodeIntDiff(String text) {
        CharFlow flow = new CharFlow(text.toCharArray());
        int sz = Base46.decodeUnsigned(flow);
        int[] data = new int[sz];
        int last = 0;
        for (int i = 0; i < sz; i++) {
            last += Base46.decode(flow);
            data[i] = last;
        }
        return data;
    }

    public static char encodeByte(byte b) {
        if (b < '\"' - ' ') {
            return (char) (b + ' ');
        } else if (b < '\\' - ' ' - 1) {
            return (char) (b + ' ' + 1);
        } else {
            return (char) (b + ' ' + 2);
        }
    }

    public static byte decodeByte(char c) {
        if (c > '\\') {
            return (byte) (c - ' ' - 2);
        } else if (c > '"') {
            return (byte) (c - ' ' - 1);
        } else {
            return (byte) (c - ' ');
        }
    }

    public static String compressRle(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length;) {
            byte b = bytes[i];
            if (i < bytes.length - 1 && b == bytes[i + 1]) {
                int count = 0;
                while (count < 16384 && bytes[i + count] == b) {
                    ++count;
                }
                i += count;
                if (count < 80) {
                    sb.append(UnicodeHelper.encodeByte((byte) (b + 32)));
                    sb.append(UnicodeHelper.encodeByte((byte) count));
                } else {
                    sb.append(UnicodeHelper.encodeByte((byte) 64));
                    sb.append(UnicodeHelper.encodeByte(b));
                    for (int j = 0; j < 3; ++j) {
                        sb.append(UnicodeHelper.encodeByte((byte) (count & 0x3F)));
                        count /= 0x40;
                    }
                }
            } else {
                sb.append(UnicodeHelper.encodeByte(bytes[i++]));
            }
        }
        return sb.toString();
    }

    public static Range[] extractRle(String encoded) {
        Range[] ranges = new Range[16384];
        byte[] buffer = new byte[16384];
        int index = 0;
        int rangeIndex = 0;
        int codePoint = 0;
        for (int i = 0; i < encoded.length(); ++i) {
            byte b = decodeByte(encoded.charAt(i));
            int count;
            if (b == 64) {
                b = decodeByte(encoded.charAt(++i));
                count = 0;
                int pos = 1;
                for (int j = 0; j < 3; ++j) {
                    byte digit = decodeByte(encoded.charAt(++i));
                    count |= pos * digit;
                    pos *= 0x40;
                }
            } else if (b >= 32) {
                b -= 32;
                count = decodeByte(encoded.charAt(++i));
            } else {
                count = 1;
            }
            if (b != 0 || count < 128) {
                if (index + count >= buffer.length) {
                    ranges[rangeIndex++] = new Range(codePoint, codePoint + index, Arrays.copyOf(buffer, index));
                    codePoint += index + count;
                    index = 0;
                }
                while (count-- > 0) {
                    buffer[index++] = b;
                }
            } else {
                if (index > 0) {
                    ranges[rangeIndex++] = new Range(codePoint, codePoint + index, Arrays.copyOf(buffer, index));
                }
                codePoint += index + count;
                index = 0;
            }
        }
        return Arrays.copyOf(ranges, rangeIndex);
    }
    
    
}

/*
 *  Copyright 2015 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
class CharFlow {
    public final char[] characters;
    public int pointer;

    public CharFlow(char[] characters) {
        this.characters = characters;
    }
}

/**
 * <p>Base47 encoding is best fit for encoding varible length numbers in JavaScript strings.</p>
 *
 * <p>47 = (int)(93 / 2), where 94 is the number of ASCII characters representable in JavaScript string
 * without escaping. These characters are encoded by one byte in UTF-8 charset. All other character require
 * either escaping or two or more bytes in UTF-8.</p>
 *
 * <p>We divide 93 by 2 for the following trick. Representing integers takes 5 bytes in Base93. However,
 * we often need smaller integers that might be represented by one or two bytes. By each Base93 digit we
 * can encode both part of the number and a flag indicating whether the number contains one more digit.</p>
 */
final class Base46 {
    private Base46() {
    }

    public static void encodeUnsigned(StringBuilder sb, int number) {
        boolean hasMore;
        do {
            int digit = number % 46;
            number /= 46;
            hasMore = number > 0;
            digit = digit * 2 + (hasMore ? 1 : 0);
            sb.append(encodeDigit(digit));
        } while (hasMore);
    }

    public static void encode(StringBuilder sb, int number) {
        encodeUnsigned(sb, Math.abs(number) * 2 + (number >= 0 ? 0 : 1));
    }

    public static void encodeUnsigned(StringBuilder sb, long number) {
        boolean hasMore;
        do {
            int digit = (int) (number % 46);
            number /= 46;
            hasMore = number > 0;
            digit = digit * 2 + (hasMore ? 1 : 0);
            sb.append(encodeDigit(digit));
        } while (hasMore);
    }

    public static void encode(StringBuilder sb, long number) {
        encodeUnsigned(sb, Math.abs(number) * 2 + (number >= 0 ? 0 : 1));
    }

    public static int decodeUnsigned(CharFlow seq) {
        int number = 0;
        int pos = 1;
        boolean hasMore;
        do {
            int digit = decodeDigit(seq.characters[seq.pointer++]);
            hasMore = digit % 2 == 1;
            number += pos * (digit / 2);
            pos *= 46;
        } while (hasMore);
        return number;
    }

    public static int decode(CharFlow seq) {
        int number = decodeUnsigned(seq);
        int result = number / 2;
        if (number % 2 != 0) {
            result = -result;
        }
        return result;
    }

    public static long decodeUnsignedLong(CharFlow seq) {
        long number = 0;
        long pos = 1;
        boolean hasMore;
        do {
            int digit = decodeDigit(seq.characters[seq.pointer++]);
            hasMore = digit % 2 == 1;
            number += pos * (digit / 2);
            pos *= 46;
        } while (hasMore);
        return number;
    }

    public static long decodeLong(CharFlow seq) {
        long number = decodeUnsigned(seq);
        long result = number / 2;
        if (number % 2 != 0) {
            result = -result;
        }
        return result;
    }

    public static char encodeDigit(int digit) {
        if (digit < 2) {
            return (char) (digit + ' ');
        } else if (digit < 59) {
            return (char) (digit + 1 + ' ');
        } else {
            return (char) (digit + 2 + ' ');
        }
    }

    public static int decodeDigit(char c) {
        if (c < '"') {
            return c - ' ';
        } else if (c < '\\') {
            return c - ' ' - 1;
        } else {
            return c - ' ' - 2;
        }
    }



}
