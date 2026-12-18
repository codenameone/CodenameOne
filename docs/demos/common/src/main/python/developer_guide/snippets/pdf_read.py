# Python twin of pdf-read (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.pdf import PdfReader


def snippet():
    # tag::pdf-read[]
    path = FileSystemStorage.getInstance().getAppHomePath() + "invoice-1042.pdf"
    reader = PdfReader.open(FileSystemStorage.getInstance().openInputStream(path))
    Log.p(reader.getTitle() + ": " + str(reader.getPageCount()) + " pages")
    firstPage = reader.extractText(0)
    # end::pdf-read[]
    return firstPage
