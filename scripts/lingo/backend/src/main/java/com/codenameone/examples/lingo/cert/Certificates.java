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
package com.codenameone.examples.lingo.cert;

import com.codename1.backend.Base64;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.annotations.Value;
import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfPage;
import com.codename1.pdf.PdfPageSize;
import com.codename1.pdf.PdfSignature;
import com.codename1.pdf.PdfSignatureInfo;
import com.codename1.qrcode.QrCode;
import com.codenameone.examples.lingo.Ids;
import com.codenameone.examples.lingo.api.CertificateDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.api.CertificatePdfDto;
import com.codenameone.examples.lingo.api.VerificationDto;
import com.codenameone.examples.lingo.domain.Certificate;
import com.codenameone.examples.lingo.domain.Course;
import com.codenameone.examples.lingo.domain.Profile;
import com.codenameone.examples.lingo.repository.CertificateRepository;
import com.codenameone.examples.lingo.repository.ProfileRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// Certificates of completion: drawn as a PDF, signed with the server's key
/// (PAdES, through `PdfDocument.sign`), and kept exactly as issued, so the
/// copy a learner shares and the copy the server checks are the same bytes.
///
/// Anyone can check one: the QR code on it opens `/verify/{id}`, which looks
/// the certificate up and verifies its signature again.
@Component
public class Certificates {
    private static final String[] MONTHS = {"January", "February", "March", "April", "May",
        "June", "July", "August", "September", "October", "November", "December"};
    private static final int INK = 0x1d2433;
    private static final int MUTED = 0x667085;
    private static final int BRAND = 0x4f46e5;
    private static final int GOLD = 0xc9a227;
    private static final int PAPER = 0xfdfbf6;

    private final CertificateRepository certificates;
    private final ProfileRepository profiles;
    private final CertificateKeys keys;
    private final String publicUrl;

    public Certificates(CertificateRepository certificates, ProfileRepository profiles,
            CertificateKeys keys, @Value("${lingo.public.url:http://localhost:8080}")
            String publicUrl) {
        this.certificates = certificates;
        this.profiles = profiles;
        this.keys = keys;
        String base = publicUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.publicUrl = base;
    }

    /// Issues the certificate for `username` finishing `course`, or answers
    /// the one already issued: finishing a course twice is one certificate.
    @Transactional
    public Certificate issue(String username, Course course, int minutes) throws IOException {
        Certificate existing = certificates.findFirstByUsernameAndCourseId(username,
                course.getId());
        if (existing != null) {
            return existing;
        }
        Profile profile = profiles.findById(username);
        Certificate row = new Certificate();
        row.setId(Ids.next());
        row.setUsername(username);
        row.setCourseId(course.getId());
        row.setLearnerName(profile == null ? username : profile.getDisplayName());
        row.setCourseTitle(course.getTitle());
        row.setLanguage(course.getLanguage());
        row.setIssuedAt(System.currentTimeMillis());
        row.setMinutes(minutes);
        row.setPdf(render(row, course.getLevel()));
        certificates.save(row);
        return row;
    }

    @Transactional(readOnly = true)
    public List<CertificateDto> list(String username) {
        List<CertificateDto> out = new ArrayList<CertificateDto>();
        for (Certificate row : certificates.findByUsernameOrderByIssuedAtDesc(username)) {
            out.add(dto(row));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public CertificatePdfDto pdf(String username, String id) {
        Certificate row = id == null ? null : certificates.findById(id);
        if (row == null || !row.getUsername().equals(username)) {
            throw new ResponseStatusException(404, "No such certificate");
        }
        return new CertificatePdfDto(row.getId(), Base64.encode(row.getPdf()));
    }

    /// Checks the certificate `id` from scratch: the PDF is found, its
    /// signature covers every byte, the bytes hash to what was signed, the
    /// signature is this server's key's, and that key's certificate is the
    /// one in the PDF.
    // Read-write: the signing key is generated and stored on first use.
    @Transactional
    public VerificationDto verify(String id) throws IOException {
        Certificate row = id == null || id.length() > 64 ? null : certificates.findById(id);
        if (row == null) {
            return new VerificationDto(id == null ? "" : id, false, false, false, "", "", 0,
                    "", "");
        }
        return check(row.getId(), row.getPdf(), row.getLearnerName(), row.getCourseTitle(),
                row.getIssuedAt());
    }

    VerificationDto check(String id, byte[] pdf, String learner, String course, long issued)
            throws IOException {
        List<PdfSignatureInfo> found = PdfSignatureInfo.find(pdf);
        if (found.isEmpty()) {
            return new VerificationDto(id, true, false, false, learner, course, issued, "", "");
        }
        PdfSignatureInfo info = found.get(0);
        boolean ours = Arrays.equals(info.getSignerCertificate(), keys.certificate());
        boolean valid = ours && info.isDigestValid() && info.isCertificateBound()
                && info.coversWholeDocument()
                && CertificateKeys.verify(info.getSignatureAlgorithm(),
                        info.getSignerPublicKey(), info.getSignedAttributes(),
                        info.getSignatureValue());
        String signer = info.getSignerName();
        return new VerificationDto(id, true, valid, info.coversWholeDocument(), learner, course,
                issued, signer == null ? "" : signer, info.getSignatureAlgorithm());
    }

    public CertificateDto dto(Certificate row) {
        return new CertificateDto(row.getId(), row.getCourseId(), row.getCourseTitle(),
                row.getLearnerName(), row.getLanguage(), row.getIssuedAt(), row.getMinutes(),
                verifyUrl(row.getId()));
    }

    public String verifyUrl(String id) {
        return publicUrl + "/verify/" + id;
    }

    // ------------------------------------------------------------------
    // The drawing

    byte[] render(Certificate row, String level) throws IOException {
        PdfDocument doc = new PdfDocument();
        doc.setTitle("Certificate of completion: " + row.getCourseTitle())
                .setAuthor("Lingo").setCreator("Lingo").setSubject(row.getLearnerName())
                .setCreationDate(row.getIssuedAt());
        PdfPage page = doc.addPage(PdfPageSize.A4.landscape());
        float w = page.getWidth();
        float h = page.getHeight();
        PdfCanvas c = page.getCanvas();

        c.setFillColor(PAPER);
        c.fillRect(0, 0, w, h);
        // A wash of the brand colour down the left, and two frames.
        c.setFillColor(BRAND);
        c.fillRect(0, 0, 14, h);
        c.setStrokeColor(GOLD);
        c.setLineWidth(2.5f);
        c.strokeRect(34, 28, w - 62, h - 56);
        c.setLineWidth(0.6f);
        c.strokeRect(42, 36, w - 78, h - 72);

        // The mark: a speech bubble, the app's icon.
        float mx = w / 2 - 15;
        c.setFillColor(BRAND);
        c.roundRect(mx, 62, 30, 24, 7);
        c.fill();
        c.moveTo(mx + 7, 84).lineTo(mx + 7, 93).lineTo(mx + 15, 84).closePath().fill();
        c.setFillColor(0xffffff);
        c.fillRect(mx + 7, 70, 16, 2.4f);
        c.fillRect(mx + 7, 76, 11, 2.4f);

        centre(c, "L I N G O", PdfFont.HELVETICA_BOLD, 11, BRAND, w, 112);
        centre(c, "Certificate of Completion", PdfFont.TIMES_BOLD, 34, INK, w, 158);
        c.setStrokeColor(GOLD);
        c.setLineWidth(1);
        c.drawLine(w / 2 - 60, 174, w / 2 + 60, 174);
        centre(c, "This certifies that", PdfFont.TIMES_ITALIC, 15, MUTED, w, 210);
        centre(c, row.getLearnerName(), PdfFont.TIMES_BOLD_ITALIC, 40, INK, w, 262);
        centre(c, "has completed the course", PdfFont.TIMES_ITALIC, 15, MUTED, w, 298);
        centre(c, row.getCourseTitle(), PdfFont.HELVETICA_BOLD, 22, BRAND, w, 334);
        String hours = row.getMinutes() >= 60
                ? (row.getMinutes() / 60) + " h " + (row.getMinutes() % 60) + " min"
                : row.getMinutes() + " minutes";
        centre(c, Languages.name(row.getLanguage()) + "   |   Level " + level + "   |   "
                + hours + " of guided practice", PdfFont.HELVETICA, 11, MUTED, w, 360);

        // Bottom row: the date, the signature, the QR code.
        float base = h - 80;
        c.setStrokeColor(MUTED);
        c.setLineWidth(0.6f);
        c.drawLine(80, base, 250, base);
        text(c, date(row.getIssuedAt()), PdfFont.HELVETICA_BOLD, 12, INK, 80, base - 8);
        text(c, "Date of issue", PdfFont.HELVETICA, 9, MUTED, 80, base + 14);

        float sx = w / 2 - 110;
        c.setFillColor(0xf2f1fd);
        c.roundRect(sx, base - 52, 220, 62, 6);
        c.fill();
        c.setStrokeColor(BRAND);
        c.roundRect(sx, base - 52, 220, 62, 6);
        c.stroke();
        text(c, "Digitally signed", PdfFont.HELVETICA_BOLD, 11, BRAND, sx + 12, base - 32);
        text(c, "Lingo Certificates  |  PAdES", PdfFont.HELVETICA, 9, MUTED, sx + 12, base - 17);
        text(c, "Certificate " + row.getId().substring(0, 12),
                PdfFont.COURIER, 8, MUTED, sx + 12, base - 3);

        String url = verifyUrl(row.getId());
        QrCode qr = QrCode.encode(url, QrCode.ECC_MEDIUM);
        float size = 76;
        float qx = w - 80 - size;
        float qy = base - size + 6;
        float cell = size / qr.getSize();
        c.setFillColor(INK);
        for (int y = 0; y < qr.getSize(); y++) {
            for (int x = 0; x < qr.getSize(); x++) {
                if (qr.isDark(x, y)) {
                    c.fillRect(qx + x * cell, qy + y * cell, cell + 0.05f, cell + 0.05f);
                }
            }
        }
        text(c, "Scan to verify", PdfFont.HELVETICA, 9, MUTED, qx + 6, base + 20);
        page.addLink(qx, qy, size, size, url);

        doc.sign(new PdfSignature(keys).setName("Lingo Certificates")
                .setReason("Certificate of completion: " + row.getCourseTitle())
                .setLocation(publicUrl).setSigningTime(row.getIssuedAt())
                .setVisible(page, sx, base - 52, 220, 62));
        return doc.toByteArray();
    }

    /// `14 March 2027`, in UTC: the day is the server's, not the reader's.
    public static String date(long millis) {
        long days = millis / (24L * 60 * 60 * 1000);
        java.time.LocalDate day = java.time.LocalDate.ofEpochDay(days);
        return day.getDayOfMonth() + " " + MONTHS[day.getMonthValue() - 1] + " " + day.getYear();
    }

    private static void centre(PdfCanvas c, String text, PdfFont font, float size, int color,
            float width, float y) {
        String shown = printable(font, text);
        float fit = size;
        while (fit > 10 && font.getStringWidth(shown, fit) > width - 140) {
            fit -= 1;
        }
        text(c, shown, font, fit, color, (width - font.getStringWidth(shown, fit)) / 2, y);
    }

    private static void text(PdfCanvas c, String text, PdfFont font, float size, int color,
            float x, float y) {
        c.setFillColor(color);
        c.setFont(font, size);
        c.drawText(printable(font, text), x, y);
    }

    /// `text` with what the standard font cannot draw replaced, so a name in
    /// another script prints as something rather than nothing.
    static String printable(PdfFont font, String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int iter = 0; iter < text.length(); iter++) {
            char ch = text.charAt(iter);
            out.append(font.canDisplay(ch) ? ch : '?');
        }
        return out.toString();
    }
}
