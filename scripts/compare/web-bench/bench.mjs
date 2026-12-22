// usage: node bench.mjs <rounds> <out.jsonl> app1=dir app2=dir ...
import puppeteer from 'puppeteer-core'; import fs from 'node:fs'; import {serve,proxy} from './server.mjs';
const [rounds,out,...apps]=process.argv.slice(2); const CHROME=process.env.CHROME||'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
// DevTools "Slow 4G": 1.6 Mbit/s down, 750 kbit/s up, 150 ms RTT; CPU 4x.
const SLOW={offline:false,latency:150,downloadThroughput:1.6e6/8,uploadThroughput:750e3/8};
const KEYS=['a','n','n','Backspace','Backspace','Backspace'];
async function heap(page){ let t=0; const cs=await page.createCDPSession(); await cs.send('HeapProfiler.collectGarbage'); t+=(await cs.send('Runtime.getHeapUsage')).usedSize; await cs.detach();
  for(const w of page.workers()){try{await w.client.send('HeapProfiler.collectGarbage');t+=(await w.client.send('Runtime.getHeapUsage')).usedSize;}catch(e){}} return t; }
async function once(name,dir,mode){ let browser; const srv=dir.startsWith('http')?await proxy(dir):await serve(dir); try{ return await once2(name,dir,mode,srv,(x)=>{browser=x;}); } finally{ if(browser) await browser.close().catch(()=>{}); srv.close(); } }
async function once2(name,dir,mode,srv,setB){ // mode: gzip | br | slow | fast
  const port=srv.address().port;
  const browser=await puppeteer.launch({executablePath:CHROME,headless:true,args:['--no-sandbox','--disable-extensions','--disable-background-networking']}); setB(browser);
  const page=await browser.newPage(); await page.setViewport({width:1000,height:700});
  const cdp=await page.createCDPSession(); await cdp.send('Network.enable');
  await cdp.send('Network.setCacheDisabled',{cacheDisabled:true});
  if(mode==='gzip') await cdp.send('Network.setExtraHTTPHeaders',{headers:{'Accept-Encoding':'gzip'}});
  const cn1=name==='cn1'; const lat=[]; let firstFrame=null; const errs=[];
  page.on('console',m=>{const t=m.text(); if(t.startsWith('CN1BENCH f '))lat.push(+t.slice(11)); else if(t.startsWith('CN1BENCH first_frame_epoch_ms='))firstFrame=+t.split('=')[1];});
  page.on('pageerror',e=>errs.push(String(e).slice(0,100)));
  if(mode==='slow'){ await cdp.send('Network.emulateNetworkConditions',SLOW); await cdp.send('Emulation.setCPUThrottlingRate',{rate:4});
    page.on('workercreated',async w=>{try{await w.client.send('Emulation.setCPUThrottlingRate',{rate:4});}catch(e){}}); }
  await page.evaluateOnNewDocument((isHtmx)=>{
    window.__lat=[]; const ch=new MessageChannel(); let t0=0; ch.port1.onmessage=()=>{window.__lat.push(performance.now()-t0);};
    // htmx: the filter is a server round trip, so the clock stops at the frame after the swapped-in list, not after the input event.
    if(isHtmx){ document.addEventListener('input',()=>{t0=performance.now();},true); document.addEventListener('htmx:afterSwap',()=>requestAnimationFrame(()=>ch.port2.postMessage(0))); }
    else document.addEventListener('input',()=>{t0=performance.now();requestAnimationFrame(()=>ch.port2.postMessage(0));},true);
    const chk=()=>{ if(!window.__tti){const l=document.getElementById('list'); if(l&&l.children.length>=1000)window.__tti=performance.now();} };
    new MutationObserver(chk).observe(document,{childList:true,subtree:true});
  },name==='htmx');
  const t0=Date.now(); await page.goto(`http://127.0.0.1:${port}/`,{waitUntil:'domcontentloaded',timeout:120000});
  const origin=await page.evaluate(()=>performance.timeOrigin);
  const deadline=Date.now()+(mode==='slow'?240000:60000); let tti=null;
  while(Date.now()<deadline){ if(cn1){ if(firstFrame){tti=firstFrame-origin;break;} } else { const v=await page.evaluate(()=>window.__tti||null); if(v){tti=v;break;} } await sleep(50); }
  if(tti==null) throw new Error(name+' '+mode+' never rendered '+errs.join('|'));
  const fcp=await page.evaluate(()=>new Promise(res=>{const f=()=>{const e=performance.getEntriesByName('first-contentful-paint')[0];return e?e.startTime:null;};const v=f();if(v!=null)return res(v);new PerformanceObserver(l=>{const e=l.getEntriesByName('first-contentful-paint')[0];if(e)res(e.startTime);}).observe({type:'paint',buffered:true});setTimeout(()=>res(null),3000);}));
  await sleep(1500); // settle: remaining requests (fonts, themes)
  const r={app:name,mode,requests:srv.stats.requests,bytes:srv.stats.bytes,fcp,tti,errs,files:{...srv.stats.files}};
  if(mode==='br'){ r.heap_load=await heap(page); const b0=srv.stats.bytes,q0=srv.stats.requests;
    const Q=['a','an','ann','o','or','','ch','e','el','k'];
    for(let i=0;i<50;i++){ const q=Q[i%10]; const n=cn1?lat.length:(await page.evaluate(()=>window.__lat.length));
      if(cn1){ await page.mouse.click(500,35); await sleep(80); } else await page.focus('#q');
      await page.evaluate(()=>document.activeElement.select&&document.activeElement.select());
      if(q) await cdp.send('Input.insertText',{text:q}); else await page.keyboard.press('Delete');
      if(cn1) await page.keyboard.press('Enter'); // the port commits a field's text when the edit session completes
      const d=Date.now()+10000;
      while(Date.now()<d){ const m=cn1?lat.length:(await page.evaluate(()=>window.__lat.length)); if(m>n)break; await sleep(5);} }
    const L=cn1?lat.slice(-50).map(x=>x/1000):(await page.evaluate(()=>window.__lat)); r.filter_ms=L; r.filter_bytes=(srv.stats.bytes-b0)/50; r.filter_requests=(srv.stats.requests-q0)/50; await sleep(500); r.heap_after=await heap(page); }
  return r; }
const modes=['gzip','br','fast','slow'].filter(m=>!process.env.MODES||process.env.MODES.split(',').includes(m)); // 'fast' = unthrottled, same as br but without filter run
const fd=fs.openSync(out,'a');
for(let i=0;i<+rounds;i++) for(const a of apps){ const [n,d]=a.split('='); for(const m of ['gzip','br','slow']){ if(process.env.MODES&&!process.env.MODES.split(',').includes(m))continue;
  try{ const r=await once(n,d,m); r.round=i; fs.writeSync(fd,JSON.stringify(r)+'\n'); console.log(n,m,i,r.requests,r.bytes,Math.round(r.fcp),Math.round(r.tti),r.filter_ms?r.filter_ms.length:''); }catch(e){console.log('FAIL',n,m,i,String(e).slice(0,200));} } }
