/* DSP Car — обработка каналов для приложения: ФВЧ/ФНЧ, EQ 10 полос, буст баса, компрессор и лимитер на каждый канал.
   Пресеты раскладывают настройки по каналам по тому, какие динамики стоят на сайте (размер, тип, есть ли саб),
   Приложение — полная замена DSP магнитолы: срезы и обработку делает оно. Приложение берёт это с сайта. */
(function () {
  "use strict";
  if (window.CSCH) return;
  var CH = ["FL", "FR", "RL", "RR"];
  var NM = { FL: "Перед левый", FR: "Перед правый", RL: "Зад левый", RR: "Зад правый" };
  var COL = { FL: "#4ea1ff", FR: "#ff5d5d", RL: "#3ddc84", RR: "#ffb020" };
  var OL = ["31", "63", "125", "250", "500", "1к", "2к", "4к", "8к", "16к"];
  var SD = { tw25: 5, c10: 50, c13: 83, c16: 130, c20: 220, o57: 120, o69: 210 };
  var PRE = [
    { id: "auto", t: "⚖️ Авто по динамикам", d: "Срез низа по размеру динамика. Без саба — немного баса спереди. Компрессор и лимитер канала не включаются: потолок держит общий лимитер приложения." },
    { id: "scene", t: "🎯 Сцена спереди", d: "Перед — главный. Тыл тише, без низа и верха — только «заполняет» салон, сцену не тянет назад." },
    { id: "equal", t: "🔁 Тыл как перед", d: "Все четыре канала обрабатываются одинаково — для задних пассажиров." },
    { id: "loud", t: "🔊 Громко и безопасно", d: "Выше срез низа: двери не получают низ, который не сыграют, и не хрипят на громкости." },
    { id: "bass", t: "🥁 Больше баса", d: "Буст баса на каналах (без саба — сильнее)." },
    { id: "voice", t: "🎙 Голос и подкасты", d: "Разборчивость: подрезан гул, подняты 1–4 кГц." },
    { id: "off", t: "⭕ Без обработки", d: "Каналы как есть." }
  ];

  function M() { return window.MYF && window.MYF.m; }
  function num(v, d) { v = +v; return isFinite(v) ? v : d; }
  function r1(v) { return Math.round(v * 10) / 10; }
  function f1(v) { return String(r1(v)).replace(".", ","); }
  function sg(v) { return (v > 0 ? "+" : v < 0 ? "−" : "") + f1(Math.abs(v)); }
  function esc(s) { return String(s == null ? "" : s).replace(/[&<>"']/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]; }); }

  function sdOf(s) {
    if (!s) return 0;
    if (SD[s.size]) return SD[s.size];
    var m = /(\d+)/.exec(String(s.size || "")); if (m) { var cm = +m[1]; return Math.round(Math.PI * Math.pow(cm * 0.4, 2)); }
    return 100;
  }
  /** Что стоит на каждом канале + есть ли саб + ФВЧ магнитолы. */
  function info() {
    var m = M() || {}, sp = (m.speakers || []).filter(function (s) { return s.use !== false; }), out = {};
    CH.forEach(function (ch) {
      var on = sp.filter(function (s) { return s.ch === ch; });
      var mid = on.filter(function (s) { return s.type !== "tw" && s.type !== "sub"; });
      out[ch] = { on: on.length > 0, mid: mid.length > 0, sd: mid.reduce(function (a, s) { return Math.max(a, sdOf(s)); }, 0), tw: on.some(function (s) { return s.type === "tw"; }), names: on.map(function (s) { return s.name; }) };
    });
    out.sub = sp.some(function (s) { return s.type === "sub"; });
    var f = m.flt || {};
    out.hu = { F: f.F && +f.F.hp || 0, R: f.R && +f.R.hp || 0 };
    return out;
  }
  /** ФВЧ по площади диффузора: 10 см ≈ 110 Гц … 20 см ≈ 40 Гц. */
  function hpFor(sd) {
    if (!sd) return 0;
    var t = [[50, 110], [83, 85], [120, 70], [130, 60], [210, 45], [220, 40]];
    if (sd <= t[0][0]) return t[0][1];
    for (var i = 1; i < t.length; i++) if (sd <= t[i][0]) { var a = t[i - 1], b = t[i], k = (sd - a[0]) / (b[0] - a[0]); return Math.round(a[1] + (b[1] - a[1]) * k); }
    return 40;
  }
  function empty() { return { hp: 0, hpSl: 12, lp: 0, lpSl: 12, eq: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0], bb: 0, bbHz: 60, cOn: false, cThr: -18, cRat: 2, cAtt: 10, cRel: 150, lOn: false, lCeil: -1, lvl: 0 }; }

  /** Пресет → настройки всех четырёх каналов. */
  function build(id) {
    var inf = info(), out = {};
    CH.forEach(function (ch) {
      var c = empty(), s = inf[ch], front = ch === "FL" || ch === "FR";
      if (id === "off" || !s.on) { out[ch] = c; return; }
      var hp = hpFor(s.sd) || 80; if (!front) hp = Math.round(hp * 1.15);
      // приложение — полная замена DSP магнитолы: срез низа ставим всегда сами (ФВЧ магнитолы надо выключить)
      c.hp = hp; c.hpSl = 24;
      // компрессор и лимитер канала пресеты НЕ включают (1.0.91, сборка 184): лимитер канала — без просмотра вперёд, с мгновенной
      // атакой, и стоит до общего лимитера — на ударе баса он первым срезал волну (хрип), а общий лимитер с просмотром вперёд и так
      // держит потолок. Компрессор канала на громких записях постоянно сжимал канал на 3+ дБ (просадка на каждом ударе). Включить их
      // можно только руками — галочками ниже (пресет «Своё»).
      c.cThr = -16; c.cRat = 2; c.cAtt = 8; c.cRel = 180;
      var lowFrom = hp;
      if (!inf.sub && front && s.mid) { c.bb = s.sd >= 120 ? 4 : 3; c.bbHz = Math.max(60, Math.round(lowFrom * 1.6)); }
      if (!front) { c.eq[8] = -1.5; c.eq[9] = -2; }
      if (id === "scene" && !front) { c.hp = Math.max(c.hp, 150); c.lp = 6000; c.lpSl = 12; c.lvl = -6; c.bb = 0; }
      if (id === "equal" && !front) { c.eq = empty().eq; c.lvl = 0; if (!inf.sub && s.mid) { c.bb = s.sd >= 120 ? 4 : 3; c.bbHz = Math.max(60, Math.round(lowFrom * 1.6)); } }
      // компрессор канала мягче и медленнее: было −20 дБ, 3:1, атака 5 мс — на каждом ударе середина проседала до −4 дБ, а весь звук
      // становился тише до −6,6 дБ (замер на трёх треках). −16 дБ, 2:1, 20 мс: громче на 0,6…3,7 дБ, удар тот же, просадка вдвое меньше
      if (id === "loud") { c.hp = Math.round(hp * 1.3); c.cThr = -16; c.cRat = 2; c.cAtt = 20; c.cRel = 200; c.lCeil = -2; c.bb = Math.min(c.bb, 2); }
      if (id === "bass") { if (front || !inf.sub) { c.bb = inf.sub ? 3 : 6; c.bbHz = Math.max(55, Math.round(lowFrom * 1.5)); } c.cThr = -16; c.cRat = 2; c.cAtt = 20; c.cRel = 200; c.lCeil = -1.5; }   // было −18, 2.5:1, 8 мс: тише до −5 дБ, просадка −4,2 дБ; бас тот же
      if (id === "voice") { c.hp = Math.max(c.hp, 120); c.hpSl = 24; c.eq = [0, 0, -1.5, -1, 0, 1.5, 2.5, 2, 0, -1]; c.bb = 0; if (!front) c.lvl = -4; }
      out[ch] = c;
    });
    return out;
  }
  function st() { var m = M(); if (!m) return { p: "auto" }; if (!m.chp || typeof m.chp !== "object") m.chp = { p: "auto" }; return m.chp; }
  /** Текущие настройки каналов (пресет пересчитывается от динамиков, «своё» — как сохранено). */
  function cur() { var s = st(); if (s.p === "own" && s.ch) return s.ch; return build(s.p || "auto"); }
  function save() { try { window.MYF.save(); } catch (e) { } }

  function sum(c, inf, ch) {
    var a = [];
    if (c.hp) a.push("ФВЧ " + c.hp + " Гц");
    if (c.lp) a.push("ФНЧ " + c.lp + " Гц");
    if (c.bb) a.push("бас " + sg(c.bb) + " дБ до " + c.bbHz + " Гц");
    if (c.eq.some(function (v) { return Math.abs(v) > 0.05; })) a.push("EQ");
    if (c.cOn) a.push("компр. " + f1(c.cThr) + " дБ " + f1(c.cRat) + ":1");
    if (c.lOn) a.push("лимит " + f1(c.lCeil) + " дБ");
    if (c.lvl) a.push("уровень " + sg(c.lvl) + " дБ");
    return a.length ? a.join(" · ") : "без обработки";
  }
  var IS = 'style="background:var(--bg);color:var(--text);border:1px solid var(--line);border-radius:8px;padding:5px;width:64px"';
  function inp(ch, k, v, step, w) { return '<input type="number" step="' + step + '" data-chk="' + ch + ":" + k + '" value="' + v + '" ' + (w ? IS.replace("64px", w) : IS) + ">"; }
  function chk(ch, k, v) { return '<input type="checkbox" data-chk="' + ch + ":" + k + '" ' + (v ? "checked" : "") + ">"; }
  function sel(ch, k, v) { return '<select data-chk="' + ch + ":" + k + '" ' + IS.replace("64px", "auto") + '><option value="12" ' + (v == 12 ? "selected" : "") + '>12 дБ/окт</option><option value="24" ' + (v == 24 ? "selected" : "") + ">24 дБ/окт</option></select>"; }

  function html() {
    var s = st(), all = cur(), inf = info();
    var h = '<div class="card" id="csch"><b>🎚 Обработка каналов для приложения DSP</b>' +
      '<p class="mut" style="font-size:12.5px;margin:6px 0">ФВЧ/ФНЧ, свой эквалайзер, буст баса, компрессор и лимитер на <b>каждый канал</b>. Это делает приложение — в магнитолу ничего вбивать не нужно. Работает во всех режимах приложения: «Как DSP», матрица, 4 канала.</p>';
    if (inf.hu.F || inf.hu.R) h += '<div class="warn" style="font-size:12.5px;margin:6px 0">⚠️ В магнитоле включён ФВЧ' + (inf.hu.F ? " (перед " + inf.hu.F + " Гц" : " (") + (inf.hu.R ? (inf.hu.F ? ", " : "") + "тыл " + inf.hu.R + " Гц" : "") + '). Срез делает приложение — в магнитоле поставь ФВЧ «выкл», иначе срез сложится дважды и бас просядет.</div>';
    h += '<div class="seg grid2" style="margin:8px 0">' + PRE.map(function (p) { return '<button class="btn sm ' + (s.p === p.id ? "on" : "") + '" data-chp="' + p.id + '">' + p.t + "</button>"; }).join("") +
      '<button class="btn sm ' + (s.p === "own" ? "on" : "") + '" disabled>✏️ Своё</button></div>';
    var pd = PRE.filter(function (p) { return p.id === s.p; })[0];
    h += '<div class="hint" style="font-size:12.5px">' + (pd ? pd.d : "Правлено вручную. Выбери пресет, чтобы снова считать от динамиков.") + (inf.sub ? " Саб есть — бас на каналах не поднимаем." : "") + "</div>";
    CH.forEach(function (ch) {
      var c = all[ch], i = inf[ch];
      h += '<details style="margin-top:8px;border:1px solid var(--line);border-radius:10px;padding:8px"><summary style="cursor:pointer"><b style="color:' + COL[ch] + '">' + ch + "</b> " + NM[ch] +
        ' <span class="mut" style="font-size:12px" data-chs="' + ch + '">— ' + (i.on ? esc(sum(c, inf, ch)) : "динамиков на канале нет") + "</span></summary>";
      if (i.on) h += '<div class="mut" style="font-size:11.5px;margin:4px 0">' + esc(i.names.join(", ")) + "</div>";
      h += '<div class="frow" style="flex-wrap:wrap;gap:6px;align-items:center;font-size:12.5px;margin-top:6px">' +
        "ФВЧ " + inp(ch, "hp", c.hp, 5) + " Гц " + sel(ch, "hpSl", c.hpSl) + " &nbsp; ФНЧ " + inp(ch, "lp", c.lp, 100) + " Гц " + sel(ch, "lpSl", c.lpSl) + "</div>" +
        '<div class="frow" style="flex-wrap:wrap;gap:6px;align-items:center;font-size:12.5px;margin-top:6px">Буст баса ' + inp(ch, "bb", c.bb, 0.5) + " дБ ниже " + inp(ch, "bbHz", c.bbHz, 5) + " Гц &nbsp; Уровень " + inp(ch, "lvl", c.lvl, 0.5) + " дБ</div>" +
        '<div class="frow" style="flex-wrap:wrap;gap:6px;align-items:center;font-size:12.5px;margin-top:6px">' + chk(ch, "cOn", c.cOn) + " Компрессор: порог " + inp(ch, "cThr", c.cThr, 1) + " дБ, " + inp(ch, "cRat", c.cRat, 0.5, "52px") + ":1, атака " + inp(ch, "cAtt", c.cAtt, 1, "52px") + " мс, спад " + inp(ch, "cRel", c.cRel, 10, "60px") + " мс</div>" +
        '<div class="frow" style="flex-wrap:wrap;gap:6px;align-items:center;font-size:12.5px;margin-top:6px">' + chk(ch, "lOn", c.lOn) + " Лимитер: потолок " + inp(ch, "lCeil", c.lCeil, 0.5) + " дБ</div>" +
        '<div style="display:grid;grid-template-columns:repeat(5,1fr);gap:4px;margin-top:6px;font-size:11px">' +
        OL.map(function (l, k) { return '<label style="display:flex;flex-direction:column;align-items:center" class="mut">' + l + " Гц" + inp(ch, "eq" + k, r1(c.eq[k]), 0.5, "100%") + "</label>"; }).join("") + "</div></details>";
    });
    h += '<p class="mut" style="font-size:11.5px;margin-top:8px">Приложение DSP подтягивает это само (вкладка «Сайт» в приложении). В приложении в канале есть «↩ Как на сайте».</p></div>';
    return h;
  }
  function own() { var s = st(); if (s.p !== "own") { s.ch = JSON.parse(JSON.stringify(cur())); s.p = "own"; } return s.ch; }
  function rerender() { var el = document.getElementById("csch"); if (!el) return; var w = document.createElement("div"); w.innerHTML = html(); var nn = w.firstChild; el.parentNode.replaceChild(nn, el); bind(nn.parentNode); }
  function bind(root) {
    var el = (root && root.querySelector) ? root.querySelector("#csch") : null; if (!el || el.__b) return; el.__b = 1;
    el.addEventListener("click", function (e) {
      var b = e.target.closest && e.target.closest("[data-chp]"); if (!b) return;
      set(b.getAttribute("data-chp"));
    });
    el.addEventListener("change", function (e) {
      var k = e.target.getAttribute && e.target.getAttribute("data-chk"); if (!k) return;
      var p = k.split(":"), ch = p[0], key = p[1], all = own(), c = all[ch];
      if (e.target.type === "checkbox") c[key] = e.target.checked;
      else if (key.indexOf("eq") === 0) c.eq[+key.slice(2)] = Math.max(-12, Math.min(12, num(e.target.value, 0)));
      else {
        var v = num(e.target.value, 0);
        var lim = { hp: [0, 500], lp: [0, 20000], bb: [-12, 12], bbHz: [30, 200], lvl: [-24, 12], cThr: [-50, 0], cRat: [1, 20], cAtt: [0.5, 200], cRel: [5, 2000], lCeil: [-24, 0], hpSl: [12, 24], lpSl: [12, 24] }[key];
        if (lim) v = Math.max(lim[0], Math.min(lim[1], v));
        c[key] = v;
      }
      save();
      var sEl = el.querySelector('[data-chs="' + ch + '"]'); if (sEl) sEl.textContent = "— " + sum(c, info(), ch);
      var ob = el.querySelectorAll("[data-chp]"); for (var i = 0; i < ob.length; i++) ob[i].classList.remove("on");
    });
  }
  function set(id) {
    var s = st(); s.p = id; delete s.ch; save(); rerender();
    try { window.MYF.toast("Каналы: " + (PRE.filter(function (p) { return p.id === id; })[0] || { t: id }).t); } catch (e) { }
  }
  window.CSCH = {
    presets: function () { return PRE.map(function (p) { return { id: p.id, t: p.t, d: p.d }; }); },
    preset: function () { return st().p || "auto"; },
    build: build, set: set, html: html, bind: bind,
    /** Для приложения: [FL, FR, RL, RR] + какой пресет. */
    get: function () { var c = cur(); return { p: st().p || "auto", ch: CH.map(function (k) { return c[k]; }) }; }
  };
})();
