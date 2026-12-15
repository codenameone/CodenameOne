# Python twin of deep-links-routing-java-002.
from java.com.codename1.router import Navigation, RouteDispatcher
from java.com.codename1.ui import Form


class ProfileForm(Form):
    def __init__(self, user_id):
        super().__init__()
        self.setTitle("Profile " + user_id)


# tag::deep-links-routing-java-002[]
class Routes(RouteDispatcher):
    def dispatch(self, url):
        if url == "/home":
            return Form("Home")
        if url.startswith("/users/"):
            return ProfileForm(url[len("/users/"):])
        return None


Navigation.setDispatcher(Routes())
# end::deep-links-routing-java-002[]
