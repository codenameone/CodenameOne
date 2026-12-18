# Python twin of hierarchyAnimation.
from java.com.codename1.ui import Component, Container


def snippet(boxContainer: Container, demoComponents: list, componentsPerRow: int, dw: int):
    # tag::hierarchyAnimation[]
    for i in range(len(demoComponents)):
        cmp: Component = demoComponents[i]
        if i < componentsPerRow:
            cmp.setX(-cmp.getWidth())
        else:
            if i < componentsPerRow * 2:
                cmp.setX(dw)
            else:
                cmp.setX(-cmp.getWidth())
    boxContainer.setShouldCalcPreferredSize(True)
    boxContainer.animateHierarchyFade(3000, 30)
    # end::hierarchyAnimation[]
