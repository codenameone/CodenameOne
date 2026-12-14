# Java interop: a Python list or tuple passed where Java takes an array is
# converted element by element, nested lists to nested arrays. CPython cannot
# import java.*, so java_interop_arrays.out is written by hand -- do not
# regenerate it.
from java.java.util import Arrays

print(Arrays.toString([3, 1, 2]))
print(Arrays.toString([1.5, 2.0]))
print(Arrays.toString(("a", "b", None)))
# deepToString takes Object[]: each row is an Object element, so it stays a
# Python list, as any value passed to an Object parameter does.
print(Arrays.deepToString([[1, "x"], [2.5, None]]))
print(Arrays.equals([1, 2, 3], [1, 2, 3]), Arrays.equals([1, 2], [2, 1]))
print(Arrays.toString([]))
# None is a null array, as it is null for any other reference parameter.
print(Arrays.deepToString(None))
print(Arrays.toString(None), Arrays.equals(None, None), Arrays.equals([1], None))
# An overload taking a non-array reference is still preferred:
# valueOf(Object) answers "null" where valueOf(char[]) would throw.
from java.java.lang import String as JString
print(JString.valueOf(None))

