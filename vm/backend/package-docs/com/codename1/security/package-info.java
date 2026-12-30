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
/// The part of the client's cryptography a server shares with it: the
/// portable Java digests and message authentication codes, and the one-time
/// passwords built on them.
///
/// - [Otp] -- RFC 4226 and RFC 6238 one-time passwords: the codes an
///   authenticator application shows. Being the same class the client runs,
///   a code made on a device is the code a server expects.
/// - [Base32] -- the encoding an authenticator's shared secret travels in.
/// - [Hash] / [Hmac] -- MD5, SHA-1, the SHA-2 family, SHA3-256 and Keccak-256
///   (Ethereum's hash), and HMAC over each, written in Java. They are what
///   [Otp] computes with.
/// - [Secp256k1] -- ECDSA over the curve of Bitcoin and Ethereum: key
///   derivation, deterministic low-S signing, verification and public key
///   recovery. A server can sign a chain transaction, or check the signature
///   a wallet made on the device, with the class the device used.
/// - [Schnorr] and [Ed25519] -- BIP-340 signatures (Bitcoin's Taproot) and
///   RFC 8032 signatures (Solana and many protocols beside).
/// - [Pbkdf2] -- the key derivation behind a BIP-39 recovery phrase.
/// - [Argon2] -- the password hash of RFC 9106. The backend's Argon2PasswordEncoder computes
///   with it.
/// - [CryptoBatch] -- many verifications or hashes in one call: the deposits
///   of a block an exchange scans. Each entry gets the single call's answer.
/// - [CertificateRequest] -- PKCS#10 certificate signing requests. A headless
///   device enrolls for its mutual TLS client certificate with it, signing
///   through [com.codename1.backend.Crypto].
///
/// Where native kernels are compiled in -- a packaged ParparVM server -- the
/// curves, the hashes and the batches run in C through [CryptoEngine], a
/// batch on every core; the bytes are the same as the Java implementation's.
///
/// A server reaches for these to verify a second factor and for little else.
/// What a request path computes -- a password hash, a token's signature, a
/// digest of something large -- goes through
/// [com.codename1.backend.Crypto], which is OpenSSL in a packaged server and
/// several times faster.
///
/// The client has more in this package -- ciphers, signatures, key storage --
/// which a server does not: see the client API reference.
package com.codename1.security;
