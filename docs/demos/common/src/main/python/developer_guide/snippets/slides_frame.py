# Python twin of slides-frame (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.presentation import SlideAnimation, SlideRenderer


def paintHalfway(g, deck, slide, x, y, scale):
    # tag::slides-frame[]
    renderer = SlideRenderer()
    # 400 milliseconds into the slide's first build step
    elapsed = 400
    states = SlideAnimation.states(slide, 0, elapsed)
    renderer.paint(g, deck, slide, x, y, scale, states)
    # end::slides-frame[]
