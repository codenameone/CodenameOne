# Python twin of call-management-java-005 (Call-Management.asciidoc).
from java.com.codename1.call.directory import CallDirectory, DirectoryEntry


def snippet():
    # tag::call-management-java-005[]
    entries = [
        DirectoryEntry(14155551212, "Acme Support", None),
        DirectoryEntry(14155559999, None, True)  # blocked outright
    ]

    def on_set(ok, err):
        if err is None:
            CallDirectory.reload()

    CallDirectory.setEntries(entries).onResult(on_set)
    # end::call-management-java-005[]
