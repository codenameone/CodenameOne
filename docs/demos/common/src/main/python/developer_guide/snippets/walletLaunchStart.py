# Python twin of walletLaunchStart (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet(isAllowedCaller, failClosed, verifyWalletPayload, showMainForm):
    # tag::walletLaunchStart[]
    def start():
        d = Display.getInstance()
        action = d.getProperty("android.intent.action", None)
        if action == "com.example.wallet.ACTION_VERIFY":
            callerVerified = "true" == d.getProperty("android.intent.caller.verified", "false")
            payload = d.getProperty("android.intent.extra.wallet_payload", d.getProperty("AppArg", None))
            caller = d.getProperty("android.intent.caller", "")

            if not callerVerified or not isAllowedCaller(caller):
                failClosed()  # return declined/canceled via bridge completion API
                return

            verifyWalletPayload(payload, caller)
            return
        showMainForm()
    # end::walletLaunchStart[]
    return start
