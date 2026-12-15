# Python twin of annotation-sqlite-orm-java-001.
from datetime import datetime
from typing import Optional
from sqlalchemy import DateTime, String
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


# tag::annotation-sqlite-orm-java-001[]
class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column("full_name", String(200), nullable=False)
    age: Mapped[int]
    created_at: Mapped[Optional[datetime]] = mapped_column(DateTime)
    cache_key = None                                    # <1>
# end::annotation-sqlite-orm-java-001[]
