# Python twin of supabase-realtime.
from java.com.codename1.cloud.supabase import Supabase
from java.com.codename1.io import Log


def snippet():
    # tag::supabase-realtime[]
    supabase = Supabase("https://xyzcompany.supabase.co", "public-anon-key")
    (supabase.realtime().channel("todos")
         .onPostgresChanges("*", "public", "todos", None,
                            lambda type, record, oldRecord: Log.p(str(type) + " " + str(record)))
         .subscribe())
    # end::supabase-realtime[]
