# Python twin of video-capture-constraints-java-003 (scripts/developer-guide/guide_languages.rb).


def snippet(cnst):
    # tag::video-capture-constraints-java-003[]
    if cnst.isMaxLengthSupported():
        pass  # The max length constraint we specified is supported on this platform.
    else:
        # It is not. Check the effective value to see whether it is partially
        # supported.
        effectiveMaxLength = cnst.getMaxLength()
        if effectiveMaxLength == 0:
            pass  # Not supported at all: the user can capture without a duration limit.
        else:
            pass  # Set to a different value than preferredMaxLength asked for, so the
            # platform is at least trying to accommodate us.
    # end::video-capture-constraints-java-003[]
