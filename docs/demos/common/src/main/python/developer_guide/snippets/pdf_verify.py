# Python twin of pdf-verify (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log, Util
from java.com.codename1.pdf import PdfSignatureInfo, PdfSigner
from java.com.codename1.ui import CN
from java.java.util import Arrays


def snippet():
    # tag::pdf-verify[]
    pdf = Util.readInputStream(CN.getResourceAsStream("/certificate.pdf"))
    expected = Util.readInputStream(CN.getResourceAsStream("/signer.der"))
    trusted = False
    for info in PdfSignatureInfo.find(pdf):
        intact = PdfSigner.verify(info) and info.coversWholeDocument()
        ours = Arrays.equals(info.getSignerCertificate(), expected)
        trusted = trusted or (intact and ours)
    Log.p("Signed by us and unchanged" if trusted else "Not our signature, or altered")
    # end::pdf-verify[]
