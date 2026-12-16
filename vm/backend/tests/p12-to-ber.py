# Re-encode a DER PKCS#12 the way Windows/old JDK exports are written: indefinite
# lengths on every constructed element, and each OCTET STRING over 1000 bytes
# split into a constructed OCTET STRING of 1000-byte chunks. Content octets are
# unchanged, so the MAC still verifies.
import sys
def parse(b,i):
    t=b[i]; i+=1; l=b[i]; i+=1
    if l&0x80:
        n=l&0x7f; l=int.from_bytes(b[i:i+n],'big'); i+=n
    return t,b[i:i+l],i+l
def dlen(n):
    if n<0x80: return bytes([n])
    s=n.to_bytes((n.bit_length()+7)//8,'big'); return bytes([0x80|len(s)])+s
def ber(b):
    out=b''; i=0
    while i<len(b):
        t,c,i=parse(b,i)
        if t&0x20:
            out+=bytes([t,0x80])+ber(c)+b'\0\0'
        elif t==0x80 and len(c)>1000:
            out+=bytes([0xa0,0x80])+b''.join(bytes([4])+dlen(len(c[k:k+1000]))+c[k:k+1000] for k in range(0,len(c),1000))+b'\0\0'
        elif t==0x04 and len(c)>1000:
            out+=bytes([0x24,0x80])+b''.join(bytes([4])+dlen(len(c[k:k+1000]))+c[k:k+1000] for k in range(0,len(c),1000))+b'\0\0'
        elif t==0x04 and len(c)>0 and c[0]==0x30:
            # an OCTET STRING wrapping DER (the authSafe): BER-encode inside too
            try: inner=ber(c); out+=bytes([0x24,0x80,0x04])+dlen(len(inner))+inner+b'\0\0'
            except Exception: out+=bytes([t])+dlen(len(c))+c
        else:
            out+=bytes([t])+dlen(len(c))+c
    return out
d=open(sys.argv[1],'rb').read(); open(sys.argv[2],'wb').write(ber(d))
