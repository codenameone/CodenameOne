# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``Certificates``: a learner who finishes a course gets a signed PDF.

The page is drawn with ``com.codename1.pdf`` and signed (PAdES) with
``certificate_keys``; a QR code on it opens ``/verify/<id>``, where anyone
can check that the stored document still carries our signature over all of
its bytes. ``lingo.public.url`` is the address printed on it.
"""
import base64

from sqlalchemy import select

from java.com.codename1.pdf import PdfDocument, PdfFont, PdfPageSize, PdfSignature, PdfSignatureInfo
from java.com.codename1.qrcode import QrCode

from lingo import clock, config, ids
from lingo.cert import certificate_keys
from lingo.domain import Certificate, Profile
from lingo.learn.tutor import language_name
from lingo.web import Status

MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
          "November", "December"]
INK = 0x1d2433
MUTED = 0x667085
BRAND = 0x4f46e5
GOLD = 0xc9a227
PAPER = 0xfdfbf6


def public_url():
    base = config.get("lingo.public.url", "http://localhost:8080").strip()
    while base.endswith("/"):
        base = base[:-1]
    return base


def issue(s, username, course, minutes):
    existing = s.scalar(select(Certificate).where(Certificate.username == username,
                                                  Certificate.course_id == course.id).limit(1))
    if existing is not None:
        return existing
    profile = s.get(Profile, username)
    row = Certificate(id=ids.next_id(), username=username, course_id=course.id,
                      learner_name=username if profile is None else profile.display_name, course_title=course.title,
                      language=course.language, issued_at=clock.wall(), minutes=minutes)
    certificate_keys.keys().load(s)
    row.pdf = render(row, course.level)
    s.add(row)
    s.flush()
    return row


def list_of(s, username):
    return [dto(row) for row in s.scalars(select(Certificate).where(Certificate.username == username)
                                          .order_by(Certificate.issued_at.desc())).all()]


def pdf(s, username, certificate_id):
    row = None if certificate_id is None else s.get(Certificate, certificate_id)
    if row is None or row.username != username:
        raise Status(404, "No such certificate")
    # CertificatePdfDto(id, pdf)
    return {"id": row.id, "pdf": base64.b64encode(bytes(row.pdf)).decode("ascii")}


def verify(s, certificate_id):
    row = None if certificate_id is None or len(certificate_id) > 64 else s.get(Certificate, certificate_id)
    if row is None:
        return _verification("" if certificate_id is None else certificate_id, False, False, False, "", "", 0, "",
                             "")
    return check(s, row.id, bytes(row.pdf), row.learner_name, row.course_title, row.issued_at)


def _verification(cid, found, valid, whole, learner, course, issued, signer, algorithm):
    # VerificationDto(id, found, valid, wholeDocument, learnerName, courseTitle, issuedAt, signer, algorithm)
    return {"id": cid, "found": found, "valid": valid, "wholeDocument": whole, "learnerName": learner,
            "courseTitle": course, "issuedAt": issued, "signer": signer, "algorithm": algorithm}


def check(s, cid, document, learner, course, issued):
    found = PdfSignatureInfo.find(document)
    if len(found) == 0:
        return _verification(cid, True, False, False, learner, course, issued, "", "")
    info = found[0]
    ours = bytes(info.getSignerCertificate()) == bytes(certificate_keys.keys().certificate(s))
    whole = bool(info.coversWholeDocument())
    valid = (ours and bool(info.isDigestValid()) and bool(info.isCertificateBound()) and whole
             and certificate_keys.verify(info.getSignatureAlgorithm(), info.getSignerPublicKey(),
                                         info.getSignedAttributes(), info.getSignatureValue()))
    signer = info.getSignerName()
    return _verification(cid, True, valid, whole, learner, course, issued, "" if signer is None else str(signer),
                         str(info.getSignatureAlgorithm()))


def dto(row):
    # CertificateDto(id, courseId, courseTitle, learnerName, language, issuedAt, minutes, verifyUrl)
    return {"id": row.id, "courseId": row.course_id, "courseTitle": row.course_title, "learnerName": row.learner_name,
            "language": row.language, "issuedAt": row.issued_at, "minutes": row.minutes,
            "verifyUrl": verify_url(row.id)}


def verify_url(cid):
    return public_url() + "/verify/" + cid


def render(row, level):
    doc = PdfDocument()
    doc.setTitle("Certificate of completion: " + row.course_title).setAuthor("Lingo").setCreator("Lingo") \
        .setSubject(row.learner_name).setCreationDate(row.issued_at)
    page = doc.addPage(PdfPageSize.A4.landscape())
    w = float(page.getWidth())
    h = float(page.getHeight())
    c = page.getCanvas()
    c.setFillColor(PAPER)
    c.fillRect(0.0, 0.0, w, h)
    c.setFillColor(BRAND)
    c.fillRect(0.0, 0.0, 14.0, h)
    c.setStrokeColor(GOLD)
    c.setLineWidth(2.5)
    c.strokeRect(34.0, 28.0, w - 62, h - 56)
    c.setLineWidth(0.6)
    c.strokeRect(42.0, 36.0, w - 78, h - 72)
    mx = w / 2 - 15
    c.setFillColor(BRAND)
    c.roundRect(mx, 62.0, 30.0, 24.0, 7.0)
    c.fill()
    c.moveTo(mx + 7, 84.0).lineTo(mx + 7, 93.0).lineTo(mx + 15, 84.0).closePath().fill()
    c.setFillColor(0xffffff)
    c.fillRect(mx + 7, 70.0, 16.0, 2.4)
    c.fillRect(mx + 7, 76.0, 11.0, 2.4)
    _centre(c, "L I N G O", PdfFont.HELVETICA_BOLD, 11, BRAND, w, 112)
    _centre(c, "Certificate of Completion", PdfFont.TIMES_BOLD, 34, INK, w, 158)
    c.setStrokeColor(GOLD)
    c.setLineWidth(1.0)
    c.drawLine(w / 2 - 60, 174.0, w / 2 + 60, 174.0)
    _centre(c, "This certifies that", PdfFont.TIMES_ITALIC, 15, MUTED, w, 210)
    _centre(c, row.learner_name, PdfFont.TIMES_BOLD_ITALIC, 40, INK, w, 262)
    _centre(c, "has completed the course", PdfFont.TIMES_ITALIC, 15, MUTED, w, 298)
    _centre(c, row.course_title, PdfFont.HELVETICA_BOLD, 22, BRAND, w, 334)
    if row.minutes >= 60:
        hours = str(row.minutes // 60) + " h " + str(row.minutes % 60) + " min"
    else:
        hours = str(row.minutes) + " minutes"
    _centre(c, language_name(row.language) + "   |   Level " + level + "   |   " + hours + " of guided practice",
            PdfFont.HELVETICA, 11, MUTED, w, 360)
    base = h - 80
    c.setStrokeColor(MUTED)
    c.setLineWidth(0.6)
    c.drawLine(80.0, base, 250.0, base)
    _text(c, date(row.issued_at), PdfFont.HELVETICA_BOLD, 12, INK, 80.0, base - 8)
    _text(c, "Date of issue", PdfFont.HELVETICA, 9, MUTED, 80.0, base + 14)
    sx = w / 2 - 110
    c.setFillColor(0xf2f1fd)
    c.roundRect(sx, base - 52, 220.0, 62.0, 6.0)
    c.fill()
    c.setStrokeColor(BRAND)
    c.roundRect(sx, base - 52, 220.0, 62.0, 6.0)
    c.stroke()
    _text(c, "Digitally signed", PdfFont.HELVETICA_BOLD, 11, BRAND, sx + 12, base - 32)
    _text(c, "Lingo Certificates  |  PAdES", PdfFont.HELVETICA, 9, MUTED, sx + 12, base - 17)
    _text(c, "Certificate " + row.id[:12], PdfFont.COURIER, 8, MUTED, sx + 12, base - 3)
    url = verify_url(row.id)
    qr = QrCode.encode(url, QrCode.ECC_MEDIUM)
    size = 76.0
    qx = w - 80 - size
    qy = base - size + 6
    n = int(qr.getSize())
    cell = size / n
    c.setFillColor(INK)
    for y in range(n):
        for x in range(n):
            if qr.isDark(x, y):
                c.fillRect(qx + x * cell, qy + y * cell, cell + 0.05, cell + 0.05)
    _text(c, "Scan to verify", PdfFont.HELVETICA, 9, MUTED, qx + 6, base + 20)
    page.addLink(qx, qy, size, size, url)
    doc.sign(PdfSignature(certificate_keys.keys()).setName("Lingo Certificates")
             .setReason("Certificate of completion: " + row.course_title).setLocation(public_url())
             .setSigningTime(row.issued_at).setVisible(page, sx, base - 52, 220.0, 62.0))
    return bytes(doc.toByteArray())


def date(millis):
    """``d Month yyyy`` of a UTC instant (the civil-from-days algorithm, so
    it needs no calendar library)."""
    z = millis // (24 * 60 * 60 * 1000) + 719468
    era = z // 146097
    doe = z - era * 146097
    yoe = (doe - doe // 1460 + doe // 36524 - doe // 146096) // 365
    doy = doe - (365 * yoe + yoe // 4 - yoe // 100)
    mp = (5 * doy + 2) // 153
    day = doy - (153 * mp + 2) // 5 + 1
    month = mp + 3 if mp < 10 else mp - 9
    year = yoe + era * 400 + (1 if month <= 2 else 0)
    return str(day) + " " + MONTHS[month - 1] + " " + str(year)


def _centre(c, text, font, size, color, width, y):
    shown = printable(font, text)
    fit = float(size)
    while fit > 10 and font.getStringWidth(shown, fit) > width - 140:
        fit -= 1
    _text(c, shown, font, fit, color, (width - font.getStringWidth(shown, fit)) / 2, float(y))


def _text(c, text, font, size, color, x, y):
    c.setFillColor(color)
    c.setFont(font, float(size))
    c.drawText(printable(font, text), float(x), float(y))


def printable(font, text):
    out = []
    for ch in text:
        out.append(ch if font.canDisplay(ch) else "?")
    return "".join(out)
