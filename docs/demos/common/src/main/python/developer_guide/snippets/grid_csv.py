# Python twin of grid-csv.
from java.com.codename1.io import CSVParser, CSVWriter


def snippet(input, output):
    # tag::grid-csv[]
    parser = CSVParser()
    rows = parser.parse(input)

    writer = CSVWriter(";")
    # Excel runs a cell that starts with = as a formula; this writes it as text.
    writer.setEscapeFormulas(True)
    writer.write(output, rows)
    # end::grid-csv[]
