# Python twin of the-components-of-codename-one-java-142.
from java.com.codename1.components import SplitPane


def snippet():
    # tag::the-components-of-codename-one-java-142[]
    def encloseInMaximizableGrid(cmp1, cmp2):
        return SplitPane(SplitPane.VERTICAL_SPLIT, cmp1, cmp2, "25%", "50%", "75%")
    # end::the-components-of-codename-one-java-142[]
