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
package com.codename1.pdf;

/// Describes the digital signature [PdfDocument#sign(PdfSignature)] embeds
/// when the document is saved.
///
/// The result is a PAdES baseline (B-B) signature: a detached CMS
/// `SignedData` over the whole file, SHA-256, with the signer's
/// certificate. Acrobat, Preview and `pdfsig` report it as signed; whether
/// they call it *trusted* depends on the certificate, which is the
/// application's choice, not this class's.
///
/// ```java
/// PrivateKey key = PrivateKey.fromPem(new String(Util.readInputStream(
///         CN.getResourceAsStream("/signer-key.pem")), "UTF-8"));
/// byte[] certificateDer = Util.readInputStream(CN.getResourceAsStream("/signer.der"));
/// PdfDocument doc = new PdfDocument();
/// doc.addPage(PdfPageSize.A4);
/// // ... draw the certificate of completion ...
/// doc.sign(new PdfSignature(PdfSigner.provider(key, certificateDer))
///         .setReason("Certificate of completion")
///         .setLocation("Lingo Academy")
///         .setVisible(doc.getPage(0), 380, 40, 180, 50));
/// byte[] signed = doc.toByteArray();
/// ```
@com.codename1.impl.SharedWithBackend
public final class PdfSignature {
    private final PdfSignatureProvider provider;
    private String name;
    private String reason;
    private String location;
    private String contactInfo;
    private long signingTime = System.currentTimeMillis();
    private PdfPage page;
    private float x;
    private float y;
    private float width;
    private float height;
    private int reservedBytes = 12288;

    /// A signature whose key material comes from `provider`.
    public PdfSignature(PdfSignatureProvider provider) {
        if (provider == null) {
            throw new IllegalArgumentException("A signature needs a provider");
        }
        this.provider = provider;
    }

    /// The provider given to the constructor.
    public PdfSignatureProvider getProvider() {
        return provider;
    }

    /// The signer's name as shown by viewers; defaults to the certificate's
    /// common name.
    public PdfSignature setName(String name) {
        this.name = name;
        return this;
    }

    /// The signer's name, or null for the certificate's common name.
    public String getName() {
        return name;
    }

    /// Why the document was signed.
    public PdfSignature setReason(String reason) {
        this.reason = reason;
        return this;
    }

    /// Why the document was signed, or null.
    public String getReason() {
        return reason;
    }

    /// Where the document was signed.
    public PdfSignature setLocation(String location) {
        this.location = location;
        return this;
    }

    /// Where the document was signed, or null.
    public String getLocation() {
        return location;
    }

    /// How to reach the signer.
    public PdfSignature setContactInfo(String contactInfo) {
        this.contactInfo = contactInfo;
        return this;
    }

    /// How to reach the signer, or null.
    public String getContactInfo() {
        return contactInfo;
    }

    /// The claimed signing time, in milliseconds since the epoch; the
    /// current time by default. It is the signer's claim, not a timestamp
    /// authority's.
    public PdfSignature setSigningTime(long millis) {
        this.signingTime = millis;
        return this;
    }

    /// The claimed signing time.
    public long getSigningTime() {
        return signingTime;
    }

    /// Shows the signature as a box at `(x, y, width, height)` on `page`,
    /// in the page's top-left based coordinates, with the signer's name,
    /// the date and the reason. Without this the signature is invisible
    /// and attached to the first page.
    public PdfSignature setVisible(PdfPage page, float x, float y, float width, float height) {
        this.page = page;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        return this;
    }

    /// True when [#setVisible] placed the signature on a page.
    public boolean isVisible() {
        return page != null && width > 0 && height > 0;
    }

    PdfPage getPage() {
        return page;
    }

    float[] getRect() {
        return new float[] {x, y, width, height};
    }

    /// The space reserved in the file for the CMS signature, in bytes;
    /// 12 KB by default, enough for a signer certificate and two
    /// intermediates. Saving fails if the signature does not fit.
    public PdfSignature setReservedBytes(int bytes) {
        if (bytes < 1024) {
            throw new IllegalArgumentException("At least 1024 bytes must be reserved");
        }
        this.reservedBytes = bytes;
        return this;
    }

    /// The space reserved for the CMS signature, in bytes.
    public int getReservedBytes() {
        return reservedBytes;
    }
}
