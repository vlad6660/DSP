// Офлайн для T200: страница кэшируется. Когда есть интернет — берём свежую версию с Vercel (и обновляем кэш), нет интернета — из кэша.
const CACHE='myford-v99';
const ASSETS=['./','./index.html','./privacy.html','./about.html','./mech.js','./mode.js','./eqsafe.js','./clipcalc.js','./chan.js','./chp.js','./i18n.js','./lang/en.json','./lang/uk.json','./cars.js','./manifest.webmanifest','./icons/icon-192.png','./icons/icon-512.png','./icons/maskable-192.png','./icons/maskable-512.png','./icons/apple-touch-icon.png'];
self.addEventListener('install',e=>{ e.waitUntil(caches.open(CACHE).then(c=>c.addAll(ASSETS)).then(()=>self.skipWaiting())); });
self.addEventListener('activate',e=>{ e.waitUntil(caches.keys().then(ks=>Promise.all(ks.filter(k=>k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim())); });
self.addEventListener('fetch',e=>{ const r=e.request; if(r.method!=='GET'||new URL(r.url).origin!==location.origin) return;
  if(/\.apk$/i.test(new URL(r.url).pathname)) return; // APK — всегда свежий с сервера, не из кэша
  const isPage=r.mode==='navigate'||r.destination==='document';
  if(isPage){ // сначала сеть (чтобы обновления доходили), без сети — кэш
    // каждая страница кэшируется под своим адресом: раньше любая (privacy.html) записывалась вместо index.html — без сети открывалась не та
    const u=new URL(r.url); const main=u.pathname==='/'||/\/index\.html$/.test(u.pathname);
    e.respondWith(fetch(r).then(res=>{ const cp=res.clone(); if(res.ok) caches.open(CACHE).then(c=>c.put(main?'./index.html':r,cp)); return res; }).catch(()=>(main?caches.match('./index.html'):caches.match(r)).then(m=>m||caches.match('./index.html')).then(m=>m||caches.match('./')))); return; }
  e.respondWith(caches.match(r).then(m=>m||fetch(r).then(res=>{ const cp=res.clone(); caches.open(CACHE).then(c=>c.put(r,cp)); return res; }))); });
self.addEventListener('message',e=>{ if(e.data==='skipWaiting') self.skipWaiting(); });
