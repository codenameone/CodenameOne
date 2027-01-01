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
package com.codename1.impl.office;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// The one door the document, workbook and presentation readers and writers go through for
/// password protection: [OoxmlCrypto] for DOCX, XLSX and PPTX, [OdfCrypto] for ODT, ODS and ODP.
public final class PackageCrypto {
    private PackageCrypto() {
    }

    /// The password Office uses for a file encrypted without one the user chose.
    public static final String DEFAULT_PASSWORD = "VelvetSweatshop";

    /// True when the file is an encrypted Office Open XML compound file.
    public static boolean isEncryptedOoxml(byte[] data) {
        return OoxmlCrypto.isEncrypted(data);
    }

    /// Returns the plain package: `data` itself when it is not encrypted.
    ///
    /// #### Throws
    ///
    /// - `com.codename1.io.EncryptedFileException`: when it is encrypted and `password` is
    ///   null or wrong
    /// - `IOException`: when it is damaged or uses an unsupported encryption
    public static byte[] unlock(byte[] data, String password) throws IOException {
        if (CompoundFile.hasSignature(data)) {
            if (!OoxmlCrypto.isEncrypted(data)) {
                return data;
            }
            if (password == null) {
                // Office encrypts a file that is only write protected, or "protected" without a
                // password, with this fixed default; Excel and PowerPoint open such a file
                // silently, so try it before asking the user for a password they never set
                try {
                    return OoxmlCrypto.decrypt(data, DEFAULT_PASSWORD);
                } catch (com.codename1.io.EncryptedFileException wrongDefault) {
                    throw new com.codename1.io.EncryptedFileException("This document is password protected", false); //NOPMD PreserveStackTrace - the default failing is the expected path; the user is asked as if it were never tried
                }
            }
            return OoxmlCrypto.decrypt(data, password);
        }
        if (OdfCrypto.isEncrypted(data)) {
            return OdfCrypto.decrypt(data, password);
        }
        return data;
    }

    /// Encrypts a package with `password`.
    ///
    /// #### Parameters
    ///
    /// - `data`: the package
    /// - `odf`: true for an OpenDocument package, false for Office Open XML
    /// - `password`: the password
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the package cannot be read
    public static byte[] lock(byte[] data, boolean odf, String password) throws IOException {
        if (password == null || password.length() == 0) {
            throw new IOException("A password is required");
        }
        return odf ? OdfCrypto.encrypt(data, password) : OoxmlCrypto.encrypt(data, password);
    }

    /// Writes `data` encrypted to `out` and flushes it.
    public static void lockTo(OutputStream out, byte[] data, boolean odf, String password) throws IOException {
        byte[] b = lock(data, odf, password);
        out.write(b, 0, b.length);
        out.flush();
    }

    /// The message for a format that has no password protection.
    public static IOException unsupported(String format) {
        return new IOException(format + " files cannot be password protected; save as a Codename One, "
                + "Office or OpenDocument file to keep the password");
    }

    /// Reads a stream to its end.
    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
