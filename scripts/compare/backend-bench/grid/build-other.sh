#!/bin/bash
# inside localhost/cn1-headless: /S scratch, /G sources. go-std, gin, express, nest
export PATH=$PATH:/usr/local/go/bin GOFLAGS=-mod=mod GOCACHE=/S/go-cache GOPATH=/S/go-cache/path CGO_ENABLED=0
for a in "$@"; do mkdir -p /S/apps/$a; rm -rf /S/src-$a; cp -r /G/${a} /S/src-$a; cd /S/src-$a
  case $a in
    go-std) go mod init bench >/dev/null 2>&1; go build -ldflags="-s -w" -o /S/apps/$a/app . && printf '#!/bin/sh\nexec /arms/go-std/app\n' > /S/apps/$a/run ;;
    gin) go mod init bench >/dev/null 2>&1; go get github.com/gin-gonic/gin@v1.10.0 >/dev/null 2>&1; go build -ldflags="-s -w" -o /S/apps/$a/app . && printf '#!/bin/sh\nexec /arms/gin/app\n' > /S/apps/$a/run ;;
  esac; chmod +x /S/apps/$a/run; echo "BUILT $a rc=$?"; done
