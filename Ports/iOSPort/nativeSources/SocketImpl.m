/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
#import "SocketImpl.h"
#include <ifaddrs.h>
#include <sys/socket.h>
#include <sys/ioctl.h>
#include <netinet/in.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <arpa/inet.h>
#include "xmlvm.h"
#import "CodenameOne_GLViewController.h"

@implementation SocketImpl

-(id)init {
    self = [super init];
    if(self != nil) {
        rawFd = -1;   // stream-backed unless an accept installs a descriptor
    }
    return self;
}

// cn1-blocking: parking helper; every caller pairs _yield() with _resume() around one wait
static void _yield() {
#ifdef NEW_CODENAME_ONE_VM
    CN1_YIELD_THREAD; // cn1-parking-helper: half of the _yield()/_resume() pair, balanced at each call site
#endif
}

static void _resume() {
#ifdef NEW_CODENAME_ONE_VM
    CN1_RESUME_THREAD; // cn1-parking-helper: half of the _yield()/_resume() pair, balanced at each call site
#endif
}

-(BOOL)connect:(NSString*)host port:(int)port timeout:(int)timeout{
    CFReadStreamRef readStream;
    CFWriteStreamRef writeStream;
    CFStreamCreatePairWithSocketToHost(NULL, (BRIDGE_CAST CFStringRef)host, port, &readStream, &writeStream);
    inputStream = (BRIDGE_CAST NSInputStream *)readStream;
    outputStream = (BRIDGE_CAST NSOutputStream *)writeStream;
    [inputStream setDelegate:self];
    [outputStream setDelegate:self];
    [inputStream scheduleInRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
    [outputStream scheduleInRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
    // The timeout is a deadline checked by this thread, never a timer on
    // another one. A main-queue timer used to call disconnect, which released
    // both streams while this loop was still asking them for streamStatus: a
    // use-after-free inside CFNetwork (_CFStreamGetStatus -> CFGetTypeID,
    // EXC_BREAKPOINT). Codename One Instant redials every few seconds while
    // no desktop listens, and lost that race within minutes. Only the thread
    // that created the streams touches or releases them here.
    if (inputStream != nil) {
        [inputStream open];
    }
    if (outputStream != nil) {
        [outputStream open];
    }
    NSTimeInterval deadline = timeout > 0
            ? [NSDate timeIntervalSinceReferenceDate] + timeout / 1000.0 : 0;
    BOOL timedOut = NO;
    while (outputStream != nil && inputStream != nil
            && ([outputStream streamStatus] == NSStreamStatusOpening
                || [inputStream streamStatus] == NSStreamStatusOpening)) {
        if (deadline > 0 && [NSDate timeIntervalSinceReferenceDate] >= deadline) {
            timedOut = YES;
            break;
        }
        _yield();
        usleep(100000); // cn1-blocking: parked by the _yield() on the line above
        _resume();
    }
    if (timedOut) {
        [self disconnect];
        errorMessage = @"Connect timeout";
        errorCode = -1;
        connected = NO;
        return NO;
    }
    if (outputStream == nil || inputStream == nil || [self isInputShutdown] || [self isOutputShutdown]) {
        connected = NO;
    } else {
        connected = YES;
    }
    return connected;
}

-(BOOL)startTls:(NSString*)host{
    if (rawFd >= 0 || inputStream == nil || outputStream == nil) {
        errorMessage = @"TLS is only available on connected client sockets";
        return NO;
    }
    // Setting the SSL settings on streams that are already open is CFNetwork's
    // STARTTLS: everything written or read from here on goes through TLS. The
    // peer name turns on host name validation; the chain is checked against the
    // system trust store because kCFStreamSSLValidatesCertificateChain defaults on.
    // The handshake then runs on its own, and this waits for its outcome so a
    // rejected certificate is this call's NO with a reason, as on every other
    // port, rather than a bare error on the first read. Polling the streams
    // drives it; no run loop needs to spin. Done means the output stream has
    // space AND a peer trust exists: space alone can be reported before the
    // server has answered.
#if TARGET_OS_WATCH
    // watchOS has no CFNetwork SSL stream properties; isTlsSupported() is
    // false there, so this is only reached by a caller that did not ask.
    errorMessage = @"TLS sockets are not supported on watchOS";
    return NO;
#elif !defined(CN1_INCLUDE_SOCKET_TLS)
    // The builder compiles TLS in when the application references an API that
    // can start it (see CN1_INCLUDE_SOCKET_TLS in SocketImpl.h); this one
    // references none.
    errorMessage = @"TLS sockets were not compiled into this application";
    return NO;
#else
    NSDictionary *settings = [NSDictionary dictionaryWithObjectsAndKeys:
            host, (BRIDGE_CAST NSString *)kCFStreamSSLPeerName,
            nil];
    BOOL inOk = CFReadStreamSetProperty((BRIDGE_CAST CFReadStreamRef)inputStream,
            kCFStreamPropertySSLSettings, (BRIDGE_CAST CFTypeRef)settings);
    BOOL outOk = CFWriteStreamSetProperty((BRIDGE_CAST CFWriteStreamRef)outputStream,
            kCFStreamPropertySSLSettings, (BRIDGE_CAST CFTypeRef)settings);
    if (!inOk || !outOk) {
        errorMessage = @"Failed to start TLS";
        return NO;
    }
    NSTimeInterval deadline = [NSDate timeIntervalSinceReferenceDate] + 30;
    for (;;) {
        NSStreamStatus os = [outputStream streamStatus];
        NSStreamStatus is = [inputStream streamStatus];
        if (os == NSStreamStatusError || is == NSStreamStatusError
                || os == NSStreamStatusClosed || is == NSStreamStatusClosed
                || os == NSStreamStatusAtEnd || is == NSStreamStatusAtEnd) {
            NSError *e = [outputStream streamError];
            if (e == nil) {
                e = [inputStream streamError];
            }
            errorMessage = [SocketImpl tlsErrorText:e];
            errorCode = e == nil ? -1 : (int)[e code];
            return NO;
        }
        if ([outputStream hasSpaceAvailable]) {
            CFTypeRef trust = CFWriteStreamCopyProperty((BRIDGE_CAST CFWriteStreamRef)outputStream,
                    kCFStreamPropertySSLPeerTrust);
            if (trust != NULL) {
                CFRelease(trust);
                return YES;
            }
        }
        if ([NSDate timeIntervalSinceReferenceDate] >= deadline) {
            errorMessage = @"TLS handshake timed out";
            errorCode = -1;
            return NO;
        }
        _yield();
        usleep(10000); // cn1-blocking: parked by the _yield() on the line above
        _resume();
    }
#endif
}

#if defined(CN1_INCLUDE_SOCKET_TLS) && !TARGET_OS_WATCH
// Secure Transport's status codes for the failures a user can act on; CFNetwork
// reports them as the stream error's code with no useful description.
+(NSString*)tlsErrorText:(NSError*)e {
    if (e == nil) {
        return @"TLS handshake failed: connection closed";
    }
    switch ([e code]) {
        case -9807: return @"TLS certificate rejected: the certificate is not valid for this host (expired, self-signed, untrusted or issued to another name)";
        case -9808: return @"TLS certificate rejected: bad certificate";
        case -9812: return @"TLS certificate rejected: unknown root certificate";
        case -9813: return @"TLS certificate rejected: no root certificate";
        case -9814: return @"TLS certificate rejected: the certificate has expired";
        case -9815: return @"TLS certificate rejected: the certificate is not yet valid";
        case -9843: return @"TLS certificate rejected: the certificate does not match the host name";
        // Literals only: the port has no ARC, and an autoreleased string kept
        // in errorMessage would be freed before the Java side reads it. The
        // status itself is in errorCode.
        default: return @"TLS handshake failed";
    }
}
#endif

-(BOOL)isInputShutdown{
    errorMessage = NULL;
    NSStreamStatus status = [inputStream streamStatus];
    return (status == NSStreamStatusOpening || status == NSStreamStatusNotOpen || NSStreamStatusClosed == status || status == NSStreamStatusError);
}

-(BOOL)isOutputShutdown{
    errorMessage = NULL;
    NSStreamStatus status = [outputStream streamStatus];
    return (status == NSStreamStatusOpening ||  status == NSStreamStatusNotOpen || NSStreamStatusClosed == status || status == NSStreamStatusError);
}

-(int)getAvailableInput{
    if(rawFd >= 0) {
        int pending = 0;
        if(ioctl(rawFd, FIONREAD, &pending) < 0) {
            return 0;
        }
        return pending;
    }
    //return availableValue;
    return [inputStream hasBytesAvailable] ? 1 : 0;
}

-(NSString*)getErrorMessage{
    return errorMessage;
}

+(NSString*)getIP{
  NSString *address = @"error";
  struct ifaddrs *interfaces = NULL;
  struct ifaddrs *temp_addr = NULL;
  int success = 0;

  // retrieve the current interfaces - returns 0 on success
  success = getifaddrs(&interfaces);
  if (success == 0) {
    // Loop through linked list of interfaces
    temp_addr = interfaces;
    while (temp_addr != NULL) {
      if( temp_addr->ifa_addr->sa_family == AF_INET) {
        // Check if interface is en0 which is the wifi connection on the iPhone
        if ([[NSString stringWithUTF8String:temp_addr->ifa_name] isEqualToString:@"en0"]) {
          // Get NSString from C String
          address = [NSString stringWithUTF8String:inet_ntoa(((struct sockaddr_in *)temp_addr->ifa_addr)->sin_addr)];
        }
      }

      temp_addr = temp_addr->ifa_next;
    }
  }

  // Free memory
  freeifaddrs(interfaces);

  return address;
}

-(NSData*)readFromStream{
    uint8_t buffer[8192];
    int len;

    if(rawFd >= 0) {
        // Blocking recv: the caller is a reader thread and expects to wait for data,
        // and returning nil in a spin would burn the CPU.
        //
        // EINTR is retried rather than treated as a disconnect. This process installs
        // signal handlers, so a signal arriving mid-read is an ordinary event here, and
        // dropping a healthy connection because of one would be wrong.
        ssize_t r;
        do {
            _yield();
            r = recv(rawFd, buffer, sizeof(buffer), 0);
            _resume();
        } while(r < 0 && errno == EINTR);
        if(r > 0) {
            return [NSData dataWithBytes:buffer length:r];
        }
        // End of stream or a read error: close here rather than only marking the socket
        // disconnected. The Java side closes a stream by calling disconnectSocket only
        // while the socket still reports itself connected, so leaving the descriptor open
        // once connected is NO would strand it for the life of the process.
        [self closeRawDescriptor];
        return nil;
    }

    if([inputStream hasBytesAvailable]) {
        len = [inputStream read:buffer maxLength:sizeof(buffer)];
        if (len > 0) {
            return [NSData dataWithBytes:buffer length:len];
        }
    }
    return nil;
}

-(void)writeToStream:(NSData*)param{
    if(rawFd >= 0) {
        const uint8_t* bytes = (const uint8_t*)[param bytes];
        size_t remaining = [param length];
        while(remaining > 0) {
            // send() blocks once the send buffer fills, so hand the thread back to the VM
            // across it exactly as the accept and recv paths do; holding it would stall
            // cooperative scheduling for as long as the peer is slow to drain.
            ssize_t w;
            do {
                _yield();
                w = send(rawFd, bytes, remaining, 0);
                _resume();
            } while(w < 0 && errno == EINTR);
            if(w <= 0) {
                [self closeRawDescriptor];
                return;
            }
            bytes += w;
            remaining -= w;
        }
        return;
    }
    [outputStream write:[param bytes] maxLength:[param length]];
}

/// Closes the accepted descriptor once, and records the socket as disconnected. Callers
/// reach this from either direction of the connection failing.
-(void)closeRawDescriptor{
    if(rawFd >= 0) {
        close(rawFd);
        rawFd = -1;
    }
    connected = NO;
}

-(void)disconnect{
    if(rawFd >= 0) {
        [self closeRawDescriptor];
        return;
    }
    if(inputStream != nil) {
        [outputStream close];
        [outputStream removeFromRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
        [inputStream close];
        [inputStream removeFromRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
        [outputStream release];
        [inputStream release];
        inputStream = nil;
        outputStream = nil;
    }
}

-(BOOL)listen:(int)param{
    // Wildcard-bound server sockets remain unsupported on iOS; only the loopback
    // variant below is offered, so an app cannot accidentally publish a listening
    // port to the network.
    return NO;
}

/// Listening sockets bound to loopback, keyed by port, kept across accepts so a caller
/// can accept a sequence of connections the way the desktop and Android ports do.
static NSMutableDictionary* _cn1LoopbackListeners = nil;

+(int)loopbackListenerForPort:(int)port errorOut:(NSString**)errorOut {
    @synchronized([SocketImpl class]) { // cn1-blocking: SocketImpl class monitor guards the loopback listener map; holders create/close a listening socket (no accept/connect), never wait
        if(_cn1LoopbackListeners == nil) {
            _cn1LoopbackListeners = [[NSMutableDictionary alloc] init];
        }
        NSNumber* key = [NSNumber numberWithInt:port];
        NSNumber* existing = [_cn1LoopbackListeners objectForKey:key];
        if(existing != nil) {
            return [existing intValue];
        }
        int fd = socket(AF_INET, SOCK_STREAM, 0);
        if(fd < 0) {
            *errorOut = @"Could not create a socket";
            return -1;
        }
        int yes = 1;
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, sizeof(yes));
        struct sockaddr_in addr;
        memset(&addr, 0, sizeof(addr));
        addr.sin_family = AF_INET;
        addr.sin_port = htons((uint16_t)port);
        // INADDR_LOOPBACK, never INADDR_ANY: this channel must not be reachable from
        // the network, only from the device itself.
        addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        if(bind(fd, (struct sockaddr*)&addr, sizeof(addr)) < 0) {
            *errorOut = [NSString stringWithFormat:@"Could not bind port %i on loopback", port];
            close(fd);
            return -1;
        }
        if(listen(fd, 50) < 0) {
            *errorOut = [NSString stringWithFormat:@"Could not listen on port %i", port];
            close(fd);
            return -1;
        }
        [_cn1LoopbackListeners setObject:[NSNumber numberWithInt:fd] forKey:key];
        return fd;
    }
}

/// Closes the listening socket for a port and forgets it, so a thread blocked in accept
/// returns instead of waiting for a client that the caller no longer wants, and a later
/// listener on the same port binds a fresh descriptor.
+(void)closeLoopbackListenerForPort:(int)port {
    @synchronized([SocketImpl class]) { // cn1-blocking: SocketImpl class monitor guards the loopback listener map; holders create/close a listening socket (no accept/connect), never wait
        if(_cn1LoopbackListeners == nil) {
            return;
        }
        NSNumber* key = [NSNumber numberWithInt:port];
        NSNumber* existing = [_cn1LoopbackListeners objectForKey:key];
        if(existing != nil) {
            close([existing intValue]);
            [_cn1LoopbackListeners removeObjectForKey:key];
        }
    }
}

-(BOOL)listenLoopback:(int)param{
    NSString* bindError = nil;
    int listenFd = [SocketImpl loopbackListenerForPort:param errorOut:&bindError];
    if(listenFd < 0) {
        errorMessage = bindError;
        errorCode = -1;
        connected = NO;
        return NO;
    }

    // accept() blocks; hand the VM back this thread while it does. EINTR is retried
    // rather than reported: a signal arriving while parked here is a spurious wakeup, not
    // a request to stop. Stopping arrives as a CLOSED descriptor, which is EBADF.
    int clientFd;
    do {
        _yield();
        clientFd = accept(listenFd, NULL, NULL);
        _resume();
    } while(clientFd < 0 && errno == EINTR);
    if(clientFd < 0) {
        int acceptErrno = errno;
        errorCode = -1;
        connected = NO;
        // Stopping a listener is delivered by closing its descriptor, so these mean
        // "you were asked to stop", not "the accept failed". Reporting them as errors
        // would make every deliberate shutdown look like a fault to the Java side.
        if(acceptErrno == EBADF || acceptErrno == EINVAL) {
            errorMessage = nil;
        } else {
            errorMessage = @"Accept failed";
        }
        return NO;
    }

    // Serve this socket with raw descriptor I/O. An accepted connection is read on a
    // background thread whose run loop never runs, so a scheduled CFStream would open
    // but never deliver a byte.
    //
    // Writing to a peer that has gone away raises SIGPIPE by default, and this process
    // installs a SIGPIPE handler (CodenameOne_GLAppDelegate), so the ordinary case of a
    // client disconnecting mid-write would surface as a signal rather than as the EPIPE
    // the write path is written to handle. SO_NOSIGPIPE turns it into a plain error.
    int noSigPipe = 1;
    setsockopt(clientFd, SOL_SOCKET, SO_NOSIGPIPE, &noSigPipe, sizeof(noSigPipe));
    rawFd = clientFd;
    connected = YES;
    return YES;
}

-(BOOL)isConnected{
    return connected;
}

-(int)getErrorCode{
    return errorCode;
}

-(BOOL)isSupported{
    return YES;
}

- (void)stream:(NSStream *)theStream handleEvent:(NSStreamEvent)streamEvent {
	switch (streamEvent) {
            
		case NSStreamEventOpenCompleted:
            connected = YES;
			break;
            
		case NSStreamEventHasBytesAvailable:
            availableValue = 1;
			break;
            
		case NSStreamEventErrorOccurred:
            errorCode = 1;
            errorMessage = @"General Error";
            connected = NO;
			break;
            
		case NSStreamEventEndEncountered:
            [theStream close];
            [theStream removeFromRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
 			break;
            
		default:
			CN1Log(@"Unknown event");
	}
}

@end
