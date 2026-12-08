/* DSP Car — языки сайта (RU / UK / EN). Сайт написан по-русски; этот модуль на лету переводит текст страницы:
   текстовые узлы, подсказки (title/placeholder), всплывающие окна, надписи на холсте (3D, графики).
   Язык: в приложении задаётся из настроек приложения (CarSoundApp.lang()), на сайте — кнопкой 🌐 (localStorage cs_lang). */
(function () {
  "use strict";
  if (window.CSI18N) return;
  var LS = "cs_lang", lang = "ru", dict = null, pats = null, cache = new Map(), busy = false;
  var CYR = /[А-Яа-яЁё]/, NUM = /\d+(?:[.,]\d+)?/g;
  function pick() {
    try { if (window.CarSoundApp && CarSoundApp.lang) return CarSoundApp.lang() || "ru"; } catch (e) { }
    try { var v = localStorage.getItem(LS); if (v) return v; } catch (e) { }
    return "ru";
  }
  function norm(s) { return s.replace(/\s+/g, " ").trim(); }
  /** Перевод одной строки: точное совпадение (числа как {}), шаблоны, затем по кускам предложений. */
  function tr(s) {
    if (!dict || !s || !CYR.test(s)) return s;
    var c = cache.get(s); if (c !== undefined) return c;
    var lead = s.match(/^\s*/)[0], tail = s.match(/\s*$/)[0], core = norm(s);
    var r = one(core);
    if (r == null) r = pieces(core);
    r = r == null ? s : lead + r + tail;
    if (cache.size > 20000) cache.clear();
    cache.set(s, r); return r;
  }
  var EDGE = /^([^А-Яа-яЁёA-Za-z0-9{]*)([\s\S]*?)([^А-Яа-яЁёA-Za-z0-9}»")]*)$/;
  function one(core) {
    var r = one0(core); if (r != null) return r;
    // стрелки, эмодзи, тире по краям — отдельно (как «↖ Перед Л»)
    var m = EDGE.exec(core); if (m && (m[1] || m[3]) && m[2]) { var r2 = one0(m[2]); if (r2 != null) return m[1] + r2 + m[3]; }
    return null;
  }
  function one0(core) {
    var nums = []; var k = core.replace(NUM, function (m) { nums.push(m); return "{}"; });
    var t = dict[k];
    if (t != null) return fill(t, nums);
    if (pats) for (var i = 0; i < pats.length; i++) { var p = pats[i], m = p[0].exec(core); if (m) { var vals = m.slice(1).map(function (v) { return CYR.test(v) ? tr(v) : v; }); return fill(p[1], vals); } }
    return null;
  }
  function fill(t, vals) { return t.replace(/\{(\d+)\}/g, function (m, i) { var v = vals[+i]; return v == null ? "" : v; }); }
  /** Не нашлось целиком — переводим по кускам (предложения, части через тире/точку/двоеточие). */
  /** Не нашлось целиком — по предложениям; предложение не нашлось — по частям (тире, двоеточие, точка с запятой, скобки). */
  function pieces(core) {
    var any = false;
    var sents = core.split(/(?<=[.!?…])\s+/), out = [];
    for (var i = 0; i < sents.length; i++) {
      var s0 = sents[i], t = CYR.test(s0) ? one(norm(s0)) : s0;
      if (t != null && t !== s0) { any = true; out.push(t); continue; }
      if (t === s0 && !CYR.test(s0)) { out.push(s0); continue; }
      var r = small(s0); if (r != null) { any = true; out.push(r); } else out.push(s0);
    }
    return any ? out.join(" ") : null;
  }
  function small(sn) {
    var parts = sn.split(/(\s*[.!?:;—–·•|()«»]\s*|\s+-\s+)/), any = false, out = "";
    for (var i = 0; i < parts.length; i++) {
      var p = parts[i]; if (!p) continue;
      if (i % 2 === 1 || !CYR.test(p)) { out += p; continue; }
      var t = one(norm(p));
      if (t == null && parts[i + 1]) { var sep = parts[i + 1], ch = sep.trim().charAt(0); if (ch && ".!?:".indexOf(ch) >= 0) { var t2 = one(norm(p) + ch); if (t2 != null) { out += t2 + sep.slice(sep.indexOf(ch) + 1); i++; any = true; continue; } } }
      if (t != null) { out += t; any = true; } else out += p;
    }
    return any ? out : null;
  }
  var ATTR = ["title", "placeholder", "aria-label", "alt"];
  var orig = new WeakMap();   // узел → русский оригинал (для смены языка обратно)
  function doText(n) {
    var v = n.nodeValue; if (!v || !CYR.test(v)) return;
    var p = n.parentNode; if (p && (p.nodeName === "SCRIPT" || p.nodeName === "STYLE" || p.nodeName === "TEXTAREA")) return;
    if (p && p.isContentEditable) return;
    var t = tr(v); if (t !== v) { orig.set(n, v); n.nodeValue = t; }
  }
  function doEl(e) {
    for (var i = 0; i < ATTR.length; i++) { var a = e.getAttribute && e.getAttribute(ATTR[i]); if (a && CYR.test(a)) { var t = tr(a); if (t !== a) e.setAttribute(ATTR[i], t); } }
    if (e.tagName === "INPUT" && (e.type === "button" || e.type === "submit") && CYR.test(e.value)) e.value = tr(e.value);
  }
  function walk(root) {
    if (!root) return;
    if (root.nodeType === 3) { doText(root); return; }
    if (root.nodeType !== 1 && root.nodeType !== 9 && root.nodeType !== 11) return;
    if (root.nodeType === 1) { if (root.nodeName === "SCRIPT" || root.nodeName === "STYLE") return; doEl(root); }
    var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT, null), n;
    while ((n = w.nextNode())) { if (n.nodeType === 3) doText(n); else doEl(n); }
  }
  var mo = null;
  function observe() {
    if (mo) return;
    mo = new MutationObserver(function (list) {
      if (lang === "ru" || !dict) return;
      busy = true;
      for (var i = 0; i < list.length; i++) {
        var m = list[i];
        if (m.type === "characterData") doText(m.target);
        else if (m.type === "attributes") doEl(m.target);
        else for (var j = 0; j < m.addedNodes.length; j++) walk(m.addedNodes[j]);
      }
      busy = false;
    });
    mo.observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ATTR });
  }
  // надписи на холсте (3D-сцена, графики, анализатор)
  (function () {
    var P = window.CanvasRenderingContext2D && CanvasRenderingContext2D.prototype; if (!P) return;
    ["fillText", "strokeText", "measureText"].forEach(function (k) {
      var f = P[k]; P[k] = function (t) { if (lang !== "ru" && typeof t === "string" && CYR.test(t)) { arguments[0] = tr(t); } return f.apply(this, arguments); };
    });
  })();
  // всплывающие окна
  ["alert", "confirm", "prompt"].forEach(function (k) { var f = window[k]; if (!f) return; window[k] = function (m) { if (lang !== "ru" && typeof m === "string") arguments[0] = tr(m); return f.apply(window, arguments); }; });

  function base() { var s = document.currentScript && document.currentScript.src; return s ? s.replace(/[^/]*$/, "") : ""; }
  var BASE = base();
  function load(l, cb) {
    if (l === "ru") { dict = null; pats = null; cb(); return; }
    fetch(BASE + "lang/" + l + ".json").then(function (r) { return r.json(); }).then(function (j) {
      dict = j.exact || {}; pats = (j.pat || []).map(function (p) { try { return [new RegExp(p[0]), p[1]]; } catch (e) { return null; } }).filter(Boolean);
      cache.clear(); cb();
    }).catch(function () { dict = null; cb(); });
  }
  function apply(l) {
    l = l || "ru"; var prev = lang; lang = l;
    try { document.documentElement.lang = l; } catch (e) { }
    if (l === "ru") {
      dict = null; cache.clear();
      if (prev !== "ru") location.reload();   // назад на русский — проще всего перечитать страницу
      return;
    }
    load(l, function () { observe(); walk(document.body); try { document.title = tr(document.title); } catch (e) { } });
  }
  window.CSI18N = {
    get lang() { return lang; },
    set: function (l) { try { localStorage.setItem(LS, l); } catch (e) { } mech(l); apply(l); },
    t: tr
  };
  // кнопка языка на сайте (в приложении язык выбирается в настройках приложения)
  function btn() {
    if (window.CarSoundApp) return;
    var b = document.createElement("button");
    b.id = "csLang"; b.className = "btn sm"; b.title = "Язык / Мова / Language";
    b.style.cssText = "position:fixed;left:8px;bottom:8px;z-index:9999;opacity:.85;padding:4px 8px;font-size:12px";
    var L = { ru: "RU", uk: "UA", en: "EN" }, order = ["ru", "uk", "en"];
    b.textContent = "🌐 " + L[lang];
    b.onclick = function () { var n = order[(order.indexOf(lang) + 1) % 3]; b.textContent = "🌐 " + L[n]; window.CSI18N.set(n); };
    document.body.appendChild(b);
  }
  // «Механик» сайта сам знает языки — даём ему тот же
  function mech(l) { try { localStorage.setItem("myf-lang", JSON.stringify(l)); } catch (e) { } }
  mech(pick());
  function start() { var l = pick(); if (l !== "ru") { apply(l); } btn(); }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start); else start();
})();
