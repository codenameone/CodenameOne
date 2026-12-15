# Python twin of record-entity-note.
from sqlalchemy import String
from sqlalchemy.orm import Mapped, mapped_column
from developer_guide.snippets.record_entity_customer import Base


# tag::record-entity-note[]
class Note(Base):
    __tablename__ = "note"
    id: Mapped[int] = mapped_column(primary_key=True)
    title: Mapped[str] = mapped_column(String(200))
    score: Mapped[int]
    # The version is a plain column here: this edition has no optimistic
    # lock mapping, so the code that changes a note increments it.
    version: Mapped[int] = mapped_column(nullable=False)
    scratch = None   # not a column: a plain attribute the ORM ignores

    def __init__(self, **values):
        super().__init__(**values)
        if self.score is not None and self.score < 0:
            raise ValueError("score")
# end::record-entity-note[]
