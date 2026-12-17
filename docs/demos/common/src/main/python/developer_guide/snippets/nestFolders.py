# Python twin of nestFolders (Document-Provider.asciidoc).
from java.com.codename1.documents import DocumentNode, DocumentProvider


def snippet():
    # tag::nestFolders[]
    root = DocumentNode.folder("root", "My Invoices")
    year = DocumentNode.folder("y2031", "2031")
    year.add(DocumentNode.file("inv-1", "January.pdf")
            .setContentType("application/pdf")
            .setPath("2031/january.pdf"))
    root.add(year)
    DocumentProvider.publish(root)
    # end::nestFolders[]
