// Короткий код расстановки: телефон отправляет расстановку → получает код из 6 знаков → на магнитоле вводишь код → расстановка подтягивается.
// Хранилище — Vercel KV / Upstash Redis (переменные окружения ставятся сами при подключении хранилища в Vercel → Storage).
const URL_=process.env.KV_REST_API_URL||process.env.UPSTASH_REDIS_REST_URL;
const TOK=process.env.KV_REST_API_TOKEN||process.env.UPSTASH_REDIS_REST_TOKEN;
const ABC='ABCDEFGHJKLMNPQRSTUVWXYZ23456789';               // без 0/O, 1/I — чтобы не путать при вводе
const TTL=60*60*24*90;                                      // 90 дней
async function redis(cmd){ const r=await fetch(URL_,{method:'POST',headers:{Authorization:'Bearer '+TOK,'Content-Type':'application/json'},body:JSON.stringify(cmd)}); const j=await r.json(); if(j.error) throw new Error(j.error); return j.result; }
module.exports=async(req,res)=>{
  res.setHeader('Cache-Control','no-store'); res.setHeader('Access-Control-Allow-Origin','*'); res.setHeader('Access-Control-Allow-Headers','Content-Type');
  if(req.method==='OPTIONS') return res.status(204).end();
  if(!URL_||!TOK) return res.status(503).json({err:'nokv'});
  try{
    if(req.method==='POST'){
      let body=req.body; if(typeof body==='string') body=JSON.parse(body);
      const s=JSON.stringify(body&&body.data); if(!s||s.length>600000) return res.status(400).json({err:'size'});
      const d=JSON.parse(s), sp=d.kind==='full'?(d.S&&d.S.speakers):d.speakers; if(!Array.isArray(sp)||!sp.length||sp.length>40) return res.status(400).json({err:'bad'});   // «всё» или только динамики
      for(let i=0;i<8;i++){ let c=''; for(let k=0;k<6;k++) c+=ABC[Math.floor(Math.random()*ABC.length)];
        const ok=await redis(['SET','t200:lay:'+c,s,'EX',String(TTL),'NX']); if(ok==='OK') return res.status(200).json({code:c}); }
      return res.status(500).json({err:'busy'}); }
    if(req.method==='GET'){
      const c=String(req.query.c||'').toUpperCase().replace(/[^A-Z0-9]/g,''); if(c.length!==6) return res.status(400).json({err:'code'});
      const s=await redis(['GET','t200:lay:'+c]); if(!s) return res.status(404).json({err:'notfound'});
      return res.status(200).json({data:JSON.parse(s)}); }
    res.status(405).json({err:'method'});
  }catch(e){ res.status(500).json({err:'server',msg:String(e.message||e).slice(0,200)}); }
};
