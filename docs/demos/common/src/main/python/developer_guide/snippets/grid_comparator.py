# Python twin of grid-comparator.
from java.java.util import ArrayList

REGION = 2


def snippet(grid):
    # tag::grid-comparator[]
    # Regions in the order of the sales territories, not alphabetically.
    territory = ArrayList()
    territory.add("North")
    territory.add("East")
    territory.add("South")
    territory.add("West")
    grid.getColumn(REGION).setComparator(
        lambda a, b: territory.indexOf(a) - territory.indexOf(b))
    grid.sortBy(grid.getColumn(REGION), True)
    # end::grid-comparator[]
