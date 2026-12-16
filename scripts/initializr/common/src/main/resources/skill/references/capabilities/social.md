# com.codename1.social

Public API in `com.codename1.social` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AppleSignIn | Sign in with Apple, Apple login | com.codename1.social.AppleSignIn | Sign in with Apple for Codename One. | 
AppleSignInCallback |  | com.codename1.social.AppleSignInCallback | Callback for AppleSignIn#signIn(String, AppleSignInCallback). | 
AppleSignInNative |  | com.codename1.social.AppleSignInNative | Service-provider interface for native Sign in with Apple. | 
AppleSignInResult |  | com.codename1.social.AppleSignInResult | Successful outcome of an AppleSignIn#signIn(String, AppleSignInCallback) call. | 
Auth0Connect |  | com.codename1.social.Auth0Connect | Sign-in via an Auth0 tenant. | 
com.codename1.social |  | com.codename1.social | Connectors for native social network SDK's | 
FacebookConnect | Facebook login, Facebook SDK | com.codename1.social.FacebookConnect | Invokes the native bundled facebook SDK to login/logout of facebook, notice that in order for this to work server build arguments must indicate that you are using the facebook sdk! | 
FirebaseAuth | Firebase Authentication, Firebase login | com.codename1.social.FirebaseAuth | Firebase Authentication client backed by the Identity Toolkit REST API. | 
GoogleConnect | Google Sign-In, login with Google, GoogleSignIn | com.codename1.social.GoogleConnect | Sign-in-with-Google for Codename One. | 
Login | social login base, OAuth login | com.codename1.social.Login | The Login abstract base class is used to simplify Oauth2 authentications services. | 
LoginCallback |  | com.codename1.social.LoginCallback | This class is used to indicate whether login was successful or not, it is an abstract class rather than an interface in order to allow additional features in the future. | 
MicrosoftConnect |  | com.codename1.social.MicrosoftConnect | Sign-in with a Microsoft account (personal, work, or school) backed by Microsoft Entra ID (formerly Azure Active Directory). | 
