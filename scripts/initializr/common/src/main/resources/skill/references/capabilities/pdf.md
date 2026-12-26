# com.codename1.pdf

Public API in `com.codename1.pdf` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.pdf |  | com.codename1.pdf | Creating and reading PDF documents, on the device and on the server. | 
com.codename1.pdf.ui |  | com.codename1.pdf.ui | Displaying PDF documents. | 
PdfBookmark |  | com.codename1.pdf.PdfBookmark | An entry of the document outline, the table of contents a reader shows in its side panel. | 
PdfCanvas |  | com.codename1.pdf.PdfCanvas | Draws the content of one PdfPage. | 
PdfDocument | create PDF, generate PDF, iText, PDFKit, pdf report | com.codename1.pdf.PdfDocument | Builds a PDF file. | 
PdfFont |  | com.codename1.pdf.PdfFont | A font text is drawn and measured with. | 
PdfGraphicsTarget |  | com.codename1.pdf.ui.PdfGraphicsTarget | Writes what a com.codename1.ui.Graphics draws onto a PdfCanvas as PDF paths and text, so a chart or any painter exported to a PDF stays vector: text can be selected and searched, and lines are sharp at any zoom. | 
PdfImage |  | com.codename1.pdf.PdfImage | An image to draw on a PDF page, built from encoded JPEG or PNG bytes or from ARGB pixels. | 
PdfLayout |  | com.codename1.pdf.PdfLayout | Flows paragraphs, tables, images and spacing down the pages of a PdfDocument, adding pages as they fill up. | 
PdfPage |  | com.codename1.pdf.PdfPage | One page of a PdfDocument, created by PdfDocument#addPage(PdfPageSize). | 
PdfPageSize |  | com.codename1.pdf.PdfPageSize | A page size in points (1/72 inch). | 
PdfParagraph |  | com.codename1.pdf.PdfParagraph | A block of text for PdfLayout, wrapped to the available width. | 
PdfReader |  | com.codename1.pdf.PdfReader | Reads an existing PDF: its pages, their sizes, its metadata and its text. | 
PdfSignature |  | com.codename1.pdf.PdfSignature | Describes the digital signature PdfDocument#sign(PdfSignature) embeds when the document is saved. | 
PdfSignatureInfo |  | com.codename1.pdf.PdfSignatureInfo | One digital signature found in a PDF, as #find(byte[)] reads it. | 
PdfSignatureProvider |  | com.codename1.pdf.PdfSignatureProvider | Supplies the key material of a PDF signature without exposing the key. | 
PdfSigner |  | com.codename1.pdf.PdfSigner | Device-side helpers for PDF signatures, over the platform crypto bridge in com.codename1.security. | 
PdfTable |  | com.codename1.pdf.PdfTable | A table for PdfLayout. | 
PdfViewer | PDF viewer, show PDF, PDFView, pdf reader | com.codename1.pdf.ui.PdfViewer | Displays a PDF document: pages stacked vertically and scrolled continuously, fitted to the width of the component and zoomed by pinch or double tap. | 
