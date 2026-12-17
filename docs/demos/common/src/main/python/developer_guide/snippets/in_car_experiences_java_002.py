# Python twin of in-car-experiences-java-002 (In-Car-Experiences.asciidoc).
from java.com.codename1.car import CarListTemplate, CarRow
from java.java.lang import Math


def snippet(context, items):
    # tag::in-car-experiences-java-002[]
    max = context.getListRowLimit()  # 0 when the head unit doesn't say
    count = Math.min(items.size(), max) if max > 0 else items.size()
    t = CarListTemplate().setTitle("Library")
    for i in range(count):
        t.addRow(CarRow(items.get(i)))
    # end::in-car-experiences-java-002[]
