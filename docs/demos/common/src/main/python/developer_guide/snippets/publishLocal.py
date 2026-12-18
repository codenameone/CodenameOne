# Python twin of publishLocal.
from java.com.codename1.documents import DocumentNode, DocumentProvider


def snippet(invoices, write_into):
    # tag::publishLocal[]
    shared = DocumentProvider.getSharedDirectory()
    root = DocumentNode.folder("root", "My Invoices")
    for invoice in invoices:
        name = invoice.title + ".pdf"
        write_into(shared + "/" + name, invoice.pdf)
        root.add(DocumentNode.file(invoice.id, name)
                 .setContentType("application/pdf")
                 .setPath(name)
                 .setSize(len(invoice.pdf))
                 .setLastModified(invoice.modified))
    DocumentProvider.publish(root)
    # end::publishLocal[]
