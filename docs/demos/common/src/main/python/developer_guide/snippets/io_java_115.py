# Python twin of io-java-115.
from java.com.codename1.io import JSONWriter
from java.java.util import Arrays, HashMap


def snippet(value, writer, outputStream):
    # tag::io-java-115[]
    # One-shot encoding of any Map / List / String / Number / Boolean / null tree
    tree = HashMap()
    tree.put("name", "ada")
    tree.put("values", Arrays.asList([1, 2, 3]))
    json = JSONWriter.toJson(tree)

    # Streaming variants for large outputs (UTF-8)
    JSONWriter.toJson(value, writer)
    JSONWriter.toJson(value, outputStream)
    # end::io-java-115[]
