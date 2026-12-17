# Python twin of repository-unit-of-work (scripts/developer-guide/guide_languages.rb).
from sqlalchemy import String
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class RepositoryRecord(Base):
    __tablename__ = "repository_records"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(200))


# tag::repository-unit-of-work[]
def insert_record(session, record):
    # A repository is a plain function over a session: it adds the row, and
    # the caller decides when the unit of work commits.
    session.add(record)


def insert_open_record(engine):
    session = Session(engine)
    try:
        insert_record(session, RepositoryRecord(name="open"))
        session.commit()
    except Exception:
        session.rollback()
        raise
    finally:
        session.close()
# end::repository-unit-of-work[]
