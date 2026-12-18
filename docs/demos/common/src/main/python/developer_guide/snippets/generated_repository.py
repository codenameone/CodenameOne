# Python twin of generated-repository. The Java repository interface becomes
# one function per method, each taking the session it runs on.
from sqlalchemy import String, case, delete, exists, func, select, text, update
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class RepositoryRecord(Base):
    __tablename__ = "repository_records"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(200))
    score: Mapped[int]


# tag::generated-repository[]
def find_by_name_and_score_greater_than(session, name, score, offset, limit):
    return session.scalars(
        select(RepositoryRecord)
        .where(RepositoryRecord.name == name, RepositoryRecord.score > score)
        .order_by(RepositoryRecord.score.desc(), RepositoryRecord.id.asc())
        .offset(offset).limit(limit)).all()


def exists_by_name(session, name):
    return session.scalar(select(exists().where(RepositoryRecord.name == name)))


def count_by_name(session, name):
    return session.scalar(select(func.count()).select_from(RepositoryRecord)
                          .where(RepositoryRecord.name == name))


def delete_by_name(session, name):
    return session.execute(delete(RepositoryRecord)
                           .where(RepositoryRecord.name == name)).rowcount


def find_by_id(session, id):
    # The Java method takes a pessimistic write lock. This edition has no
    # lock mode, so the row is read plainly.
    return session.get(RepositoryRecord, id)


def qualified(session, floor):
    return session.scalar(select(func.sum(
        case((RepositoryRecord.score >= floor, 1), else_=0))))


def native_count(session, name):
    return session.execute(
        text("SELECT COUNT(*) FROM repository_records WHERE name=:name OR name=:name"),
        {"name": name}).scalar()


def revise(session, name, score):
    return session.execute(update(RepositoryRecord)
                           .where(RepositoryRecord.name == name)
                           .values(score=score)).rowcount
# end::generated-repository[]
