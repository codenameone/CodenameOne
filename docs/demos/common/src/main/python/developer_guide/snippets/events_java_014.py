# Python twin of events-java-014.
from java.com.codename1.ui import Component


# tag::events-java-014[]
class MyComponent(Component):
    def getDragRegionStatus(self, x, y):
        return Component.DRAG_REGION_LIKELY_DRAG_XY
# end::events-java-014[]
