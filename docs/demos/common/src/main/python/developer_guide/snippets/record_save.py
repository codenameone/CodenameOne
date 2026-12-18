# Python twin of record-save. Note is declared in record_entity_note.py.
from developer_guide.snippets.record_entity_note import Note


def snippet(session):
    # tag::record-save[]
    draft = Note(title="Groceries", score=3, version=1)
    session.add(draft)
    session.flush()                  # draft.id is the generated key
    draft.score = 5                  # saved with the commit below
    session.commit()
    # end::record-save[]
    return draft
