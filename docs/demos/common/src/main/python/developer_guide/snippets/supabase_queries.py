# Python twin of supabase-queries.
from java.com.codename1.cloud.supabase import Supabase
from java.com.codename1.io import Log


def snippet():
    # tag::supabase-queries[]
    supabase = Supabase("https://xyzcompany.supabase.co", "public-anon-key")

    def on_session(session):
        Log.p("Signed in as " + str(session.getUserId()))

    supabase.auth().signIn("ada@example.com", "secret").ready(on_session)

    def on_rows(rows):
        Log.p(str(len(rows)) + " open todos")

    (supabase.from_("todos").select("id,title,done")
         .eq("done", False)
         .order("created_at", False)
         .limit(20)
         .execute().ready(on_rows))

    todo = {"title": "Buy milk"}
    supabase.from_("todos").insert(todo).returning(True).execute()
    # end::supabase-queries[]
