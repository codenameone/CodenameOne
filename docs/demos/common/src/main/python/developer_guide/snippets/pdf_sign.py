# Python twin of pdf-sign (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Util
from java.com.codename1.pdf import PdfDocument, PdfPageSize, PdfSignature, PdfSigner
from java.com.codename1.security import PrivateKey
from java.com.codename1.ui import CN


def snippet():
    # The signer's key and certificate, shipped with the app or fetched
    # from your server.
    # tag::pdf-sign[]
    key = PrivateKey.fromPem(Util.readInputStream(CN.getResourceAsStream("/signer-key.pem")).decode("UTF-8"))
    certificateDer = Util.readInputStream(CN.getResourceAsStream("/signer.der"))
    doc = PdfDocument().setTitle("Certificate of completion")
    page = doc.addPage(PdfPageSize.A4)
    doc.sign(PdfSignature(PdfSigner.provider(key, certificateDer))
            .setReason("Certificate of completion")
            .setLocation("Lingo Academy")
            .setVisible(page, 380, 760, 180, 50))
    signed = doc.toByteArray()
    # end::pdf-sign[]
    return signed
