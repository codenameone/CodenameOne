# Python twin of in-car-experiences-java-003 (In-Car-Experiences.asciidoc).


def snippet(context, screen, DetailScreen):
    # tag::in-car-experiences-java-003[]
    context.pushScreen(DetailScreen())  # drill in
    context.popScreen()  # back
    screen.invalidate()  # rebuild this screen's template after a model change
    context.showToast("Added to queue")
    # end::in-car-experiences-java-003[]
