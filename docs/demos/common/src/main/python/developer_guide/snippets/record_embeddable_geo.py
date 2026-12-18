# Python twin of record-embeddable-geo. This edition has no embeddable
# mapping: Geo is an immutable value that the entity embedding it maps as
# columns (see record_entity_venue.py).
from dataclasses import dataclass


# tag::record-embeddable-geo[]
@dataclass(frozen=True)
class Geo:
    lat: float
    lng: float
# end::record-embeddable-geo[]
