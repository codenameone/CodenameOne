# Python twin of grid-appearance.


def snippet(grid):
    # tag::grid-appearance[]
    grid.setStriped(False)
    grid.setGridLines(True, True)
    grid.setRowHeightMM(9)
    grid.setEmptyText("No orders match")
    # end::grid-appearance[]
