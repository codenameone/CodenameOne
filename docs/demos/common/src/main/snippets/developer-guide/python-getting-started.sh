# The commands of the "Getting started with Python" chapter.
# maven/integration-tests/python-pip-cli-test.sh parses every cn1 line here
# with cn1's own argument parser, and runs the blocks marked RUN in a clean
# environment.

# tag::install[]
pip install codenameone
cn1 doctor
# end::install[]

# tag::new-app[]
cn1 new hello
cd hello
# end::new-app[]

# tag::run[]
cn1 run
# end::run[]

# tag::debug[]
cn1 run --debug
# end::debug[]

# tag::jdb[]
jdb -attach 5005
stop at com.codename1.generated.python.py_main:12
cont
# end::jdb[]

# tag::dependencies[]
cn1 install
# end::dependencies[]

# tag::build-mobile[]
cn1 build android
cn1 build ios
cn1 build ios --release
# end::build-mobile[]

# tag::build-local[]
cn1 build android --local
cn1 build ios --local --open
cn1 build web --local
# end::build-local[]

# tag::build-desktop[]
cn1 build mac
cn1 build windows
cn1 build linux
# end::build-desktop[]

# tag::build-embedded[]
cn1 build linux --local --board rpi5
cn1 device --board rpi5 --host pi.local --user pi
# end::build-embedded[]

# tag::hints[]
cn1 build android -Pcodename1.arg.android.debug=true
# end::hints[]

# RUN
# tag::new-server[]
cn1 new hello-server --kind server
cd hello-server
cn1 run
# end::new-server[]

# RUN
# tag::build-server[]
cn1 build
PORT=9000 ./dist/hello-server
# end::build-server[]

# RUN
# tag::new-cli[]
cn1 new greet --kind cli
cd greet
cn1 run -- World --count 2
# end::new-cli[]

# RUN
# tag::build-cli[]
cn1 build
./dist/greet World --loud
# end::build-cli[]

# tag::test[]
pip install pytest
python -m pytest tests
# end::test[]

# tag::maintenance[]
cn1 upgrade
cn1 clean
cn1 gradle tasks
# end::maintenance[]
