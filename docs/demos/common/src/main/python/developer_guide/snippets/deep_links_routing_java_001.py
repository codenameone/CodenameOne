# Python twin of deep-links-routing-java-001.
from java.com.codename1.ui import Form


# tag::deep-links-routing-java-001[]
class ProfileForm(Form):
    def __init__(self, user_id):
        super().__init__()
        self.setTitle("Profile " + user_id)
# end::deep-links-routing-java-001[]
