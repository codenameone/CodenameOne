# Python twin of record-venue. Venue is declared in record_entity_venue.py.
from sqlalchemy import select

from developer_guide.snippets.record_entity_venue import Venue


def snippet(session, venue):
    # tag::record-venue[]
    local = session.scalars(select(Venue).where(Venue.home_city == "Springfield")).all()

    # A Python entity is mutable, so the new home is written onto the row; the
    # Java builder made a copy of the record instead.
    venue.home_street = "2 Elm"
    venue.home_city = "Springfield"
    venue.home_lat = 1.5
    venue.home_lng = 2.5
    moved = session.merge(venue)
    # end::record-venue[]
    return moved
