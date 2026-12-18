# Python twin of io-java-096.
from java.com.codename1.io import Log, Util
from java.com.codename1.ui import Command, Dialog, Display, Form, FontImage, TextArea, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.table import DefaultTableModel, Table


def snippet():
    # tag::io-java-096[]
    Toolbar.setGlobalToolbar(True)
    s = UIManager.getInstance().getComponentStyle("TitleCommand")
    icon = FontImage.createMaterial(FontImage.MATERIAL_QUERY_BUILDER, s)
    hi = Form("SQL Explorer", BorderLayout())

    def onQuery(e):
        query = TextArea(3, 80)
        ok = Command("Execute")
        cancel = Command("Cancel")
        if Dialog.show("Query", query, ok, cancel) is ok:
            db = None
            cur = None
            try:
                db = Display.getInstance().openOrCreate("MyDB.db")
                sql = query.getText().strip().lower()
                # Deciding this properly means parsing the statement, which is a
                # long way outside a sample about Database and Cursor. These four
                # prefixes always return rows; a CTE can do either, so it goes to
                # execute() and a WITH that ends in a SELECT will report success
                # without a table.
                returnsRows = (sql.startswith("select") or
                               sql.startswith("pragma") or sql.startswith("explain") or
                               sql.startswith("values"))
                if returnsRows:
                    cur = db.executeQuery(query.getText())
                    columns = cur.getColumnCount()
                    hi.removeAll()
                    if columns > 0:
                        more = cur.next()
                        if more:
                            data = []
                            columnNames = [None] * columns
                            for iter in range(columns):
                                columnNames[iter] = cur.getColumnName(iter)
                            while more:
                                currentRow = cur.getRow()
                                currentRowArray = [None] * columns
                                for iter in range(columns):
                                    currentRowArray[iter] = currentRow.getString(iter)
                                data.append(currentRowArray)
                                more = cur.next()
                            arr = data
                            hi.add(BorderLayout.CENTER, Table(DefaultTableModel(columnNames, arr)))
                        else:
                            hi.add(BorderLayout.CENTER, "Query returned no results")
                    else:
                        hi.add(BorderLayout.CENTER, "Query returned no results")
                else:
                    db.execute(query.getText())
                    hi.add(BorderLayout.CENTER, "Query completed successfully")
                hi.revalidate()
            except Exception as err:
                Log.e(err)
                hi.removeAll()
                hi.add(BorderLayout.CENTER, "Error: " + str(err))
                hi.revalidate()
            finally:
                Util.cleanup(db)
                Util.cleanup(cur)

    hi.getToolbar().addCommandToRightBar("", icon, onQuery)
    hi.show()
    # end::io-java-096[]
