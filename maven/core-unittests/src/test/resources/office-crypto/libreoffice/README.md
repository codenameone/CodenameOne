# LibreOffice-written encrypted packages

Written by LibreOffice 26.8.3.1 (Debian stable package, headless, driven over UNO) with the
password `Secret-1`. The content was Codename One's own output, loaded and saved again by
LibreOffice; the files are LibreOffice's output, not LibreOffice code, so its MPL license does
not cover them.

- `wholesome.odt`, `wholesome.ods`: saved with the `writer8` and `calc8` filters, LibreOffice's
  default ODF encryption (one `encrypted-package`, AES-256-GCM, Argon2id). The entries are
  STORED with a data descriptor and the cipher text starts with the IV.
- `agile.docx`, `agile.xlsx`: saved with the `MS Word 2007 XML` and `Calc MS Excel 2007 XML`
  filters: ECMA-376 Agile Encryption in a compound file.
