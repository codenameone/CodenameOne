/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

// minimal closed-loop HTTP/1.1 keep-alive load client: lc <port> <conns> <secs> <reqfile>
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <pthread.h>
#include <time.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <netinet/tcp.h>
static char *req; static size_t reqlen; static int port; static double secs;
typedef struct { long n, non200, bytes, bodybytes, minb, maxb, closed; } St;
static double now(){ struct timespec t; clock_gettime(CLOCK_MONOTONIC,&t); return t.tv_sec+t.tv_nsec/1e9; }
static void *run(void *a){ St *s=a; s->minb=1<<30; char buf[1<<20];
  int fd=socket(AF_INET,SOCK_STREAM,0); struct sockaddr_in sa={0}; sa.sin_family=AF_INET; sa.sin_port=htons(port); sa.sin_addr.s_addr=htonl(0x7f000001);
  int one=1; setsockopt(fd,IPPROTO_TCP,TCP_NODELAY,&one,sizeof one);
  if(connect(fd,(void*)&sa,sizeof sa)){perror("connect");return 0;}
  double end=now()+secs;
  while(now()<end){
    size_t w=0; while(w<reqlen){ ssize_t k=send(fd,req+w,reqlen-w,0); if(k<=0){s->closed++;return 0;} w+=k; }
    size_t got=0; long need=-1; char *he=0;
    for(;;){ ssize_t k=recv(fd,buf+got,sizeof buf-1-got,0); if(k<=0){s->closed++;return 0;} got+=k; buf[got]=0;
      if(!he){ he=strstr(buf,"\r\n\r\n"); if(he){ char *cl=strcasestr(buf,"content-length:"); if(cl&&cl<he) need=(he+4-buf)+atol(cl+15); else if(strcasestr(buf,"chunked")) need=-2; else {fprintf(stderr,"no length: %.200s\n",buf);exit(2);} } }
      if(he && need==-2 && got>=5 && !memcmp(buf+got-5,"0\r\n\r\n",5)){ need=got; break; }   /* chunked: body bytes then include chunk framing */
      if(he && need>=0 && (long)got>=need) break; }
    if(strncmp(buf+9,"200",3)) s->non200++;
    long b=need-(he+4-buf); s->n++; s->bytes+=got; s->bodybytes+=b; if(b<s->minb)s->minb=b; if(b>s->maxb)s->maxb=b; }
  return 0; }
int main(int c,char**v){ port=atoi(v[1]); int n=atoi(v[2]); secs=atof(v[3]); FILE*f=fopen(v[4],"rb"); req=malloc(1<<20); reqlen=fread(req,1,1<<20,f);
  pthread_t t[256]; St s[256]; memset(s,0,sizeof s); double t0=now(); for(int i=0;i<n;i++)pthread_create(&t[i],0,run,&s[i]); St T={0}; T.minb=1<<30;
  for(int i=0;i<n;i++){pthread_join(t[i],0); T.n+=s[i].n;T.non200+=s[i].non200;T.bytes+=s[i].bytes;T.bodybytes+=s[i].bodybytes;T.closed+=s[i].closed; if(s[i].minb<T.minb)T.minb=s[i].minb; if(s[i].maxb>T.maxb)T.maxb=s[i].maxb;}
  double d=now()-t0; printf("{\"rps\":%.0f,\"n\":%ld,\"non200\":%ld,\"closed\":%ld,\"resp_bytes_avg\":%.1f,\"body_min\":%ld,\"body_max\":%ld,\"req_bytes\":%zu}\n",T.n/d,T.n,T.non200,T.closed,T.n?(double)T.bytes/T.n:0,T.minb,T.maxb,reqlen); }
