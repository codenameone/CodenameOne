# Python twin of component-selector-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import ComponentSelector, Button, Container
from java.com.codename1.ui.table import TableLayout


def snippet(data, num_rows, num_cols):
    # tag::component-selector-java-002[]
    tl = TableLayout(num_rows, num_cols)
    table = Container(tl)
    row_num = 0
    for row in data:
        col_num = 0
        for cell in row:
            table.add(
                tl.createConstraint(row_num, col_num),
                ComponentSelector.select(Button(cell))
                .setUIID("Label")
                .addTags("even" if row_num % 2 == 0 else "odd")
                .asComponent())
            col_num += 1
        row_num += 1
    ComponentSelector.select(".even", table) \
        .setBgColor(0xcccccc) \
        .setBgTransparency(255)
    # end::component-selector-java-002[]
