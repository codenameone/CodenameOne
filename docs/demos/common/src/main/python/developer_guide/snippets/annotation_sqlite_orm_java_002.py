# Python twin of annotation-sqlite-orm-java-002 (scripts/developer-guide/guide_languages.rb).


def snippet(em, users, u1, u2):
    # tag::annotation-sqlite-orm-java-002[]
    em.beginTransaction()
    try:
        users.insert(u1)
        users.insert(u2)
    except OSError as e:
        em.rollbackTransaction()
        raise e
    # outside the catch on purpose: a commit that fails has already ended
    # the transaction, so rolling back here would throw "No transaction is
    # in progress" over the top of the real failure
    em.commitTransaction()
    # end::annotation-sqlite-orm-java-002[]
