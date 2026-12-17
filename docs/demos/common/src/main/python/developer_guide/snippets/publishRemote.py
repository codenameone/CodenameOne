# Python twin of publishRemote.
from java.com.codename1.documents import DocumentNode, DocumentProvider


def snippet(invoices, session_token):
    # tag::publishRemote[]
    DocumentProvider.setRemoteEndpoint("https://api.example.com/drive", session_token())
    root = DocumentNode.folder("root", "Example Drive")
    for invoice in invoices:
        # The date, not the size, is what tells the browser the content changed: a
        # correction that keeps the length would move nothing otherwise.
        root.add(DocumentNode.file(invoice.id, invoice.title + ".pdf")
                 .setContentType("application/pdf")
                 .setRemoteId(invoice.server_key)
                 .setSize(len(invoice.pdf))
                 .setLastModified(invoice.modified))
    DocumentProvider.publish(root)
    # end::publishRemote[]
