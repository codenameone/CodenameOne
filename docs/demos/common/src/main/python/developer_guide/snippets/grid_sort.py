# Python twin of grid-sort.

CUSTOMER, PLACED = 1, 3


def snippet(grid):
    # tag::grid-sort[]
    # Newest first, then by customer for orders placed the same day.
    grid.sortBy(grid.getColumn(PLACED), False)
    grid.addSort(grid.getColumn(CUSTOMER), True)
    # end::grid-sort[]
