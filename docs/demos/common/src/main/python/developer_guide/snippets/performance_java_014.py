# Python twin of performance-java-014 (scripts/developer-guide/guide_languages.rb).


def snippet(simd):
    # tag::performance-java-014[]
    scratchB = simd.allocaByte(64)
    scratchI = simd.allocaInt(32)
    scratchF = simd.allocaFloat(32)

    # Deterministic initial contents:
    zeroed = simd.allocaByteZeroed(64)
    filled = simd.allocaIntFilled(32, -1)
    # end::performance-java-014[]
