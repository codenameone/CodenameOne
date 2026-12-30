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
package com.codenameone.developerguide.snippets;

import com.codename1.security.Argon2;
import com.codename1.security.HybridKem;
import com.codename1.security.HybridSignature;
import com.codename1.security.SecureRandom;

/** Compiled source snippets for the post-quantum and Argon2 parts of the Security guide chapter. */
public final class PostQuantumSnippets {
    private PostQuantumSnippets() {
    }

    /** Both sides end with the same key. */
    public static boolean kem() {
        // tag::hybrid-kem[]
        byte[][] recipient = HybridKem.generateKeyPair();    // {publicKey, privateKey}

        // The sender needs only the public key, and sends the second value.
        byte[][] sealed = HybridKem.encapsulate(recipient[0]);
        byte[] senderKey = sealed[0];
        byte[] ciphertext = sealed[1];

        byte[] recipientKey = HybridKem.decapsulate(recipient[1], ciphertext);
        // senderKey and recipientKey hold the same 32 bytes
        // end::hybrid-kem[]
        return java.util.Arrays.equals(senderKey, recipientKey);
    }

    /** A signature both algorithms have to accept. */
    public static boolean sign() {
        // tag::hybrid-signature[]
        byte[][] signer = HybridSignature.generateKeyPair(); // {publicKey, privateKey}
        byte[] document = "Pay 100 to Alice".getBytes();
        byte[] context = "invoice v1".getBytes();

        byte[] signature = HybridSignature.sign(signer[1], document, context);
        boolean valid = HybridSignature.verify(document, signature, signer[0], context);
        // end::hybrid-signature[]
        return valid;
    }

    /** A key from a password. */
    public static byte[] password() {
        // tag::argon2-derive[]
        byte[] password = "correct horse battery staple".getBytes();
        byte[] salt = SecureRandom.bytes(16);                // store it beside the result
        byte[] key = Argon2.argon2id(password, salt, 2, 19 * 1024, 1, 32);
        // end::argon2-derive[]
        return key;
    }
}
