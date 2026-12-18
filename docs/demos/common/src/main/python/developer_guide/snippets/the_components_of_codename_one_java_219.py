# Python twin of the-components-of-codename-one-java-219.
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import GridLayout


def snippet():
    # tag::the-components-of-codename-one-java-219[]
    def encloseInMaximize(c, cmp):
        return c

    def encloseInMaximizableGrid(cmp1, cmp2):
        gl = GridLayout(2, 1)
        grid = Container(gl)
        gl.setHideZeroSized(True)

        (grid.add(encloseInMaximize(grid, cmp1))
            .add(encloseInMaximize(grid, cmp2)))
        return grid
    # end::the-components-of-codename-one-java-219[]
