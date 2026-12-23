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
/**
 * A string buffer implements a mutable sequence of characters. A string buffer is like a String, but can be modified. At any point in time it contains some particular sequence of characters, but the length and content of the sequence can be changed through certain method calls.
 * String buffers are safe for use by multiple threads. The methods are synchronized where necessary so that all the operations on any particular instance behave as if they occur in some serial order that is consistent with the order of the method calls made by each of the individual threads involved.
 * String buffers are used by the compiler to implement the binary string concatenation operator +. For example, the code:
 * is compiled to the equivalent of:
 * The principal operations on a StringBuffer are the append and insert methods, which are overloaded so as to accept data of any type. Each effectively converts a given datum to a string and then appends or inserts the characters of that string to the string buffer. The append method always adds these characters at the end of the buffer; the insert method adds the characters at a specified point.
 * For example, if z refers to a string buffer object whose current contents are "start", then the method call z.append("le") would cause the string buffer to contain "startle", whereas z.insert(4, "le") would alter the string buffer to contain "starlet".
 * In general, if sb refers to an instance of a StringBuffer, then sb.append(x) has the same effect as sb.insert(sb.length(),x).
 * Every string buffer has a capacity. As long as the length of the character sequence contained in the string buffer does not exceed the capacity, it is not necessary to allocate a new internal buffer array. If the internal buffer overflows, it is automatically made larger.
 * Since: JDK1.0, CLDC 1.0 See Also:ByteArrayOutputStream, String
 */
public final class StringBuffer implements CharSequence, Appendable, Comparable<StringBuffer>, java.io.Serializable {
    private StringBuilder internal;
    /**
     * Constructs a string buffer with no characters in it and an initial capacity of 16 characters.
     */
    public StringBuffer(){
         internal = new StringBuilder();
    }

    /**
     * Constructs a string buffer with no characters in it and an initial capacity specified by the length argument.
     * length - the initial capacity.
     * - if the length argument is less than 0.
     */
    public StringBuffer(int length){
         internal = new StringBuilder(length);
    }

    /**
     * Constructs a string buffer so that it represents the same sequence of characters as the string argument; in other words, the initial contents of the string buffer is a copy of the argument string. The initial capacity of the string buffer is 16 plus the length of the string argument.
     * str - the initial contents of the buffer.
     */
    public StringBuffer(java.lang.String str){
        internal = new StringBuilder(str);
    }

    /**
     * Appends the string representation of the boolean argument to the string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(boolean b){
        internal.append(b);
        return this; 
    }

    /**
     * Appends the string representation of the char argument to this string buffer.
     * The argument is appended to the contents of this string buffer. The length of this string buffer increases by 1.
     * The overall effect is exactly as if the argument were converted to a string by the method String.valueOf(char) and the character in that string were then appended to this StringBuffer object.
     */
    public synchronized java.lang.StringBuffer append(char c){
        internal.append(c);
        return this; 
    }

    // PUBLIC, and that keyword is load-bearing. Overload resolution picks the most
    // specific APPLICABLE method, and a package-private one is not applicable from
    // outside java.lang -- so while this compiled and existed, every caller outside
    // this package silently bound append(char[]) to append(Object) and appended
    // "[C@1b6d3586" instead of the characters. No link error, no crash: right in the
    // simulator (a real JDK) and wrong on the device. SbLatin1T caught it.
    public synchronized java.lang.StringBuffer append(char[] str){
        internal.append(str);
        return this; 
    }

    /**
     * Appends the string representation of a subarray of the char array argument to this string buffer.
     * Characters of the character array str, starting at index offset, are appended, in order, to the contents of this string buffer. The length of this string buffer increases by the value of len.
     * The overall effect is exactly as if the arguments were converted to a string by the method String.valueOf(char[],int,int) and the characters of that string were then appended to this StringBuffer object.
     */
    public synchronized java.lang.StringBuffer append(char[] str, int offset, int len){
        internal.append(str, offset, len);
        return this; 
    }

    /**
     * Appends the string representation of the double argument to this string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(double d){
        internal.append(d);
        return this; 
    }

    /**
     * Appends the string representation of the float argument to this string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(float f){
        internal.append(f);
        return this; 
    }

    /**
     * Appends the string representation of the int argument to this string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(int i){
        internal.append(i);
        return this; 
    }

    /**
     * Appends the string representation of the long argument to this string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(long l){
        internal.append(l);
        return this; 
    }

    /**
     * Appends the string representation of the Object argument to this string buffer.
     * The argument is converted to a string as if by the method String.valueOf, and the characters of that string are then appended to this string buffer.
     */
    public synchronized java.lang.StringBuffer append(java.lang.Object obj){
        internal.append(obj);
        return this; 
    }
    
    /**
     * Appends the string to this string buffer.
     * The characters of the String argument are appended, in order, to the contents of this string buffer, increasing the length of this string buffer by the length of the argument. If str is null, then the four characters "null" are appended to this string buffer.
     * Let n be the length of the old character sequence, the one contained in the string buffer just prior to execution of the append method. Then the character at index k in the new character sequence is equal to the character at index k in the old character sequence, if k is less than n; otherwise, it is equal to the character at index k-n in the argument str.
     */
    public synchronized java.lang.StringBuffer append(java.lang.String str){
        internal.append(str);
        return this; 
    }

    /**
     * Returns the current capacity of the String buffer. The capacity is the amount of storage available for newly inserted characters; beyond which an allocation will occur.
     */
    public synchronized int capacity(){
        return internal.capacity(); 
    }

    /**
     * The specified character of the sequence currently represented by the string buffer, as indicated by the index argument, is returned. The first character of a string buffer is at index 0, the next at index 1, and so on, for array indexing.
     * The index argument must be greater than or equal to 0, and less than the length of this string buffer.
     */
    public synchronized char charAt(int index){
        return internal.charAt(index);
    }

    /**
     * Removes the characters in a substring of this StringBuffer. The substring begins at the specified start and extends to the character at index end - 1 or to the end of the StringBuffer if no such character exists. If start is equal to end, no changes are made.
     */
    public synchronized java.lang.StringBuffer delete(int start, int end){
        internal.delete(start, end);
        return this; 
    }

    /**
     * Removes the character at the specified position in this StringBuffer (shortening the StringBuffer by one character).
     */
    public synchronized java.lang.StringBuffer deleteCharAt(int index){
        internal.deleteCharAt(index);
        return this; 
    }

    /**
     * Ensures that the capacity of the buffer is at least equal to the specified minimum. If the current capacity of this string buffer is less than the argument, then a new internal buffer is allocated with greater capacity. The new capacity is the larger of: The minimumCapacity argument. Twice the old capacity, plus 2. If the minimumCapacity argument is nonpositive, this method takes no action and simply returns.
     */
    public synchronized void ensureCapacity(int minimumCapacity){
        internal.ensureCapacity(minimumCapacity);
    }

    /**
     * Characters are copied from this string buffer into the destination character array dst. The first character to be copied is at index srcBegin; the last character to be copied is at index srcEnd-1. The total number of characters to be copied is srcEnd-srcBegin. The characters are copied into the subarray of dst starting at index dstBegin and ending at index:
     * dstbegin + (srcEnd-srcBegin) - 1
     */
    public synchronized void getChars(int srcBegin, int srcEnd, char[] dst, int dstBegin){
        internal.getChars(srcBegin, srcEnd, dst, dstBegin);
    }

    /**
     * Inserts the string representation of the boolean argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the indicated offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, boolean b){
        internal.insert(offset, b);
        return this; 
    }

    /**
     * Inserts the string representation of the char argument into this string buffer.
     * The second argument is inserted into the contents of this string buffer at the position indicated by offset. The length of this string buffer increases by one.
     * The overall effect is exactly as if the argument were converted to a string by the method String.valueOf(char) and the character in that string were then inserted into this StringBuffer object at the position indicated by offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, char c){
        internal.insert(offset, c);
        return this; 
    }

    /** See {@link #append(char[])}: package-private here silently rebound callers
     *  to insert(int, Object). */
    public synchronized java.lang.StringBuffer insert(int offset, char[] str){
        internal.insert(offset, str);
        return this; 
    }

    /**
     * Inserts the string representation of the double argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the indicated offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, double d){
        internal.insert(offset, d);
        return this; 
    }

    /**
     * Inserts the string representation of the float argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the indicated offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, float f){
        internal.insert(offset, f);
        return this; 
    }

    /**
     * Inserts the string representation of the second int argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the indicated offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, int i){
        internal.insert(offset, i);
        return this; 
    }

    /**
     * Inserts the string representation of the long argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the position indicated by offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, long l){
        internal.insert(offset, l);
        return this; 
    }

    /**
     * Inserts the string representation of the Object argument into this string buffer.
     * The second argument is converted to a string as if by the method String.valueOf, and the characters of that string are then inserted into this string buffer at the indicated offset.
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, java.lang.Object obj){
        internal.insert(offset, obj);
        return this; 
    }

    /**
     * Inserts the string into this string buffer.
     * The characters of the String argument are inserted, in order, into this string buffer at the indicated offset, moving up any characters originally above that position and increasing the length of this string buffer by the length of the argument. If str is null, then the four characters "null" are inserted into this string buffer.
     * The character at index k in the new character sequence is equal to: the character at index k in the old character sequence, if k is less than offset the character at index k-offset in the argument str, if k is not less than offset but is less than offset+str.length() the character at index k-str.length() in the old character sequence, if k is not less than offset+str.length()
     * The offset argument must be greater than or equal to 0, and less than or equal to the length of this string buffer.
     */
    public synchronized java.lang.StringBuffer insert(int offset, java.lang.String str){
        internal.insert(offset, str);
        return this; 
    }

    /**
     * Returns the length (character count) of this string buffer.
     */
    public synchronized int length(){
        return internal.length();
    }

    /**
     * The character sequence contained in this string buffer is replaced by the reverse of the sequence.
     * Let n be the length of the old character sequence, the one contained in the string buffer just prior to execution of the reverse method. Then the character at index k in the new character sequence is equal to the character at index n-k-1 in the old character sequence.
     */
    public synchronized java.lang.StringBuffer reverse(){
        internal = internal.reverse();
        return this; 
    }

    /**
     * The character at the specified index of this string buffer is set to ch. The string buffer is altered to represent a new character sequence that is identical to the old character sequence, except that it contains the character ch at position index.
     * The offset argument must be greater than or equal to 0, and less than the length of this string buffer.
     */
    public synchronized void setCharAt(int index, char ch){
        internal.setCharAt(index, ch);
    }

    /**
     * Sets the length of this string buffer. This string buffer is altered to represent a new character sequence whose length is specified by the argument. For every nonnegative index
     * less than newLength, the character at index
     * in the new character sequence is the same as the character at index
     * in the old sequence if
     * is less than the length of the old character sequence; otherwise, it is the null character '\u0000'. In other words, if the newLength argument is less than the current length of the string buffer, the string buffer is truncated to contain exactly the number of characters given by the newLength argument.
     * If the newLength argument is greater than or equal to the current length, sufficient null characters ('u0000') are appended to the string buffer so that length becomes the newLength argument.
     * The newLength argument must be greater than or equal to 0.
     */
    public synchronized void setLength(int newLength){
        internal.setLength(newLength);
    }

    /**
     * Converts to a string representing the data in this string buffer. A new String object is allocated and initialized to contain the character sequence currently represented by this string buffer. This String is then returned. Subsequent changes to the string buffer do not affect the contents of the String.
     * Implementation advice: This method can be coded so as to create a new String object without allocating new memory to hold a copy of the character sequence. Instead, the string can share the memory used by the string buffer. Any subsequent operation that alters the content or capacity of the string buffer must then make a copy of the internal buffer at that time. This strategy is effective for reducing the amount of memory allocated by a string concatenation operation when it is implemented using a string buffer.
     */
    public synchronized java.lang.String toString(){
        return internal.toString();
    }

    /// A buffer holding the characters of `cs`.
    public StringBuffer(java.lang.CharSequence cs) {
        internal = new StringBuilder(cs.toString());
    }

    public synchronized void trimToSize() {
        // do nothing: according to the 1.5 javadoc,
        // there is no garantee the buffer capacity will be reduced to
        // fit the actual size
    }

    public synchronized StringBuffer append(final java.lang.CharSequence cs) {
        internal.append(cs);
        return this;
    }

    public synchronized StringBuffer append(final java.lang.CharSequence cs, final int start, final int end) {
        internal.append(cs, start, end);
        return this;
    }

    public synchronized StringBuffer insert(final int offset, final java.lang.CharSequence cs) {
        internal.insert(offset, cs);
        return this;
    }

    public synchronized StringBuffer insert(final int offset, final CharSequence cs, final int start, final int end) {
        internal.insert(offset, cs, start, end);
        return this;
    }

    public synchronized CharSequence subSequence(int start, int end) {
        return internal.substring(start, end);
    }

    /// Appends the contents of `sb`, or `"null"`.
    public synchronized StringBuffer append(StringBuffer sb) {
        internal.append(sb == null ? "null" : sb.toString());
        return this;
    }

    /// Inserts `len` chars of `str` from `offset` at `index`.
    public synchronized StringBuffer insert(int index, char[] str, int offset, int len) {
        internal.insert(index, str, offset, len);
        return this;
    }

    /// Appends the code point, as one char or as a surrogate pair.
    public synchronized StringBuffer appendCodePoint(int codePoint) {
        internal.appendCodePoint(codePoint);
        return this;
    }

    /// The code point at `index`.
    public synchronized int codePointAt(int index) {
        return internal.codePointAt(index);
    }

    /// The code point that ends just before `index`.
    public synchronized int codePointBefore(int index) {
        return internal.codePointBefore(index);
    }

    /// The number of code points between `beginIndex` and `endIndex`.
    public synchronized int codePointCount(int beginIndex, int endIndex) {
        return internal.codePointCount(beginIndex, endIndex);
    }

    /// The index `codePointOffset` code points away from `index`.
    public synchronized int offsetByCodePoints(int index, int codePointOffset) {
        return internal.offsetByCodePoints(index, codePointOffset);
    }

    /// The first index of `str`, or -1.
    public synchronized int indexOf(String str) {
        return internal.indexOf(str);
    }

    /// The first index of `str` at or after `fromIndex`, or -1.
    public synchronized int indexOf(String str, int fromIndex) {
        return internal.indexOf(str, fromIndex);
    }

    /// The last index of `str`, or -1.
    public synchronized int lastIndexOf(String str) {
        return internal.lastIndexOf(str);
    }

    /// The last index of `str` at or before `fromIndex`, or -1.
    public synchronized int lastIndexOf(String str, int fromIndex) {
        return internal.lastIndexOf(str, fromIndex);
    }

    /// Replaces the characters from `start` to `end` with `str`.
    public synchronized StringBuffer replace(int start, int end, String str) {
        internal.replace(start, end, str);
        return this;
    }

    /// The characters from `start` to the end.
    public synchronized String substring(int start) {
        return internal.substring(start);
    }

    /// The characters from `start` to `end`.
    public synchronized String substring(int start, int end) {
        return internal.substring(start, end);
    }

    /// Appends the code point `count` times.
    public synchronized StringBuffer repeat(int codePoint, int count) {
        internal.repeat(codePoint, count);
        return this;
    }

    /// Appends `cs` `count` times.
    public synchronized StringBuffer repeat(CharSequence cs, int count) {
        internal.repeat(cs, count);
        return this;
    }

    /// Compares the contents lexicographically.
    public int compareTo(StringBuffer another) {
        // Snapshot the other buffer under its own lock first: holding this
        // one while reading that one would deadlock against a thread
        // comparing the pair the other way around. Identity is answered
        // first, so a buffer always compares equal to itself.
        if (another == this) {
            return 0;
        }
        String theirs = another.toString();
        synchronized (this) {
            return CharSequence.compare(this, theirs);
        }
    }


}
