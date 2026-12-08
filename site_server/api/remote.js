// Пульт: телефон управляет приложением DSP на магнитоле через интернет (когда у магнитолы свой 4G и общей Wi-Fi сети нет).
// Магнитола кладёт свои настройки (op=host) и забирает команды телефона (op=poll); телефон читает настройки (op=state) и шлёт команды (op=cmd).
// Хранилище — то же Vercel KV / Upstash Redis, что и у кодов расстановки. Всё живёт недолго (сутки / минуты).
const URL_=process.env.KV_REST_API_URL||process.env.UPSTASH_REDIS_REST_URL;
const TOK=process.env.KV_REST_API_TOKEN||process.env.UPSTASH_REDIS_REST_TOKEN;
async function pipe(cmds){ const r=await fetch(URL_+'/pipeline',{method:'POST',headers:{Authorization:'Bearer '+TOK,'Content-Type':'application/json'},body:JSON.stringify(cmds)}); const j=await r.json(); return j.map(x=>{ if(x.error) throw new Error(x.error); return x.result; }); }
const K=c=>'dsp:rm:'+c;
module.exports=async(req,res)=>{
  res.setHeader('Cache-Control','no-store'); res.setHeader('Access-Control-Allow-Origin','*'); res.setHeader('Access-Control-Allow-Headers','Content-Type');
  if(req.method==='OPTIONS') return res.status(204).end();
  if(!URL_||!TOK) return res.status(503).json({err:'nokv'});
  try{
    let b=req.method==='POST'?req.body:req.query; if(typeof b==='string') b=JSON.parse(b); b=b||{};
    const code=String(b.code||'').replace(/\D/g,''); if(code.length!==6) return res.status(400).json({err:'code'});
    const op=String(b.op||'');
    // защита от подбора кода (6 цифр): запросы к коду, где нет магнитолы, считаются по адресу — 30 промахов за 15 мин → пауза 15 мин.
    // Свой телефон с верным кодом промахов не делает; магнитола (op=host/poll) не ограничивается
    const ip=String(req.headers['x-real-ip']||String(req.headers['x-forwarded-for']||'').split(',')[0]||'?').trim().slice(0,64);
    const IPK='dsp:rmip:'+ip;
    if(op==='state'||op==='cmd'){ const [miss]=await pipe([['GET',IPK]]); if(+miss>=30) return res.status(429).json({err:'slow'});
      const [v]=await pipe([['EXISTS',K(code)+':v']]); if(!+v){ await pipe([['INCR',IPK],['EXPIRE',IPK,'900']]); return res.status(404).json({err:'nohost'}); } }
    if(req.method==='POST'&&op==='host'){                     // магнитола: свои настройки
      const s=JSON.stringify(b.state||{}); if(s.length>400000) return res.status(400).json({err:'size'});
      await pipe([['SET',K(code)+':s',s,'EX','86400'],['SET',K(code)+':v',String(+b.v||0),'EX','86400']]); return res.status(200).json({ok:1}); }
    if(req.method==='POST'&&op==='cmd'){                      // телефон: команда для магнитолы
      const m=String(b.msg||''); if(!m||m.length>400000) return res.status(400).json({err:'size'});
      await pipe([['RPUSH',K(code)+':q',m],['EXPIRE',K(code)+':q','300'],['SET',K(code)+':alive','1','EX','20']]); return res.status(200).json({ok:1}); }
    if(req.method==='GET'&&op==='wait'){                      // магнитола (редкий опрос): на связи ли телефон и есть ли команды — 2 запроса к базе вместо 3
      const [alive,n]=await pipe([['GET',K(code)+':alive'],['LLEN',K(code)+':q']]); return res.status(200).json({alive:!!alive,n:+n||0}); }
    if(req.method==='GET'&&op==='poll'){                      // магнитола: забрать команды; на связи ли телефон
      const [q,,alive]=await pipe([['LRANGE',K(code)+':q','0','-1'],['DEL',K(code)+':q'],['GET',K(code)+':alive']]); return res.status(200).json({q:q||[],alive:!!alive}); }
    if(req.method==='GET'&&op==='state'){                     // телефон: настройки магнитолы (если новее v)
      const cmds=[['GET',K(code)+':v']]; if(b.alive) cmds.push(['SET',K(code)+':alive','1','EX','20']);
      const [v]=await pipe(cmds); if(v===null) return res.status(404).json({err:'nohost'});
      if(b.v!==undefined&&+b.v>=+v) return res.status(200).json({v:+v});
      const [s]=await pipe([['GET',K(code)+':s']]); return res.status(200).json({v:+v,state:s?JSON.parse(s):null}); }
    res.status(400).json({err:'op'});
  }catch(e){ res.status(500).json({err:'server',msg:String(e.message||e).slice(0,200)}); }
};
