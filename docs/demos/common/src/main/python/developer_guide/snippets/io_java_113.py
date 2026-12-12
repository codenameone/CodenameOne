# Python twin of io-java-113.
from java.com.codename1.io import CSVParser, Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DefaultTableModel, Table
from java.java.io import CharArrayReader


def snippet():
    # tag::io-java-113[]
    hi = Form("CSV Parsing", BorderLayout())
    parser = CSVParser()
    try:
        with CharArrayReader(list('1997,Ford,E350,"Super, ""luxurious"" truck"')) as r:
            data = parser.parse(r)
            columnNames = [None] * len(data[0])
            for iter in range(len(columnNames)):
                columnNames[iter] = "Col " + str(iter + 1)
            tm = DefaultTableModel(columnNames, data)
            hi.add(BorderLayout.CENTER, Table(tm))
    except Exception as err:
        Log.e(err)
    hi.show()
    # end::io-java-113[]
