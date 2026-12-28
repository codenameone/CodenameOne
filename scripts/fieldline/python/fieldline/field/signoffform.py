"""The customer signs for the work.

The screen first shows what they are signing -- the checklist results, in a
summary they can read in ten seconds -- then their name and the pad. The
server seals the record: it hashes the job, every answer, the photos, the
notes, the signer, the time, the place and the signature together, and answers
with the hash. Anyone can later ask it to hash the record again and say
whether it still matches.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SignatureComponent
from java.com.codename1.io import Log
from java.com.codename1.ui import CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, FlowLayout
from java.com.codename1.ui.util import ImageIO
from java.com.codename1.util import Base64
from java.com.codenameone.examples.fieldline.api import SignatureDto
from java.java.io import ByteArrayOutputStream
from java.java.lang import System

from fieldline import telemetry
from fieldline.map import locator
from fieldline.net import api
from fieldline.ui import lang, ui


def show(previous, job, signed):
    from fieldline.field import jobform
    f = ui.form("Sign-off", "SignOff")
    ui.back(f, previous)
    p = ui.page()
    summary = ui.card()
    summary.add(ui.label(job.title(), "FlCardTitle"))
    summary.add(ui.label(job.siteName() + ui.DOT + job.customer(), "FlCardDetail"))
    passed = failed = na = 0
    for c in job.checklist():
        if c.result() == "PASS":
            passed += 1
        elif c.result() == "FAIL":
            failed += 1
        elif c.result() == "NA":
            na += 1
    counts = Container(FlowLayout())
    counts.add(ui.badge(lang.tr("{0} passed", str(passed)), "FlBadgeDone"))
    if failed > 0:
        counts.add(ui.badge(lang.tr("{0} failed", str(failed)), "FlBadgeHigh"))
    if na > 0:
        counts.add(ui.badge(lang.tr("{0} not applicable", str(na)), "FlBadge"))
    counts.add(ui.badge(lang.count(job.photos(), "1 photo", "{0} photos"), "FlBadge"))
    summary.add(counts)
    for c in job.checklist():
        if c.result() == "FAIL":
            note = c.note()
            summary.add(ui.text("• " + c.label() + ("" if not note else ": " + note), "FlCardText"))
    p.add(summary)
    name = ui.field(p, "Customer's name", "signerName", "As they would print it")
    p.add(ui.label("Signature", "WlLabel"))
    pad = SignatureComponent()
    pad.setName("signaturePad")
    pad.setUIID("FlSignaturePad")
    p.add(pad)
    p.add(ui.text("By signing, the customer confirms the work above was done. The "
                  "time and place are recorded with it.", "WlMuted"))
    error = ui.text("", "WlError")
    error.setName("error")
    submit = ui.primary("Seal and sign", "submitSignature", None)
    FontImage.setMaterialIcon(submit, FontImage.MATERIAL_VERIFIED, 3.6)

    def sealed(answer):
        telemetry.signed()
        ui.say("Signed and sealed")
        if CN.getCurrentForm() is f:
            previous.showBack()
        signed()

    def refused(status, message):
        submit.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def send(e):
        ink = pad.getSignatureImage()
        if not name.getText().strip():
            error.setText(lang.tr("The customer's name is needed."))
            ui.refresh(f)
            return
        if ink is None:
            error.setText(lang.tr("Ask the customer to sign in the box."))
            ui.refresh(f)
            return
        png = _png(ink)
        if png is None:
            error.setText(lang.tr("The signature could not be read. Try again."))
            ui.refresh(f)
            return
        here = locator.here()
        request = SignatureDto(job.id(), name.getText().strip(), png, System.currentTimeMillis(),
                               0.0 if here is None else here.getLatitude(),
                               0.0 if here is None else here.getLongitude(), "", False)
        submit.setEnabled(False)
        error.setText("")
        jobform.touched()
        api.field().sign(job.id(), request, Net.to(sealed, refused))

    submit.addActionListener(send)
    p.add(error).add(submit)
    f.add(BorderLayout.CENTER, p)
    f.show()


def _png(ink):
    io = ImageIO.getImageIO()
    if io is None:
        return None
    try:
        out = ByteArrayOutputStream()
        io.save(ink, out, ImageIO.FORMAT_PNG, 1.0)
        return Base64.encodeNoNewline(out.toByteArray())
    except OSError as failed:
        Log.p("The signature could not be encoded: " + str(failed))
        return None
