"""Certificates of completion. Each is a PDF the server built and signed with
its key; the app shows it with the built-in PDF viewer, shares the file, and
asks the server to check the signature -- which anyone can do, signed in or
not, at the address printed on the certificate."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.pdf.ui import PdfViewer
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.util import Base64
from java.com.codenameone.examples.lingo.api import Languages

from lingo import telemetry
from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui


def show(previous):
    f = ui.form(lang.tr("Certificates"), "Certificates")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.setName("certificates")
    page.add(Skeleton(3, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()

    def loaded(found):
        page.removeAll()
        if len(found) == 0:
            page.add(ui.empty(FontImage.MATERIAL_WORKSPACE_PREMIUM, lang.tr("No certificates yet"),
                              lang.tr("Finish every lesson of a course to earn a signed certificate.")))
        for c in found:
            card = Container(BorderLayout())
            card.setUIID("LnCert")
            words = Container(BoxLayout.y())
            words.add(Label(lang.tr("CERTIFICATE OF COMPLETION"), "LnCertKicker"))
            words.add(ui.text(c.courseTitle(), "LnCertTitle"))
            words.add(Label(Languages.name(c.language()) + ui.DOT + ui.day(c.issuedAt()) + ui.DOT
                            + ui.duration(c.minutes()), "LnCertMeta"))
            card.add(BorderLayout.CENTER, words)
            card.add(BorderLayout.EAST,
                     BorderLayout.centerAbsolute(kit.glyph(FontImage.MATERIAL_WORKSPACE_PREMIUM, "LnCertSeal", 8.0)))
            ui.tap(card, "certificate-" + c.id(), _opener(c.id(), c.courseTitle(), f))
            page.add(card)
        page.revalidate()

    api.learn().certificates(Net.to(loaded, ui.failed(page, None)))


def _opener(id, title, f):
    return lambda e: open_(id, title, f)


def open_(id, title, previous):
    """Shows one certificate, with its signature checked."""
    f = ui.form(title, "Certificate")
    ui.back(f, previous)
    f.add(BorderLayout.CENTER, Skeleton(1, "LnSkeleton"))
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)
    f.add(BorderLayout.SOUTH, foot)
    f.show()

    def loaded(pdf):
        data = Base64.decode(pdf.pdf().encode())
        f.getContentPane().removeAll()
        try:
            viewer = PdfViewer(data)
            viewer.setUIID("LnPdf")
            viewer.setName("pdf")
            f.add(BorderLayout.CENTER, viewer)
        except OSError:
            f.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_ERROR,
                                                lang.tr("This certificate could not be shown"), None))
        f.add(BorderLayout.SOUTH, foot)
        status = kit.pill(FontImage.MATERIAL_HOURGLASS_TOP, lang.tr("Checking the signature..."), "LnEngine")
        status.setName("verified")
        foot.add(BorderLayout.west(status))

        def verified(v):
            if v.valid() and v.wholeDocument():
                status.setUIID("LnVerified")
                status.setText(lang.tr("Genuine, signed by {0}", v.signer()))
                FontImage.setMaterialIcon(status, FontImage.MATERIAL_VERIFIED, 3.0)
            else:
                status.setText(lang.tr("The signature does not match"))
                FontImage.setMaterialIcon(status, FontImage.MATERIAL_GPP_BAD, 3.0)
            foot.revalidate()

        api.learn().verify(id, Net.to(verified, lambda code, message: status.setText(message)))
        share = ui.primary(lang.tr("Share certificate"), "share", lambda e: _share(data, id))
        FontImage.setMaterialIcon(share, FontImage.MATERIAL_IOS_SHARE, 3.6)
        foot.add(share)
        f.revalidate()

    api.learn().certificatePdf(id, Net.to(loaded, ui.fail))


def _share(pdf, id):
    fs = FileSystemStorage.getInstance()
    path = fs.getAppHomePath() + "lingo-certificate-" + id + ".pdf"
    try:
        out = fs.openOutputStream(path)
        try:
            out.write(pdf)
        finally:
            out.close()
    except OSError as failed:
        Log.p("Saving the certificate: " + str(failed))
        ui.say(lang.tr("The certificate could not be saved"))
        return
    if not CN.isNativeShareSupported():
        CN.execute(path)
    else:
        telemetry.certificateShared()
        CN.share(lang.tr("My Lingo certificate"), path, "application/pdf")
