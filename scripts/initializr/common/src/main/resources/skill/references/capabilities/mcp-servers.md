# MCP servers

Which MCP server does what. Native builds, signing, push setup and App Store / Google Play submission go through `codenameone-cloud` (BuildCloud) and nothing else; see `references/cloud-agent.md` for connecting it.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

await_approval | approval, approvalRequired, waiting for the developer to allow | mcp:codenameone-cloud/await_approval | Waits for the developer to allow or deny a call_api request in the browser, then runs it once. | references/cloud-agent.md
call_api | create certificate, provisioning profile, App ID, register device, push setup, submit to App Store, submit to Google Play, analytics setup, crash reporting setup | mcp:codenameone-cloud/call_api | Calls any console endpoint: Apple signing, push, store submission, analytics, crash reporting; sensitive ones go through the approval page. | references/cloud-agent.md
cancel_build | stop build, abort build | mcp:codenameone-cloud/cancel_build | Cancels a queued or running cloud build. | references/cloud-agent.md
cn1-<app> | simulator MCP, drive the app, tap and type in the app, read the screen, UI automation | mcp:cn1-<app> | The running simulator (cn1:agent, or the simulator's MCP menu): read the screen, tap, type. Cannot build or ship the app. | references/mcp-agent-control.md
cn1-backend | backend MCP, local server MCP, exercise endpoints, inspect the backend | mcp:cn1-backend | The project's own backend while it runs locally (http://127.0.0.1:8080/mcp): inspect and exercise endpoints. Cannot build or ship the app. | references/backend.md
codenameone-cloud | BuildCloud, Codename One cloud, Codename One MCP, connect Codename One, cloud.codenameone.com, build server, native build, cloud build, build for iOS without a Mac, build IPA, build APK, build AAB, release build, TestFlight, App Store submission, App Store Connect, Google Play upload, Play Console, publish to the store, ship the app, code signing, iOS certificate, provisioning profile, p12, push credentials, APNs key, FCM server key, crash reports, build quota | mcp:codenameone-cloud | BuildCloud (https://cloud.codenameone.com/api/v1/mcp, http transport, browser sign-in): native iOS/Android/desktop/web cloud builds, signing, push credentials, store submission. | references/cloud-agent.md
get_build | build status, is the build done, build progress | mcp:codenameone-cloud/get_build | One build by id; its done field tells you it finished. | references/cloud-agent.md
get_build_log | build failed, build error, why did the build fail, cloud build log | mcp:codenameone-cloud/get_build_log | The error log of a failed build (the last 64KB). | references/cloud-agent.md
list_api_endpoints | console API, what can BuildCloud do, find an endpoint | mcp:codenameone-cloud/list_api_endpoints | Lists the console API endpoints call_api can reach, filtered by a word in the path. | references/cloud-agent.md
list_builds | list builds, build history, recent builds | mcp:codenameone-cloud/list_builds | Lists cloud builds, filtered by platform and status. | references/cloud-agent.md
start_build | start cloud build from a bundle, browser IDE build | mcp:codenameone-cloud/start_build | Starts a cloud build from a prepared bundle; with a local project build with the Maven/Gradle wrapper instead. | references/cloud-agent.md
whoami | account, plan, remaining builds, build credits, am I logged in | mcp:codenameone-cloud/whoami | The signed-in account, its plan and remaining builds; the first call to make. | references/cloud-agent.md
