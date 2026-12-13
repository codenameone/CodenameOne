# Python twin of performance-java-012 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.util import Simd


def snippet():
    # tag::performance-java-012[]
    simd = Simd.get()  # equivalent to CN.getSimd()
    if simd.isSupported():
        # native SIMD is wired up on this platform
        pass
    # end::performance-java-012[]
