# A parameter with a default, shared with a closure, of a constructor only
# ever called with `**kwargs` (as csv's reader builds its dialect): the
# cell holds whatever the callers pass -- a name, a class, an instance --
# not just the default.
import mycsv as csv

print(csv.reader([]).dialect.delimiter, csv.reader([], delimiter="|").dialect.delimiter)
