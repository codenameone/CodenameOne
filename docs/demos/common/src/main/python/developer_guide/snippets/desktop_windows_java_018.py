from java.com.codename1.ui.animations import CommonTransitions


def snippet(window, nextScreen):
    # tag::desktop-windows-java-018[]
    window.setContent(nextScreen,
            CommonTransitions.createSlide(CommonTransitions.SLIDE_HORIZONTAL, True, 300))
    # end::desktop-windows-java-018[]
