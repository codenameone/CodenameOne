# com.codename1.router

Public API in `com.codename1.router` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.router |  | com.codename1.router | Pop-navigation and deep-link routing support. | 
Navigation | router, navigation stack, Navigator, NavController, react-router, go_router, deep link routing, back stack, push pop screens | com.codename1.router.Navigation | In-app navigation API on top of the declarative @Route table. | references/ui-components.md
NavigationEntry |  | com.codename1.router.NavigationEntry | A single frame on the Navigation stack: the URL that produced the form and the Form instance the route built. | 
PopGuard |  | com.codename1.router.PopGuard | Intercept back/pop attempts on a Form. | 
PopReason |  | com.codename1.router.PopReason | Why a back/pop attempt is happening. | 
RouteDispatcher |  | com.codename1.router.RouteDispatcher | Internal contract between the build-time-generated route table and the framework. | 
