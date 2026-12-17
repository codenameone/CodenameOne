"""The server, as the app calls it: implementations the build generated from
the interfaces in ``shared``, whose other half the server implements. Nothing
else in the app builds a URL."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.slate.api import (AccountApi, AdminApi, AppointmentApi, BusinessApi, OwnerApi,
                                                     PaymentApi, ProviderApi)

_account = None
_business = None
_appointments = None
_payments = None
_provider = None
_owner = None
_admin = None


def connect(baseUrl):
    global _account, _business, _appointments, _payments, _provider, _owner, _admin
    _account = RestClients.create(AccountApi, baseUrl)
    _business = RestClients.create(BusinessApi, baseUrl)
    _appointments = RestClients.create(AppointmentApi, baseUrl)
    _payments = RestClients.create(PaymentApi, baseUrl)
    _provider = RestClients.create(ProviderApi, baseUrl)
    _owner = RestClients.create(OwnerApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)


def account():
    """Registration, the account, its preferences and push devices."""
    return _account


def business():
    """The business, its services, providers, locations and free slots."""
    return _business


def appointments():
    """The caller's own appointments, holds and waitlist entries."""
    return _appointments


def payments():
    """Saved cards and the server's payment config."""
    return _payments


def provider():
    """A provider's own diary, hours, time off and calendars."""
    return _provider


def owner():
    """Running the business: catalogue, policy, the team's day, the numbers."""
    return _owner


def admin():
    """Moderation and account administration."""
    return _admin
