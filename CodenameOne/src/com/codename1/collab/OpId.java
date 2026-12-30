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
package com.codename1.collab;

/// The identity of one operation: the replica that made it and that replica's
/// Lamport counter when it did.
///
/// Ids are totally ordered, counter first and replica second, so every replica
/// sorts concurrent operations the same way without talking to the others. That
/// order is what makes two replicas that saw the same operations converge on the
/// same content.
@com.codename1.impl.SharedWithBackend
public final class OpId implements Comparable<OpId> {
    private final String replica;
    private final long counter;

    static final long MAX_COUNTER = 1L << 53;

    /// Creates an id.
    ///
    /// #### Parameters
    ///
    /// - `replica`: the replica that made the operation; never null or empty,
    ///   and free of `,`, `=`, backslashes, tabs and line breaks, which the text
    ///   forms in `OpCodec` use as separators
    ///
    /// - `counter`: the replica's Lamport counter, 1 to 2^53
    public OpId(String replica, long counter) {
        if (!isValidReplica(replica)) {
            throw new IllegalArgumentException("Bad replica id: " + replica);
        }
        // A replica's clock jumps to the highest counter it receives, so a counter near
        // Long.MAX_VALUE from a peer would make the next local one wrap negative and sort
        // before its own origin, and replicas would diverge. 2^53 is more edits than any
        // document makes, and still exact as a JavaScript number.
        if (counter < 1 || counter > MAX_COUNTER) {
            throw new IllegalArgumentException("Counter out of range: " + counter);
        }
        this.replica = replica;
        this.counter = counter;
    }

    /// True when `replica` can name a replica.
    ///
    /// #### Parameters
    ///
    /// - `replica`: the candidate
    ///
    /// #### Returns
    ///
    /// whether `OpId` accepts it
    public static boolean isValidReplica(String replica) {
        if (replica == null || replica.length() == 0) {
            return false;
        }
        for (int i = 0; i < replica.length(); i++) {
            char c = replica.charAt(i);
            if (c == ',' || c == '=' || c == '\\' || c == '\t' || c == '\n' || c == '\r') {
                return false;
            }
            if (c >= 0xD800 && c <= 0xDFFF) {
                // half a character on its own does not survive UTF-8, and an id that changes
                // on the way is another replica's
                if (c >= 0xDC00 || i + 1 == replica.length() || replica.charAt(i + 1) < 0xDC00
                        || replica.charAt(i + 1) > 0xDFFF) {
                    return false;
                }
                i++; //NOPMD AvoidReassigningLoopVariables - past the second half
            }
        }
        return true;
    }

    /// The replica that made the operation.
    ///
    /// #### Returns
    ///
    /// the replica id
    public String getReplica() {
        return replica;
    }

    /// The Lamport counter the operation was made at.
    ///
    /// #### Returns
    ///
    /// the counter
    public long getCounter() {
        return counter;
    }

    @Override
    public int compareTo(OpId o) {
        if (counter != o.counter) {
            return counter < o.counter ? -1 : 1;
        }
        return replica.compareTo(o.replica);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof OpId)) {
            return false;
        }
        OpId other = (OpId) o;
        return counter == other.counter && replica.equals(other.replica);
    }

    @Override
    public int hashCode() {
        return replica.hashCode() * 31 + (int) (counter ^ (counter >>> 32));
    }

    /// The id as `counter@replica`, the form `parse` reads back.
    ///
    /// #### Returns
    ///
    /// the text form
    @Override
    public String toString() {
        return counter + "@" + replica;
    }

    /// Reads an id written by `toString`.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text form, or null
    ///
    /// #### Returns
    ///
    /// the id, or null when `s` is null or empty
    public static OpId parse(String s) {
        if (s == null || s.length() == 0) {
            return null;
        }
        int at = s.indexOf('@');
        if (at <= 0) {
            throw new IllegalArgumentException("Not an operation id: " + s);
        }
        return new OpId(s.substring(at + 1), Long.parseLong(s.substring(0, at)));
    }
}
