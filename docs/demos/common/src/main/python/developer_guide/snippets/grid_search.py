# Python twin of grid-search.
from java.com.codename1.ui import Form, TextField
from java.com.codename1.ui.layouts import BorderLayout

CUSTOMER = 1


def snippet(renderers):
    # tag::grid-search[]
    grid = renderers()
    search = TextField("", "Search customers", 20, TextField.ANY)

    def on_changed(type, index):
        text = search.getText()
        if len(text) == 0:
            grid.setFilter(None)
            return

        def accept(row):
            customer = row.getValue(CUSTOMER)
            return customer is not None and (
                customer.toString().lower().indexOf(text.lower()) >= 0)

        grid.setFilter(accept)

    search.addDataChangedListener(on_changed)
    form = Form("Orders", BorderLayout())
    form.add(BorderLayout.NORTH, search)
    form.add(BorderLayout.CENTER, grid)
    # end::grid-search[]
