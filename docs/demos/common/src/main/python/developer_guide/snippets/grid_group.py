# Python twin of grid-group.
from java.com.codename1.ui.table import DataGrid
from java.com.codename1.ui.table import GridAggregate
from java.java.lang import Boolean


# Model columns of the orders sample.
ORDER = 0
CUSTOMER = 1
REGION = 2
AMOUNT = 4
SHIPPED = 5
PAID = 6


# The CountFalse aggregate of grid-aggregate, here so this twin stands alone.
class CountFalse(GridAggregate):
    # Counts the values that are false: in a Paid column, the unpaid orders.
    def fold(self, column, soFar, value):
        n = soFar if isinstance(soFar, int) else 0
        return n + 1 if Boolean.FALSE.equals(value) else n

    def finish(self, soFar):
        n = soFar if isinstance(soFar, int) else 0
        return "all paid" if n == 0 else str(n) + " unpaid"


# tag::grid-group[]
def group(grid):
    grid.getColumn(AMOUNT).setAggregate(GridAggregate.SUM)
    grid.getColumn(SHIPPED).setAggregate(GridAggregate.AVERAGE)
    grid.getColumn(ORDER).setAggregate(GridAggregate.COUNT)
    grid.getColumn(PAID).setAggregate(CountFalse())
    grid.setGroupColumn(grid.getColumn(REGION))
    # The arrows and the indent go in the customer column, which has
    # room for them.
    grid.setTreeColumn(grid.getColumn(CUSTOMER))
    grid.sortBy(grid.getColumn(AMOUNT), False)
# end::grid-group[]
