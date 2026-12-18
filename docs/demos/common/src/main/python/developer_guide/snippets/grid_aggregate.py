# Python twin of grid-aggregate.
from java.com.codename1.ui.table import GridAggregate
from java.java.lang import Boolean


# tag::grid-aggregate[]
class CountFalse(GridAggregate):
    # Counts the values that are false: in a Paid column, the unpaid orders.
    def fold(self, column, soFar, value):
        n = soFar if isinstance(soFar, int) else 0
        return n + 1 if Boolean.FALSE.equals(value) else n

    def finish(self, soFar):
        n = soFar if isinstance(soFar, int) else 0
        return "all paid" if n == 0 else str(n) + " unpaid"
# end::grid-aggregate[]
