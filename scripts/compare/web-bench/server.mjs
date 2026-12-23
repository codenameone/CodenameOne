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

// Reverse proxy in front of a real application server (the Codename One backend in a container).
// It does what nginx or a CDN would: brotli (q5) or gzip (q6) of compressible responses, counted like the static server.
// Compression happens per response (dynamic), except /static/ which is cached like any static asset.
export function proxy(upstream, port=0){
  const u=new URL(upstream); const cache=new Map(); const stats={requests:0,bytes:0,files:{}};
  const srv=http.createServer((req,res)=>{
    const p=new URL(req.url,'http://x').pathname; const ae=req.headers['accept-encoding']||'';
    const enc=/\bbr\b/.test(ae)?'br':/\bgzip\b/.test(ae)?'gzip':null;
    const up=http.request({host:u.hostname,port:u.port,path:req.url,method:req.method,headers:Object.fromEntries(['accept','hx-request','hx-target','hx-current-url'].filter(k=>req.headers[k]).map(k=>[k,req.headers[k]]))},ur=>{
      const chunks=[]; ur.on('data',c=>chunks.push(c)); ur.on('end',()=>{
        let body=Buffer.concat(chunks); const t=(ur.headers['content-type']||'').split(';')[0]; const h={...ur.headers}; delete h['transfer-encoding']; delete h['content-length'];
        h['cache-control']='no-store';
        if(enc&&compressible.test(t)){ const k=enc+req.url; const fn=()=>enc==='br'?zlib.brotliCompressSync(body,{params:{[zlib.constants.BROTLI_PARAM_QUALITY]:5}}):zlib.gzipSync(body,{level:6});
          if(p.startsWith('/static/')){ if(!cache.has(k))cache.set(k,fn()); body=cache.get(k); } else body=fn(); h['content-encoding']=enc; }
        if(p!=='/favicon.ico'){stats.requests++;stats.bytes+=body.length;stats.files[req.url.split('?')[0]]=(stats.files[req.url.split('?')[0]]||0)+body.length;}
        h['content-length']=body.length; res.writeHead(ur.statusCode,h); res.end(body); }); });
    up.on('error',()=>{res.writeHead(502);res.end();}); up.end();
  });
  return new Promise(r=>srv.listen(port,'127.0.0.1',()=>{srv.stats=stats;r(srv);}));
}
