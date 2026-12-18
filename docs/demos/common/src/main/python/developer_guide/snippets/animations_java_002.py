# Python twin of animations-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Form
from java.com.codename1.util import LazyValue


# tag::animations-java-002[]
class _FormLater(LazyValue):
    # Useful when passing a value that might not exist to a function, e.g. When we
    # pass a form that we might need to construct dynamically later on.
    def get(self, *args):
        # Returns the actual value; args are optional arguments for creating it.
        return Form("Built on demand")
# end::animations-java-002[]
