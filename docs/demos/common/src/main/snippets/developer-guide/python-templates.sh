# Commands of the Python editions of the sample templates in the developer guide.

# tag::bastion-sh-python-run[]
scripts/bastion/run-python-e2e.sh
scripts/bastion/run-python-e2e.sh --python-server
# end::bastion-sh-python-run[]

# tag::bastion-sh-python-test[]
mvn -f scripts/bastion/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/bastion/python-backend/tests
# end::bastion-sh-python-test[]

# tag::bastion-sh-python-assemble[]
python3 scripts/python-template.py bastion target/bastion-python
cd target/bastion-python
# end::bastion-sh-python-assemble[]

# tag::dash-sh-python-run[]
scripts/dash/run-python-e2e.sh
scripts/dash/run-python-e2e.sh --python-server
# end::dash-sh-python-run[]

# tag::dash-sh-python-test[]
mvn -f scripts/dash/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/dash/python-backend/tests
# end::dash-sh-python-test[]

# tag::dash-sh-python-assemble[]
python3 scripts/python-template.py dash target/dash-python
cd target/dash-python
# end::dash-sh-python-assemble[]

# tag::fieldline-sh-python-run[]
scripts/fieldline/run-python-e2e.sh
scripts/fieldline/run-python-e2e.sh --python-server
# end::fieldline-sh-python-run[]

# tag::fieldline-sh-python-test[]
mvn -f scripts/fieldline/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/fieldline/python-backend/tests
# end::fieldline-sh-python-test[]

# tag::fieldline-sh-python-test-db[]
CN1_TEST_DATABASE_URL="postgres://cn1:secret@localhost:5432/cn1?sslmode=disable" \
  M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/fieldline/python-backend/tests
# end::fieldline-sh-python-test-db[]

# tag::fieldline-sh-python-assemble[]
python3 scripts/python-template.py fieldline target/fieldline-python
cd target/fieldline-python
# end::fieldline-sh-python-assemble[]

# tag::ledge-sh-python-run[]
scripts/ledge/run-python-e2e.sh
scripts/ledge/run-python-e2e.sh --python-server
# end::ledge-sh-python-run[]

# tag::ledge-sh-python-test[]
mvn -f scripts/ledge/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/ledge/python-backend/tests
# end::ledge-sh-python-test[]

# tag::ledge-sh-python-assemble[]
python3 scripts/python-template.py ledge target/ledge-python
cd target/ledge-python
# end::ledge-sh-python-assemble[]

# tag::lingo-sh-python-run[]
scripts/lingo/run-python-e2e.sh
scripts/lingo/run-python-e2e.sh --python-server
# end::lingo-sh-python-run[]

# tag::lingo-sh-python-test[]
mvn -f scripts/lingo/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/lingo/python-backend/tests
# end::lingo-sh-python-test[]

# tag::lingo-sh-python-test-db[]
CN1_TEST_DATABASE_URL="postgres://cn1:secret@localhost:5432/cn1?sslmode=disable" \
  M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/lingo/python-backend/tests
# end::lingo-sh-python-test-db[]

# tag::lingo-sh-python-assemble[]
python3 scripts/python-template.py lingo target/lingo-python
cd target/lingo-python
# end::lingo-sh-python-assemble[]

# tag::papercut-sh-python-run[]
scripts/papercut/run-python-e2e.sh
scripts/papercut/run-python-e2e.sh --python-server
# end::papercut-sh-python-run[]

# tag::papercut-sh-python-test[]
mvn -f scripts/papercut/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/papercut/python-backend/tests
# end::papercut-sh-python-test[]

# tag::papercut-sh-python-assemble[]
python3 scripts/python-template.py papercut target/papercut-python
cd target/papercut-python
# end::papercut-sh-python-assemble[]

# tag::parley-sh-python-run[]
scripts/parley/run-python-e2e.sh
scripts/parley/run-python-e2e.sh --python-server
# end::parley-sh-python-run[]

# tag::parley-sh-python-test[]
mvn -f scripts/parley/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/parley/python-backend/tests
# end::parley-sh-python-test[]

# tag::parley-sh-python-assemble[]
python3 scripts/python-template.py parley target/parley-python
cd target/parley-python
# end::parley-sh-python-assemble[]

# tag::plaza-sh-python-run[]
scripts/plaza/run-python-e2e.sh
scripts/plaza/run-python-e2e.sh --python-server
# end::plaza-sh-python-run[]

# tag::plaza-sh-python-test[]
mvn -f scripts/plaza/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/plaza/python-backend/tests
# end::plaza-sh-python-test[]

# tag::plaza-sh-python-assemble[]
python3 scripts/python-template.py plaza target/plaza-python
cd target/plaza-python
# end::plaza-sh-python-assemble[]

# tag::skirmish-sh-python-run[]
scripts/skirmish/run-python-e2e.sh
scripts/skirmish/run-python-e2e.sh --python-server
# end::skirmish-sh-python-run[]

# tag::skirmish-sh-python-test[]
mvn -f scripts/skirmish/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/skirmish/python-backend/tests
# end::skirmish-sh-python-test[]

# tag::skirmish-sh-python-assemble[]
python3 scripts/python-template.py skirmish target/skirmish-python
cd target/skirmish-python
# end::skirmish-sh-python-assemble[]

# tag::slate-sh-python-run[]
scripts/slate/run-python-e2e.sh
scripts/slate/run-python-e2e.sh --python-server
# end::slate-sh-python-run[]

# tag::slate-sh-python-test[]
mvn -f scripts/slate/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/slate/python-backend/tests
# end::slate-sh-python-test[]

# tag::slate-sh-python-assemble[]
python3 scripts/python-template.py slate target/slate-python
cd target/slate-python
# end::slate-sh-python-assemble[]

# tag::tells-sh-python-run[]
scripts/tells/run-python-e2e.sh
scripts/tells/run-python-e2e.sh --python-server
# end::tells-sh-python-run[]

# tag::tells-sh-python-test[]
mvn -f scripts/tells/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1 fastapi uvicorn a2wsgi httpx
M2_REPO=$HOME/.m2/repository python -m pytest -q scripts/tells/python-backend/tests
# end::tells-sh-python-test[]

# tag::tells-sh-python-assemble[]
python3 scripts/python-template.py tells target/tells-python
cd target/tells-python
# end::tells-sh-python-assemble[]

# tag::python-server-sh-test[]
cd python-backend
pip install -e ".[test]"
python -m pytest -q
# end::python-server-sh-test[]

# tag::python-server-sh-test-db[]
CN1_TEST_DATABASE_URL="postgres://cn1:secret@localhost:5432/cn1?sslmode=disable" \
  python -m pytest -q
# end::python-server-sh-test-db[]
