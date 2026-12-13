# Python twin of performance-java-013 (scripts/developer-guide/guide_languages.rb).


def snippet(simd):
    # tag::performance-java-013[]
    bytes = simd.allocByte(64)   # heap, 16-byte aligned, registered
    ints = simd.allocInt(32)    # heap, 16-byte aligned, registered
    floats = simd.allocFloat(32)  # heap, 16-byte aligned, registered
    # end::performance-java-013[]
