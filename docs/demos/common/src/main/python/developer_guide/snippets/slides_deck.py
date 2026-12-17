# Python twin of slides-deck (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.presentation import Presentation, Theme


def deck(shapes, charts, diagrams):
    # tag::slides-deck[]
    slides = [shapes, charts, diagrams]
    result = Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
            Theme.DEFAULT, "Sample deck", 1000, None)
    # end::slides-deck[]
    return result
