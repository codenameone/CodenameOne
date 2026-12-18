# Python twin of video-capture-constraints-java-005 (scripts/developer-guide/guide_languages.rb).


def snippet(cnst):
    # tag::video-capture-constraints-java-005[]
    if cnst.isSizeSupported():
        pass  # This platform supports the constraint, so the captured video will be
        # exactly 320x240.
    else:
        # Not supported -- see whether the platform will get close.
        effectiveWidth = cnst.getWidth()
        effectiveHeight = cnst.getHeight()
        quality = cnst.getQuality()
        if effectiveWidth == 0 and effectiveHeight == 0:
            # No control over width and height. In many cases the platform will
            # approximate with the quality setting instead.
            if quality != 0:
                pass  # Quality was set for us. Since 320x240 is small, it would
                # probably be QUALITY_LOW.
        else:
            pass  # Could not capture at 320x240, but supplied the closest size it can.
    # end::video-capture-constraints-java-005[]
