# Java interop: assigning a public instance field that is not final, as a
# settings holder is used (a solver's weights, layout constraints). CPython
# cannot import java.*, so java_interop_fields.out is written by hand -- do
# not regenerate it.
from java.com.codename1.ui.layouts import GridBagConstraints, Insets

c = GridBagConstraints()
c.gridx = 3
c.weightx = 0.5
c.weighty = 2
print(c.gridx, c.weightx, c.weighty)
c.insets = Insets(1, 2, 3, 4)
c.insets.left = 9
print(c.insets.top, c.insets.left, c.insets.bottom, c.insets.right)
try:
    c.gridy = "two"
    print("assigned text to an int field")
except AttributeError:
    print("text does not fit an int field")
