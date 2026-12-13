# Python twin of vault-seal (scripts/developer-guide/guide_languages.rb).


def snippet(vault, note, upload):
    # tag::vault-seal[]
    vault.seal("note-7", note).ready(lambda sealed: upload("note-7", sealed))
    # The vault record itself is safe to upload too: it carries the data key only in
    # wrapped form, so a server holding it can neither read the notes nor help anyone else.
    upload("vault", vault.exportSyncState())
    # end::vault-seal[]
