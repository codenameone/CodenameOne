# Python twin of python-interop-java-002.


def snippet():
    # tag::python-interop-java-002[]
    # The Python caller: markupsafe resolves its C speedups from the device's
    # native module, so this code is the same whichever implementation runs.
    from markupsafe import escape

    safe = escape("<b>Tom & Jerry</b>")
    # end::python-interop-java-002[]
    return safe
