from sqlalchemy import Column, Integer, MetaData, Table, create_engine, insert, or_, select

# (a) & (b) and (a) | (b) are SQLAlchemy's AND and OR, as and_/or_ are.
engine = create_engine("sqlite://")
meta = MetaData()
spans = Table("spans", meta, Column("id", Integer, primary_key=True), Column("lo", Integer), Column("hi", Integer))
meta.create_all(engine)
with engine.begin() as conn:
    conn.execute(insert(spans), [{"id": 1, "lo": 0, "hi": 5}, {"id": 2, "lo": 10, "hi": 20},
                                 {"id": 3, "lo": 30, "hi": 40}])
    q = select(spans.c.id).where(or_((spans.c.hi > 3) & (spans.c.lo < 15), spans.c.id == 3)).order_by(spans.c.id)
    print([r[0] for r in conn.execute(q)])
    q = select(spans.c.id).where((spans.c.lo == 0) | (spans.c.lo == 30)).order_by(spans.c.id)
    print([r[0] for r in conn.execute(q)])
    q = select(spans.c.id).where(~(spans.c.lo == 10) & (spans.c.hi < 30)).order_by(spans.c.id)
    print([r[0] for r in conn.execute(q)])
