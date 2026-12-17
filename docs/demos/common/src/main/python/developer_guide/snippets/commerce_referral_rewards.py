# Python twin of commerce-referral-rewards.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import Dialog


def snippet():
    # tag::commerce-referral-rewards[]
    info = CommerceManager.getInstance().getCustomerInfo()
    for reward in info.getReferralRewards():
        earned = (str(reward.getAmount()) + " " + reward.getCurrencyCode()
                  if reward.isCurrency()
                  else reward.getEntitlementId())
        Dialog.show("Thank you", "Your invite earned you " + str(earned), "OK", None)
    # The reward itself is already in effect: an entitlement answers
    # isEntitled(), and a currency is part of the balance.
    pro = info.isEntitled("pro")
    coins = info.getCurrencyBalance("coins")
    # end::commerce-referral-rewards[]
