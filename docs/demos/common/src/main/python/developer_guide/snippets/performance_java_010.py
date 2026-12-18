# Python twin of performance-java-010.
from java.com.codename1.ui import Container


# tag::performance-java-010[]
class ScrollWatcher(Container):
    def __init__(self):
        super().__init__()
        self.lastScroll = 0
# end::performance-java-010[]
