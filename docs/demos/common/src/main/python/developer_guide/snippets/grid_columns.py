# Python twin of grid-columns.
from java.com.codename1.ui.table import DataGrid, GridColumn

ORDER, CUSTOMER, REGION, AMOUNT, SHIPPED = 0, 1, 2, 4, 5


def snippet(orders):
    # tag::grid-columns[]
    grid = DataGrid(orders())
    grid.getColumn(ORDER).setWidthMM(20)
    grid.getColumn(CUSTOMER).setFlex(1).setMinWidthMM(24)
    grid.getColumn(REGION).setChoices("North", "East", "South", "West")
    (grid.getColumn(AMOUNT)
         .setKind(GridColumn.Kind.NUMBER)
         .setWidthMM(20))
    grid.getColumn(SHIPPED).setTitle("Shipped %")
    # The order number stays in place while the rest scroll sideways.
    grid.setFrozenColumns(1)
    # end::grid-columns[]
