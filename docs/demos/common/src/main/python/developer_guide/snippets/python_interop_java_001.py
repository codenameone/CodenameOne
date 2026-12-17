# Python twin of python-interop-java-001: the Python module the Java side imports.


# tag::python-interop-java-001[]
# pricing.py
def total(cart):
    return sum(item["price"] * item["qty"] for item in cart)
# end::python-interop-java-001[]
