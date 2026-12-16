// Static server with on-the-fly gzip and brotli (cached per file+encoding), no cache headers.
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import zlib from 'node:zlib';
const types={'.html':'text/html; charset=utf-8','.js':'text/javascript','.mjs':'text/javascript','.css':'text/css','.json':'application/json','.wasm':'application/wasm','.res':'application/octet-stream','.ttf':'font/ttf','.gif':'image/gif','.png':'image/png','.dll':'application/octet-stream','.dat':'application/octet-stream','.blat':'application/octet-stream','.svg':'image/svg+xml','.map':'application/json','.ico':'image/x-icon'};
const compressible=/^(text\/|application\/(json|javascript)|image\/svg|font\/ttf)|wasm|octet/;
export function serve(root, port=0){
  const cache=new Map(); const stats={requests:0,bytes:0,files:{}};
  const srv=http.createServer((req,res)=>{
    let p=decodeURIComponent(new URL(req.url,'http://x').pathname); if(p.endsWith('/'))p+='index.html';
    const f=path.join(root,p); if(!f.startsWith(root)||!fs.existsSync(f)||fs.statSync(f).isDirectory()){res.writeHead(404);return res.end();}
    const t=types[path.extname(f)]||'application/octet-stream'; const ae=req.headers['accept-encoding']||'';
    const enc=/\bbr\b/.test(ae)?'br':/\bgzip\b/.test(ae)?'gzip':null;
    const h={'content-type':t,'cache-control':'no-store'}; let body=fs.readFileSync(f);
    const pre=enc&&fs.existsSync(f+(enc==='br'?'.br':'.gz'))?f+(enc==='br'?'.br':'.gz'):null; // build tool's own precompressed output wins
    if(pre){body=fs.readFileSync(pre);h['content-encoding']=enc;}
    else if(enc&&compressible.test(t)){const k=f+enc; if(!cache.has(k))cache.set(k,enc==='br'?zlib.brotliCompressSync(body,{params:{[zlib.constants.BROTLI_PARAM_QUALITY]:5}}):zlib.gzipSync(body,{level:6}));body=cache.get(k);h['content-encoding']=enc;}
    if(p!=='/favicon.ico'){stats.requests++;stats.bytes+=body.length;stats.files[p]=body.length;}
    h['content-length']=body.length; res.writeHead(200,h); res.end(body);
  });
  return new Promise(r=>srv.listen(port,'127.0.0.1',()=>{srv.stats=stats;r(srv);}));
}
