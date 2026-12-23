/*
 * UstoPay web — l'espace client dans le navigateur du téléphone.
 *
 * Chaque action appelle la passerelle (POST /api/<méthode>) qui la transmet au serveur par RMI :
 * cette page ne contient aucune règle bancaire, seulement l'affichage. Les montants, mots de passe,
 * plafonds et l'assistant Mizan sont vérifiés par le serveur, exactement comme pour l'application de bureau.
 */
'use strict';
(() => {

const app = document.getElementById('app');

// ==================================================================== état

const S = {
  lang: localStorage.getItem('lang') || (navigator.language || 'fr').slice(0, 2),
  theme: localStorage.getItem('theme') || 'auto',
  acc: null, rates: null, unread: 0, route: 'home', sub: '',
  details: {},                      // cardId → détails révélés (effacés après 60 s)
  mizan: { items: [], busy: false, sheet: null },
  pollTimer: 0,
};
if (!['fr', 'en', 'ar'].includes(S.lang)) S.lang = 'fr';

// ==================================================================== traductions (même dictionnaire que le bureau)

const DICT = { exact: new Map(), templates: [] };

async function loadI18n() {
  try {
    const txt = await (await fetch('/i18n.tsv', { cache: 'no-cache' })).text();
    for (const line of txt.split('\n')) {
      if (!line || line.startsWith('#')) continue;
      const c = line.split('\t');
      if (c.length < 3) continue;
      const un = s => s.replace(/\\n/g, '\n').replace(/\\t/g, '\t');
      const fr = un(c[0]), v = [un(c[1]), un(c[2])];
      DICT.exact.set(fr, v);
      if (fr.includes('{0}')) {
        let re = '^', last = 0, literal = 0; const order = [];
        fr.replace(/\{(\d)\}/g, (m, d, i) => {
          const lit = fr.slice(last, i); re += esc(lit); literal += lit.length;
          re += '([\\s\\S]*?)'; order.push(+d); last = i + m.length; return m;
        });
        const tail = fr.slice(last); re += esc(tail) + '$'; literal += tail.length;
        DICT.templates.push({ re: new RegExp(re), v, order, literal });
      }
    }
    DICT.templates.sort((a, b) => b.literal - a.literal);
  } catch (e) { /* sans dictionnaire : français */ }
  function esc(s) { return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }
}

const LI = () => (S.lang === 'en' ? 0 : 1);

/** Traduit un texte français (exact, ou par modèle « Solde {0} »). Inconnu : renvoyé tel quel. */
function t(s, depth = 0) {
  if (s == null || S.lang === 'fr' || s === '') return s;
  const hit = DICT.exact.get(s);
  if (hit) return ltr(hit[LI()] || s);
  if (depth < 2) for (const tp of DICT.templates) {
    const m = tp.re.exec(s);
    if (!m) continue;
    let out = tp.v[LI()] || s;
    tp.order.forEach((d, i) => { out = out.split('{' + d + '}').join(t(m[i + 1], depth + 1)); });
    return ltr(out);
  }
  return s;
}
/** Modèle avec paramètres : f('Bonjour, {0}', nom). */
function f(tpl, ...args) {
  let s = S.lang === 'fr' ? tpl : ((DICT.exact.get(tpl) || [])[LI()] || tpl);
  args.forEach((a, i) => { s = s.split('{' + i + '}').join(a); });
  return ltr(s);
}
function ltr(s) { return S.lang === 'ar' ? s.replace(/(\d)([   ])(?=\d)/g, '$1‎$2') : s; }

function applyPrefs() {
  const root = document.documentElement;
  root.lang = S.lang;
  root.dir = S.lang === 'ar' ? 'rtl' : 'ltr';
  const dark = S.theme === 'dark' || (S.theme === 'auto' && matchMedia('(prefers-color-scheme: dark)').matches);
  root.dataset.theme = dark ? 'dark' : 'light';
}
matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => { applyPrefs(); });

// ==================================================================== DOM

function el(tag, props, ...kids) {
  const [name, ...cls] = tag.split('.');
  const n = document.createElement(name || 'div');
  if (cls.length) n.className = cls.join(' ');
  if (props != null && (typeof props !== 'object' || props.nodeType || Array.isArray(props))) { kids.unshift(props); props = null; }
  if (props) for (const k in props) {
    const v = props[k];
    if (v == null || v === false) continue;
    if (k === 'text') n.textContent = v;
    else if (k === 'html') n.innerHTML = v;            // uniquement des icônes SVG du code, jamais des données
    else if (k === 'class') n.className += (n.className ? ' ' : '') + v;
    else if (k.startsWith('on')) n.addEventListener(k.slice(2), v);
    else if (k === 'value') n.value = v;
    else if (k === 'checked') n.checked = !!v;
    else n.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) n.append(c.nodeType ? c : document.createTextNode(String(c)));
  return n;
}

const ICONS = {
  home: '<path d="M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z"/>',
  card: '<rect x="3" y="5.5" width="18" height="13" rx="2.5"/><path d="M3 10h18M7 15h3"/>',
  transfer: '<path d="M16.5 3.5 20 7l-3.5 3.5M20 7H8M7.5 20.5 4 17l3.5-3.5M4 17h12"/>',
  grid: '<rect x="4" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.8"/>',
  list: '<path d="M9 6h11M9 12h11M9 18h11M4.5 6h.01M4.5 12h.01M4.5 18h.01"/>',
  chat: '<path d="M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v8a2.5 2.5 0 0 1-2.5 2.5H10l-4.5 3.5V17A2.5 2.5 0 0 1 4 14.5z"/>',
  currency: '<circle cx="12" cy="12" r="8.5"/><path d="M15 8.6a4 4 0 1 0 0 6.8M7.5 10.8h6M7.5 13.2h6"/>',
  percent: '<path d="M18 6 6 18"/><circle cx="7" cy="7" r="2.2"/><circle cx="17" cy="17" r="2.2"/>',
  person: '<circle cx="12" cy="8.5" r="3.8"/><path d="M4.5 20a7.5 7.5 0 0 1 15 0"/>',
  eye: '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="3"/>',
  eyeoff: '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="3"/><path d="M4 4l16 16"/>',
  copy: '<rect x="8.5" y="8.5" width="11" height="11" rx="2.2"/><path d="M15.5 8.5V6.7a2.2 2.2 0 0 0-2.2-2.2H6.7a2.2 2.2 0 0 0-2.2 2.2v6.6a2.2 2.2 0 0 0 2.2 2.2h1.8"/>',
  lock: '<rect x="5" y="10.5" width="14" height="10" rx="2.2"/><path d="M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0v3"/>',
  unlock: '<rect x="5" y="10.5" width="14" height="10" rx="2.2"/><path d="M8.5 10.5V7.5a3.5 3.5 0 0 1 6.8-1.2"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  in: '<path d="M12 4v11m-4.5-4.5L12 15l4.5-4.5M5 19.5h14"/>',
  out: '<path d="M12 15V4M7.5 8.5 12 4l4.5 4.5M5 19.5h14"/>',
  up: '<path d="M12 19V5M6 11l6-6 6 6"/>',
  chev: '<path d="m9 6 6 6-6 6"/>',
  back: '<path d="m15 6-6 6 6 6"/>',
  logout: '<path d="M14 4h3.5A2.5 2.5 0 0 1 20 6.5v11a2.5 2.5 0 0 1-2.5 2.5H14M10 8l-4 4 4 4M6 12h10"/>',
  sliders: '<path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/>',
  alert: '<path d="M12 4 2.8 19.5h18.4z"/><path d="M12 10v4.5M12 17.2v.1"/>',
  check: '<path d="m5 12.5 4.5 4.5L19 7.5"/>',
  shield: '<path d="M12 3.5 5 6v5.5c0 4.2 3 7.6 7 9 4-1.4 7-4.8 7-9V6z"/><path d="m9 12 2 2 4-4"/>',
  star: '<path d="m12 4 2.4 5 5.4.6-4 3.7 1.1 5.4L12 16l-4.9 2.7 1.1-5.4-4-3.7 5.4-.6z"/>',
  bank: '<path d="M3.5 9.5 12 4.5l8.5 5M5 10v8M9.5 10v8M14.5 10v8M19 10v8M3.5 20h17"/>',
  calendar: '<rect x="4" y="5.5" width="16" height="14.5" rx="2.5"/><path d="M4 10h16M8.5 3.5v4M15.5 3.5v4"/>',
  refresh: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4h-4"/>',
  edit: '<path d="M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z"/>',
  key: '<circle cx="8" cy="15" r="4"/><path d="m11 12 8.5-8.5M16 7l2.5 2.5"/>',
  globe: '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17M12 3.5c2.4 2.6 3.5 5.5 3.5 8.5s-1.1 5.9-3.5 8.5c-2.4-2.6-3.5-5.5-3.5-8.5S9.6 6.1 12 3.5z"/>',
  moon: '<path d="M19.5 14.5A7.5 7.5 0 0 1 9.5 4.5a7.5 7.5 0 1 0 10 10z"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M4.6 4.6 6 6M18 18l1.4 1.4M2.5 12h2M19.5 12h2M4.6 19.4 6 18M18 6l1.4-1.4"/>',
  repeat: '<path d="M17 3.5 20.5 7 17 10.5M20.5 7H8a4.5 4.5 0 0 0-4.5 4.5v.5M7 20.5 3.5 17 7 13.5M3.5 17H16a4.5 4.5 0 0 0 4.5-4.5V12"/>',
  trash: '<path d="M4.5 7h15M9.5 7V5a1.5 1.5 0 0 1 1.5-1.5h2A1.5 1.5 0 0 1 14.5 5v2M6.5 7l.8 12a1.5 1.5 0 0 0 1.5 1.4h6.4a1.5 1.5 0 0 0 1.5-1.4l.8-12M10 11v5.5M14 11v5.5"/>',
  download: '<path d="M12 4v11m-4.5-4.5L12 15l4.5-4.5M5 19.5h14"/>',
  sparkle: '<path d="M12 3.5c.6 3.9 2.6 5.9 6.5 6.5-3.9.6-5.9 2.6-6.5 6.5-.6-3.9-2.6-5.9-6.5-6.5 3.9-.6 5.9-2.6 6.5-6.5zM18.5 15.5c.3 1.6 1 2.3 2.5 2.5-1.5.2-2.2.9-2.5 2.5-.3-1.6-1-2.3-2.5-2.5 1.5-.2 2.2-.9 2.5-2.5z"/>',
  faceid: '<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2M9 9.5v1M15 9.5v1M12 9.5v3.5h-1M9.5 15.5a4 4 0 0 0 5 0"/>',
  arrow: '<path d="M5 12h14M13 6l6 6-6 6"/>',
  contactless: '<path d="M8 8.5a5 5 0 0 1 0 7M11.5 6a9 9 0 0 1 0 12M15 3.5a12.5 12.5 0 0 1 0 17"/>',
};
const MIZAN = '<svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">'
  + '<path d="M7.62 16.72A7.7 7.7 0 1 0 4.85 15.12L2.6 18.2Z"/>'
  + '<path stroke-width="1.25" d="M10 5.2v7.4M5.9 6.9h8.2M7.7 12.8h4.6M5.9 6.9 4.7 9.7h2.4zM14.1 6.9l-1.2 2.8h2.4z"/>'
  + '<path fill="currentColor" stroke="none" d="M4.5 9.8a1.4 1.2 0 0 0 2.8 0zM12.7 9.8a1.4 1.2 0 0 0 2.8 0z"/></svg>';

function I(name, size = 22) {
  const span = document.createElement('span');
  span.innerHTML = name === 'mizan' ? MIZAN
    : '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' + ICONS[name] + '</svg>';
  const svg = span.firstChild;
  svg.setAttribute('width', size); svg.setAttribute('height', size);
  svg.setAttribute('aria-hidden', 'true');
  return svg;
}
function badge(icon, tint = '', size = 22) { return el('span.badge' + (tint ? '.' + tint : ''), I(icon, size)); }

// ==================================================================== formats

const SYM = { DZD: 'DA', EUR: '€', USD: '$' };
const nf = () => new Intl.NumberFormat(S.lang === 'en' ? 'en-GB' : 'fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const num = v => nf().format(v || 0);
const money = (v, c = 'DZD') => num(v) + ' ' + SYM[c || 'DZD'];
const signed = (v, c) => (v >= 0 ? '+' : '−') + money(Math.abs(v), c);
const acct = n => (n || '').replace(/(\d{4})(?=\d)/g, '$1 ');
const digits = s => (s || '').replace(/\D/g, '');
function amount(s) {
  const v = Number(String(s || '').replace(/[\s  ]/g, '').replace(',', '.'));
  return String(s || '').trim() === '' || !isFinite(v) ? NaN : v;
}
const date = s => (s ? new Date(String(s).slice(0, 23)) : null);
const pad = n => String(n).padStart(2, '0');
const fmtDate = s => { const d = date(s); return d ? pad(d.getDate()) + '/' + pad(d.getMonth() + 1) + '/' + d.getFullYear() : ''; };
const fmtTime = s => { const d = date(s); return d ? pad(d.getHours()) + ':' + pad(d.getMinutes()) : ''; };
const fmtDT = s => fmtDate(s) + ' ' + fmtTime(s);
function fmtDay(s) {
  const d = date(s), today = new Date(); today.setHours(0, 0, 0, 0);
  const day = new Date(d); day.setHours(0, 0, 0, 0);
  const diff = Math.round((today - day) / 864e5);
  if (diff === 0) return t("Aujourd'hui");
  if (diff === 1) return t('Hier');
  return d.toLocaleDateString(S.lang === 'ar' ? 'ar-DZ' : S.lang === 'en' ? 'en-GB' : 'fr-FR', { day: 'numeric', month: 'long', year: 'numeric' });
}

const TX = {
  OPENING: ['Ouverture du compte', 'bank', ''], DEPOSIT: ['Versement', 'in', 'green'], WITHDRAWAL: ['Retrait', 'out', 'orange'],
  TRANSFER_IN: ['Virement reçu', 'transfer', 'green'], TRANSFER_OUT: ['Virement émis', 'transfer', ''],
  CREDIT: ['Crédit accordé', 'percent', 'green'], EXCHANGE: ['Change de devises', 'currency', 'indigo'],
  INSTALLMENT: ['Échéance de crédit', 'percent', 'orange'], EARLY_REPAYMENT: ['Remboursement anticipé', 'percent', 'orange'],
  COUNTER_DEPOSIT: ['Versement au guichet', 'in', 'green'], COUNTER_WITHDRAWAL: ['Retrait au guichet', 'out', 'orange'],
  CARD_FEE: ['Cotisation carte', 'card', ''], CARD_PAYMENT: ['Paiement par carte', 'card', ''],
};

const TIERS = {
  CLASSIC: { label: 'Classic', fee: 1500, min: 0, pay: 100000, wd: 30000, c: ['#2E80F0', '#164EC4', '#0C2A82'], acc: '#E2E8F2', ink: '#FFFFFF', silver: true },
  GOLD: { label: 'Gold', fee: 4000, min: 80000, pay: 300000, wd: 60000, c: ['#F6DEA0', '#D6AE60', '#9C7030'], acc: '#462E0C', ink: '#342208', silver: false },
  PLATINUM: { label: 'Platinum', fee: 9000, min: 150000, pay: 600000, wd: 100000, c: ['#182448', '#0C142C', '#060A1A'], acc: '#E2C078', ink: '#F0F3FA', silver: false },
  BLACK: { label: 'Black', fee: 20000, min: 300000, pay: 1500000, wd: 200000, c: ['#2E2E32', '#161619', '#08080A'], acc: '#D0D2D8', ink: '#ECECF0', silver: true },
};
const CARD_STATUS = { PENDING: 'En attente', ACTIVE: 'Active', BLOCKED: 'Bloquée', REJECTED: 'Refusée', CANCELLED: 'Opposée' };
const LARGE_WITHDRAWAL = 100000;

// ==================================================================== appels à la passerelle (→ RMI)

class ApiError extends Error {}

async function api(name, ...args) {
  let r;
  try {
    r = await fetch('/api/' + name, {
      method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-UstoPay': '1' },
      body: JSON.stringify(args),
    });
  } catch (e) {
    throw new ApiError(t('Connexion impossible. Vérifiez que vous êtes sur le même réseau que le serveur.'));
  }
  let j = null;
  try { j = await r.json(); } catch (e) { /* réponse vide */ }
  if (r.status === 401 && name !== 'login' && name !== 'session') { expired(j && j.error); throw new ApiError(t((j && j.error) || 'Session expirée, reconnectez-vous.')); }
  if (!j) throw new ApiError(t('Le serveur bancaire est injoignable. Réessayez dans un instant.'));
  if (j.error) throw new ApiError(t(j.error));
  return j.result;
}

function expired(msg) {
  if (!S.acc) return;
  reset();
  toast(t('Session expirée, reconnectez-vous.'), 'err');
  go('login', true);
}

function reset() {
  S.polled = false;
  S.acc = null; S.details = {}; S.mizan.items = []; S.unread = 0;
  clearInterval(S.pollTimer);
  closeAllSheets();
}

async function refreshAccount() {
  try { S.acc = await api('getAccount'); } catch (e) { /* le suivant réessaiera */ }
}

// ==================================================================== composants

function toast(msg, kind = 'ok') {
  const box = document.getElementById('toasts');
  const n = el('div.toast.' + kind, I(kind === 'err' ? 'alert' : 'check', 20), el('span', { text: msg }));
  box.append(n);
  setTimeout(() => { n.classList.add('out'); setTimeout(() => n.remove(), 300); }, kind === 'err' ? 4200 : 2800);
}

function btn(label, opts = {}) {
  const b = el('button.btn' + (opts.kind ? '.' + opts.kind : ''), { type: opts.type || 'button' },
    opts.icon ? I(opts.icon, 20) : null, el('span', { text: label }));
  if (opts.onclick) b.addEventListener('click', opts.onclick);
  b.busy = on => {
    b.disabled = on;
    if (on) { b._html = [...b.childNodes]; b.replaceChildren(el('span.spin')); }
    else if (b._html) { b.replaceChildren(...b._html); b._html = null; }
  };
  return b;
}

function field(label, input, opts = {}) {
  const help = el('span.help', { text: opts.help || '' });
  if (!opts.help) help.classList.add('hidden');
  const box = el('div.input', input, opts.suffix ? el('span.suffix', { text: opts.suffix }) : null);
  const root = el('label.field', label ? el('span', { text: label }) : null, box, help);
  root.input = input;
  root.say = (msg, kind = '') => {
    help.textContent = msg || opts.help || '';
    help.className = 'help' + (kind ? ' ' + kind : '');
    help.classList.toggle('hidden', !help.textContent);
    box.classList.toggle('bad', kind === 'err');
  };
  return root;
}
const input = (props = {}) => el('input', Object.assign({ type: 'text', autocomplete: 'off' }, props));
const moneyInput = (props = {}) => input(Object.assign({ inputmode: 'decimal', placeholder: '0,00', enterkeyhint: 'done' }, props));

function segmented(labels, selected, onchange) {
  const root = el('div.seg', { role: 'tablist' });
  labels.forEach((l, i) => root.append(el('button', {
    type: 'button', text: l, role: 'tab', class: i === selected ? 'on' : null,
    onclick: () => { [...root.children].forEach((c, j) => c.classList.toggle('on', j === i)); onchange(i); },
  })));
  return root;
}

function switchEl(checked, onchange) {
  const inp = el('input', { type: 'checkbox', checked });
  if (onchange) inp.addEventListener('change', () => onchange(inp.checked));
  const s = el('label.switch', inp, el('i'));
  s.input = inp;
  return s;
}

/** Curseur + saisie, toujours d'accord (plafonds, crédit). */
function rangeField(label, value, max, step, cur = 'DZD') {
  const r = el('input', { type: 'range', min: 0, max, step, value });
  const box = moneyInput({ value: String(Math.round(value)) });
  const paint = () => r.style.setProperty('--p', (100 * r.value / max) + '%');
  r.addEventListener('input', () => { box.value = r.value; paint(); });
  box.addEventListener('input', () => {
    const v = amount(box.value);
    if (!isNaN(v)) { r.value = Math.max(0, Math.min(max, v)); paint(); }
  });
  box.addEventListener('blur', () => {
    let v = amount(box.value);
    if (isNaN(v)) v = +r.value;
    v = Math.max(0, Math.min(max, Math.round(v / step) * step));
    box.value = String(v); r.value = v; paint();
  });
  paint();
  const root = el('div.range',
    el('div.top', el('b', { text: label }), el('div.input', box, el('span.suffix', { text: SYM[cur] }))),
    r, el('div.ends', el('span', { text: money(0, cur) }), el('span', { text: money(max, cur) })));
  Object.defineProperty(root, 'value', { get: () => { const v = amount(box.value); return isNaN(v) ? +r.value : Math.max(0, Math.min(max, v)); } });
  return root;
}

// ---------------------------------------------------------------- feuilles

const SHEETS = [];
function sheet(content, opts = {}) {
  const back = el('div.backdrop');
  const sh = el('div.sheet' + (opts.tall ? '.tall' : ''), { role: 'dialog', 'aria-modal': 'true' }, el('div.grab'), content);
  document.body.append(back, sh);
  document.body.style.overflow = 'hidden';
  requestAnimationFrame(() => requestAnimationFrame(() => { back.classList.add('in'); sh.classList.add('in'); }));
  const api = {
    el: sh,
    closed: false,
    close() {
      if (api.closed) return;
      api.closed = true;
      back.classList.remove('in'); sh.classList.remove('in');
      setTimeout(() => { back.remove(); sh.remove(); }, 380);
      SHEETS.splice(SHEETS.indexOf(api), 1);
      if (!SHEETS.length) document.body.style.overflow = '';
      opts.onclose && opts.onclose();
    },
  };
  back.addEventListener('click', () => !opts.sticky && api.close());
  // glisser vers le bas pour fermer
  let y0 = null, dy = 0;
  sh.addEventListener('touchstart', e => {
    const inScroll = e.target.closest('.msgs');
    if ((sh.scrollTop > 0 || (inScroll && inScroll.scrollTop > 0)) && !e.target.closest('.grab, .head')) return;
    y0 = e.touches[0].clientY; dy = 0;
  }, { passive: true });
  sh.addEventListener('touchmove', e => {
    if (y0 == null) return;
    dy = Math.max(0, e.touches[0].clientY - y0);
    if (dy > 4) { sh.style.transition = 'none'; sh.style.transform = 'translateY(' + dy + 'px)'; }
  }, { passive: true });
  sh.addEventListener('touchend', () => {
    if (y0 == null) return;
    sh.style.transition = ''; sh.style.transform = '';
    if (dy > 110 && !opts.sticky) api.close();
    y0 = null;
  });
  SHEETS.push(api);
  return api;
}
function closeAllSheets() { [...SHEETS].forEach(s => s.close()); }
document.addEventListener('keydown', e => { if (e.key === 'Escape' && SHEETS.length) SHEETS[SHEETS.length - 1].close(); });

/** Feuille de confirmation simple (sans mot de passe). */
function confirmSheet({ icon = 'alert', tint = '', title, message, label = 'Confirmer', danger = false }) {
  return new Promise(resolve => {
    let done = false;
    const ok = btn(t(label), { kind: danger ? 'danger' : '', onclick: () => { done = true; sh.close(); resolve(true); } });
    const no = btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() });
    const sh = sheet(el('div', el('span.badge.big' + (tint ? '.' + tint : ''), I(icon, 28)), el('h2', { text: title }),
      el('p.msg', { text: message }), el('div.btns', ok, no)), { onclose: () => !done && resolve(false) });
  });
}

/**
 * Confirmation par mot de passe, pour toute opération d'argent (comme Sheet.confirmWithPassword au bureau).
 * Le mot de passe part avec l'appel au serveur, qui le vérifie (5 erreurs → 60 s de blocage).
 * Un mauvais mot de passe garde la feuille ouverte ; une autre erreur la ferme et est renvoyée.
 */
function confirmPw({ icon = 'lock', tint = '', title, message, label = 'Confirmer', danger = false, call }) {
  return new Promise((resolve, reject) => {
    let settled = false;
    const pw = input({ type: 'password', autocomplete: 'current-password', placeholder: t('Votre mot de passe'), enterkeyhint: 'go' });
    const pf = field(t('Mot de passe'), pw, { help: t("Saisissez votre mot de passe pour confirmer l'opération.") });
    const ok = btn(t(label), { kind: danger ? 'danger' : '', type: 'submit' });
    const no = btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() });
    const form = el('form', { novalidate: true },
      el('span.badge.big' + (tint ? '.' + tint : ''), I(icon, 28)), el('h2', { text: title }), el('p.msg', { text: message }),
      pf, el('div.btns', ok, no));
    form.addEventListener('submit', async e => {
      e.preventDefault();
      if (!pw.value) { pf.say(t('Saisissez votre mot de passe.'), 'err'); pw.focus(); return; }
      ok.busy(true);
      try {
        const r = await call(pw.value);
        settled = true; sh.close(); resolve(r);
      } catch (err) {
        ok.busy(false);
        const m = err.message || '';
        if (/^(Mot de passe|Trop de tentatives|Password|Too many|كلمة|محاولات)/.test(m) || /mot de passe/i.test(m)) {
          pf.say(m, 'err'); pw.value = ''; pw.focus();
        } else { settled = true; sh.close(); reject(err); }
      }
    });
    const sh = sheet(form, { onclose: () => !settled && resolve(undefined) });
    setTimeout(() => pw.focus(), 350);
  });
}

function successSheet(icon, title, lines) {
  const sh = sheet(el('div.center', el('span.badge.big.green', { style: 'margin:8px auto 0' }, I(icon || 'check', 30)),
    el('h2', { text: title }), lines.map(l => el('p.msg', { text: l })), btn(t('Terminé'), { onclick: () => sh.close() })),
    { onclose: () => { const sub = document.querySelector('.pay-balance'); if (sub && S.acc) sub.textContent = f('Solde disponible : {0}', money(S.acc.balance)); } });
}

// ==================================================================== navigation

const TABS = [['home', 'home', 'Accueil'], ['cards', 'card', 'Cartes'], ['pay', 'transfer', 'Payer'], ['more', 'grid', 'Plus']];
const PARENT = { beneficiaries: 'more', statement: 'more', messages: 'more', rates: 'more', credit: 'more', profile: 'more' };

function go(route, replace) {
  const h = '#/' + route;
  if (location.hash === h) render();
  else if (replace) { history.replaceState(null, '', h); render(); }
  else location.hash = h;
}
window.addEventListener('hashchange', () => render());

function render() {
  const [route, sub] = (location.hash.replace(/^#\/?/, '') || 'home').split('/');
  closeAllSheets();
  if (!S.acc) {
    hideBar();
    app.replaceChildren(route === 'register' ? pageRegister() : pageLogin());
    return;
  }
  if (S.acc.mustChangePassword) { hideBar(); app.replaceChildren(pageFirstPassword()); return; }
  S.route = route; S.sub = sub || '';
  const pages = { home: pageHome, cards: pageCards, pay: pagePay, more: pageMore, statement: pageStatement,
    messages: pageMessages, rates: pageRates, beneficiaries: pageBeneficiaries, credit: pageCredit, profile: pageProfile };
  const screen = (pages[route] || pageHome)();
  const parts = [screen];
  if (route !== 'messages') parts.push(fab());
  app.replaceChildren(...parts);
  if (route !== 'messages') tabbar(PARENT[route] || route); else hideBar();
  window.scrollTo(0, 0);
}

// Barre d'onglets « verre liquide » : une capsule flottante et floutée dont la pastille glisse
// d'un onglet à l'autre en s'étirant, et qu'on peut faire glisser du doigt comme sur iOS.
// Elle vit hors de #app pour survivre aux changements de page (sinon l'animation repartirait de zéro).
const BAR = { el: null, pill: null, lang: null, active: null, drag: null };

window.addEventListener('resize', () => { if (BAR.active) { const r = BAR.active; BAR.active = null; movePill(r, false); } });

function hideBar() { BAR.el?.classList.add('gone'); }

function buildBar() {
  BAR.el?.remove();
  BAR.pill = el('span.pill', { 'aria-hidden': 'true' });
  BAR.el = el('nav.tabbar', { 'aria-label': t('Navigation') }, BAR.pill, ...TABS.map(([r, icon, label]) => el('button', {
    type: 'button', 'data-route': r, 'aria-label': t(label),
    onclick: e => { if (BAR.drag?.moved) { e.preventDefault(); return; } pick(r); },
  }, el('span.ic', I(icon, 24)), el('span.lb', { text: t(label) }), r === 'more' && S.unread ? el('span.count', { text: S.unread }) : null)));
  BAR.el.addEventListener('pointerdown', barDown);
  BAR.el.addEventListener('pointermove', barMove);
  BAR.el.addEventListener('pointerup', barUp);
  BAR.el.addEventListener('pointercancel', barUp);
  document.body.append(BAR.el);
  BAR.lang = S.lang; BAR.active = null;
}

function pick(r) {
  const b = BAR.el.querySelector(`[data-route="${r}"] .ic`);
  b?.animate([{ transform: 'scale(1)' }, { transform: 'scale(.82)' }, { transform: 'scale(1.08)' }, { transform: 'scale(1)' }],
    { duration: 380, easing: 'cubic-bezier(.3,.7,.2,1)' });
  if (r === S.route) { render(); return; }
  movePill(r, true);
  go(r);
}

function tabbar(active) {
  if (!BAR.el || BAR.lang !== S.lang) buildBar();
  BAR.el.classList.remove('gone');
  BAR.el.querySelectorAll('button').forEach(b => b.classList.toggle('on', b.dataset.route === active));
  if (BAR.active !== active) movePill(active, BAR.active != null);
}

function slot(r) {
  const b = BAR.el.querySelector(`[data-route="${r}"]`);
  return b ? { x: b.offsetLeft, w: b.offsetWidth } : null;
}

// La pastille part de l'onglet courant, s'étire jusqu'à couvrir les deux, puis se resserre sur la cible.
function movePill(r, animate) {
  const to = slot(r); if (!to) return;
  const from = BAR.active ? slot(BAR.active) : null;
  BAR.active = r;
  const p = BAR.pill;
  p.style.transform = `translateX(${to.x}px)`; p.style.width = to.w + 'px';
  if (!animate || !from || from.x === to.x || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  const left = Math.min(from.x, to.x), span = Math.max(from.x + from.w, to.x + to.w) - left;
  p.getAnimations().forEach(a => a.cancel());
  p.animate([
    { transform: `translateX(${from.x}px) scaleY(1)`, width: from.w + 'px' },
    { transform: `translateX(${left + (to.x > from.x ? span * .18 : 0)}px) scaleY(.86)`, width: span * .82 + 'px', offset: .42 },
    { transform: `translateX(${to.x - (to.x - from.x) * .04}px) scaleY(1.04)`, width: to.w + 'px', offset: .78 },
    { transform: `translateX(${to.x}px) scaleY(1)`, width: to.w + 'px' },
  ], { duration: 460, easing: 'cubic-bezier(.3,.7,.2,1)' });
}

// Glisser le doigt sur la barre : la pastille devient une loupe qui suit le doigt, on lâche sur l'onglet voulu.
function barDown(e) {
  if (e.button > 0) return;
  BAR.drag = { x0: e.clientX, moved: false, id: e.pointerId };
}
function barMove(e) {
  const d = BAR.drag; if (!d || d.id !== e.pointerId) return;
  if (!d.moved) {
    if (Math.abs(e.clientX - d.x0) < 8) return;
    d.moved = true; try { BAR.el.setPointerCapture(e.pointerId); } catch (_) {} BAR.el.classList.add('dragging');
    BAR.pill.getAnimations().forEach(a => a.cancel());
  }
  const box = BAR.el.getBoundingClientRect(), w = BAR.pill.offsetWidth;
  const x = Math.max(6, Math.min(box.width - w - 6, e.clientX - box.left - w / 2));
  BAR.pill.style.transform = `translateX(${x}px)`;
  const r = nearest(x + w / 2);
  BAR.el.querySelectorAll('button').forEach(b => b.classList.toggle('hover', b.dataset.route === r));
}
function barUp(e) {
  const d = BAR.drag; if (!d || d.id !== e.pointerId) return;
  BAR.el.classList.remove('dragging');
  BAR.el.querySelectorAll('.hover').forEach(b => b.classList.remove('hover'));
  if (d.moved) {
    const x = new DOMMatrix(getComputedStyle(BAR.pill).transform).m41;
    const r = nearest(x + BAR.pill.offsetWidth / 2), to = slot(r);
    BAR.active = r;
    BAR.pill.style.transform = `translateX(${to.x}px)`;
    BAR.pill.animate([{ transform: `translateX(${x}px)` }, { transform: `translateX(${to.x}px)` }],
      { duration: 300, easing: 'cubic-bezier(.3,.7,.2,1.25)' });
    if (r !== S.route) go(r);
    setTimeout(() => { BAR.drag = null; }, 0); // avale le « click » qui suit le glisser
  } else BAR.drag = null;
}
function nearest(cx) {
  let best = null, dist = Infinity;
  for (const [r] of TABS) { const s = slot(r); const dd = Math.abs(s.x + s.w / 2 - cx); if (dd < dist) { dist = dd; best = r; } }
  return best;
}

function header(title, subtitle, action, backTo) {
  return el('div',
    backTo ? el('button.back', { type: 'button', onclick: () => go(backTo) }, I('back', 20), el('span', { text: t('Retour') })) : null,
    el('div.head', el('div.grow', el('h1.title', { text: title }), subtitle ? el('p.subtitle', { text: subtitle }) : null), action || null));
}

// ==================================================================== connexion, ouverture de compte

function prefsRow(onchange) {
  const langs = ['fr', 'en', 'ar'];
  return el('div.prefs', segmented(['FR', 'EN', 'ع'], langs.indexOf(S.lang), i => {
    S.lang = langs[i]; localStorage.setItem('lang', S.lang); applyPrefs(); onchange();
  }));
}

// Écran de connexion : un en-tête de marque (aurore animée, sceau, carte qui flotte) et un panneau
// qui remonte par-dessus. Si un compte est mémorisé sur ce téléphone, on n'affiche que le mot de passe.
function pageLogin() {
  const saved = localStorage.getItem('account') || '';
  const num = input({ inputmode: 'numeric', autocomplete: 'username', placeholder: '0000 0000 0000 00', value: acct(saved), maxlength: 17 });
  num.addEventListener('input', () => { const p = num.selectionStart === num.value.length; num.value = acct(digits(num.value).slice(0, 14)); if (p) num.selectionStart = num.selectionEnd = num.value.length; });
  const pw = input({ type: 'password', autocomplete: 'current-password', placeholder: t('Votre mot de passe'), enterkeyhint: 'go' });
  const eye = el('button.eye', { type: 'button', 'aria-label': t('Afficher le mot de passe') }, I('eye', 21));
  eye.addEventListener('click', () => {
    const show = pw.type === 'password';
    pw.type = show ? 'text' : 'password';
    eye.replaceChildren(I(show ? 'eyeoff' : 'eye', 21)); pw.focus();
  });
  const fNum = field(t('Numéro de compte'), num);
  fNum.querySelector('.input').prepend(I('card', 20));
  const fPw = field(t('Mot de passe'), pw);
  fPw.querySelector('.input').prepend(I('lock', 20));
  fPw.querySelector('.input').append(eye);
  const caps = el('div.caps.hidden', I('alert', 16), el('span', { text: t('Majuscules activées') }));
  pw.addEventListener('keyup', e => caps.classList.toggle('hidden', !e.getModifierState?.('CapsLock')));
  const err = el('div.error');
  const go1 = btn(t('Se connecter'), { type: 'submit' });
  go1.append(I('arrow', 20));

  let who = null;
  if (saved) {
    fNum.classList.add('hidden');
    who = el('div.who',
      el('span.avatar', I('person', 22)),
      el('div.grow', el('b', { text: '•••• ' + saved.slice(-4) }), el('small', { text: t('Compte mémorisé') })),
      el('button.link', { type: 'button', text: t('Changer de compte'), onclick: () => {
        who.remove(); fNum.classList.remove('hidden'); num.value = ''; num.focus();
      } }));
  }

  const bio = saved ? passkeyButton(saved, err, () => shake()) : null;
  const form = el('form', { novalidate: true }, who, bio, bio ? el('div.or', el('span', { text: t('ou avec votre mot de passe') })) : null, fNum, fPw, caps, err, go1);
  const shake = () => { form.classList.remove('shake'); void form.offsetWidth; form.classList.add('shake'); };
  form.addEventListener('submit', async e => {
    e.preventDefault();
    const n = digits(num.value);
    if (n.length !== 14) { err.textContent = t('Le numéro doit comporter 14 chiffres.'); shake(); if (!fNum.classList.contains('hidden')) num.focus(); return; }
    if (!pw.value) { err.textContent = t('Saisissez votre mot de passe.'); shake(); pw.focus(); return; }
    err.textContent = ''; go1.busy(true);
    try {
      await api('login', n, pw.value);
      localStorage.setItem('account', n);
      await enter();
      offerPasskey();
    } catch (x) { go1.busy(false); err.textContent = x.message; shake(); pw.value = ''; pw.focus(); }
  });
  if (!bio) setTimeout(() => (saved ? pw : num).focus(), 450);

  const langs = ['fr', 'en', 'ar'], names = { fr: 'FR', en: 'EN', ar: 'ع' };
  const dark = document.documentElement.dataset.theme === 'dark';
  const top = el('div.ltop',
    el('button.chip', { type: 'button', 'aria-label': t('Langue'), onclick: () => {
      S.lang = langs[(langs.indexOf(S.lang) + 1) % 3]; localStorage.setItem('lang', S.lang); applyPrefs(); render();
    } }, I('globe', 18), el('span', { text: names[S.lang] || 'FR' })),
    el('button.chip.round', { type: 'button', 'aria-label': t('Thème'), onclick: () => {
      S.theme = dark ? 'light' : 'dark'; localStorage.setItem('theme', S.theme); applyPrefs(); render();
    } }, I(dark ? 'sun' : 'moon', 18)));

  const mini = el('div.mini', { 'aria-hidden': 'true' },
    el('div.mini-top', el('span.mini-brand', { text: 'UstoPay' }), I('contactless', 20)),
    el('span.mini-chip'),
    el('div.mini-bottom', el('span', { text: '•••• •••• •••• ' + (saved ? saved.slice(-4) : '0000') }), el('span.mini-net')));

  return el('div.login',
    el('div.hero',
      el('div.aurora', el('span'), el('span'), el('span')),
      top,
      el('div.mark', el('div.halo', el('img', { src: '/icon.png', alt: '' })), el('h1', { text: 'UstoPay' }), el('p', { text: t('La banque dans votre poche') })),
      mini),
    el('div.lsheet',
      el('h2', { text: saved ? t('Bon retour') : t('Connexion') }),
      el('p.lsub', { text: saved ? t('Entrez votre mot de passe pour continuer.') : t('Connectez-vous avec votre numéro de compte à 14 chiffres et votre mot de passe.') }),
      form,
      el('div.alt', el('span', { text: t('Pas encore client ?') }), el('button.link', { type: 'button', text: t('Ouvrir un compte'), onclick: () => go('register') })),
      el('div.trust', I('shield', 16), el('span', { text: t('Connexion chiffrée · vos données restent à la banque') }))));
}

function pageRegister() {
  const fFirst = field(t('Prénom'), input({ autocomplete: 'given-name' }));
  const fLast = field(t('Nom'), input({ autocomplete: 'family-name' }));
  const fBirth = field(t('Date de naissance'), input({ type: 'date', autocomplete: 'bday' }));
  const fPhone = field(t('Téléphone'), input({ type: 'tel', autocomplete: 'tel', placeholder: '0550 12 34 56' }));
  const fMail = field(t('E-mail'), input({ type: 'email', autocomplete: 'email', placeholder: 'nom@exemple.dz' }));
  const fAddr = field(t('Adresse'), input({ autocomplete: 'street-address', placeholder: t('Rue, ville') }));
  const fSal = field(t('Salaire mensuel net'), moneyInput(), { suffix: 'DA', help: t('Utilisé pour évaluer vos demandes de crédit (mensualités ≤ 30 %).') });
  const err = el('div.error');
  const create = btn(t('Ouvrir mon compte'), { type: 'submit' });
  const form = el('form', { novalidate: true }, el('div.grid2', fFirst, fLast), fBirth, fPhone, fMail, fAddr, fSal,
    el('p.caption', { text: t('Votre conseiller vous remettra un mot de passe provisoire après validation de votre demande.') }), err, create);
  form.addEventListener('submit', async e => {
    e.preventDefault();
    let ok = true;
    const need = (fl, test, msg) => { const v = fl.input.value.trim(); const bad = !v ? t('Obligatoire.') : test && !test(v) ? t(msg) : ''; fl.say(bad, bad ? 'err' : ''); if (bad) ok = false; };
    need(fFirst); need(fLast); need(fBirth);
    need(fPhone, v => digits(v).length >= 9 && digits(v).length <= 13, 'Numéro invalide.');
    need(fMail, v => /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v), 'Adresse e-mail invalide.');
    const sal = fSal.input.value.trim() === '' ? 0 : amount(fSal.input.value);
    if (isNaN(sal)) { fSal.say(t('Montant invalide.'), 'err'); ok = false; }
    if (!ok) { err.textContent = t('Veuillez corriger les champs signalés.'); return; }
    err.textContent = ''; create.busy(true);
    try {
      const n = await api('openAccount', { firstName: fFirst.input.value.trim(), lastName: fLast.input.value.trim(), birthDate: fBirth.input.value,
        phone: fPhone.input.value.trim(), email: fMail.input.value.trim(), address: fAddr.input.value.trim(), monthlySalary: sal });
      localStorage.setItem('account', n);
      const sh = sheet(el('div', el('span.badge.big.orange', I('calendar', 28)),
        el('h2', { text: f('Demande envoyée, {0} !', fFirst.input.value.trim()) }),
        el('p.msg', { text: t("Un conseiller va examiner votre demande. Une fois validée, il vous remettra un mot de passe provisoire que vous changerez à votre première connexion. Notez votre numéro de compte, il vous servira d'identifiant.") }),
        el('div.big-number.num', { text: acct(n) }), btn(t('Terminé'), { onclick: () => { sh.close(); go('login'); } })), { sticky: true });
    } catch (x) { create.busy(false); err.textContent = x.message; }
  });
  return el('div.screen.plain', header(t('Ouvrir un compte'), t('Quelques informations suffisent. Un numéro de compte unique à 14 chiffres vous sera attribué immédiatement.'), null, 'login'),
    el('div.card', form));
}

/** Première connexion : le mot de passe provisoire doit être remplacé. */
function pageFirstPassword() {
  const old = input({ type: 'password', autocomplete: 'current-password' });
  const nw = input({ type: 'password', autocomplete: 'new-password' });
  const again = input({ type: 'password', autocomplete: 'new-password' });
  const err = el('div.error');
  const ok = btn(t('Enregistrer'), { type: 'submit' });
  const form = el('form', { novalidate: true }, field(t('Mot de passe provisoire'), old), field(t('Nouveau mot de passe'), nw, { help: t('Au moins 8 caractères, avec des lettres et des chiffres.') }),
    field(t('Confirmer le mot de passe'), again), err, ok);
  form.addEventListener('submit', async e => {
    e.preventDefault();
    if (nw.value !== again.value) { err.textContent = t('Les deux mots de passe ne correspondent pas.'); return; }
    ok.busy(true);
    try { await api('changePassword', old.value, nw.value); await refreshAccount(); toast(t('Mot de passe modifié')); go('home', true); }
    catch (x) { ok.busy(false); err.textContent = x.message; }
  });
  return el('div.screen.plain', el('div.brand', el('span.badge.big', I('key', 28)), el('h1', { text: t('Choisissez votre mot de passe') }),
    el('p', { text: t('Votre mot de passe provisoire doit être remplacé avant de continuer.') })), el('div.card', form),
    el('div.center', { style: 'margin-top:14px' }, el('button.link', { type: 'button', text: t('Déconnexion'), onclick: logout })));
}

async function enter() {
  S.acc = await api('getAccount');
  try { S.rates = await api('getExchangeRates'); } catch (e) { /* facultatif */ }
  clearInterval(S.pollTimer);
  S.pollTimer = setInterval(poll, 6000);
  poll();
  const r = (location.hash.replace(/^#\/?/, '') || 'home').split('/')[0];
  go(['login', 'register', ''].includes(r) ? 'home' : r, true);
  if (!S.acc.guideSeen) setTimeout(() => S.acc && startGuide(), 700);
}

async function logout() {
  try { await api('logout'); } catch (e) { /* déjà déconnecté */ }
  reset();
  go('login', true);
}

/** Rafraîchissement régulier (le bureau reçoit des rappels RMI ; le navigateur, lui, interroge). */
async function poll() {
  if (!S.acc || document.hidden) return;
  try {
    const before = S.acc;
    const a = await api('getAccount');
    if (!S.acc) return;
    S.acc = a;
    const moved = a.balance !== before.balance || a.balanceEur !== before.balanceEur || a.balanceUsd !== before.balanceUsd || a.status !== before.status;
    const n = await api('unreadMessages');
    if (n !== S.unread) {
      if (n > S.unread && S.route !== 'messages' && S.polled) toast(t('Nouveau message de votre conseiller'));
      S.unread = n;
      const more = document.querySelector('.tabbar [data-route="more"]');
      if (more) { more.querySelector('.count')?.remove(); if (n) more.append(el('span.count', { text: n })); }
    }
    S.polled = true;
    if (S.route === 'messages') loadThread();
    if (moved && !SHEETS.length && ['home', 'statement'].includes(S.route)) render();
  } catch (e) { /* hors ligne : on réessaiera */ }
}
document.addEventListener('visibilitychange', () => { if (!document.hidden) poll(); });

// ==================================================================== accueil

function txRow(tx) {
  const [label, icon, tint] = TX[tx.type] || [tx.type, 'list', ''];
  const cur = tx.currency || 'DZD';
  const who = tx.counterpartyName ? ' · ' + tx.counterpartyName : '';
  return el('div.row', badge(icon, tint, 20),
    el('div.grow', el('div.t', { text: t(tx.label || label) }), el('div.s', { text: t(label) + who + ' · ' + fmtTime(tx.date) })),
    el('div.amt.num' + (tx.amount >= 0 ? '.green' : ''), { text: signed(tx.amount, cur) }));
}

function sorted(list) { return (list || []).slice().sort((a, b) => (b.date || '').localeCompare(a.date || '') || b.id - a.id); }

function pageHome() {
  const a = S.acc;
  const h = new Date().getHours();
  const recent = el('div.card.flush', el('div.empty', { text: t('Chargement…') }));
  api('getStatement').then(list => {
    const l = sorted(list).slice(0, 6);
    recent.replaceChildren(...(l.length ? l.map(txRow) : [el('div.empty', { text: t('Aucune opération pour le moment.') })]));
  }).catch(e => recent.replaceChildren(el('div.empty', { text: e.message })));
  const q = (icon, label, to) => el('button', { type: 'button', onclick: () => go(to) }, el('span.badge', I(icon, 24)), el('span', { text: t(label) }));
  return el('div.screen',
    header(f(h >= 18 || h < 5 ? 'Bonsoir, {0}' : 'Bonjour, {0}', a.firstName), t("Voici l'état de votre compte.")),
    a.status === 'FROZEN' ? el('div.alert', I('lock', 20), el('span', { text: t('Votre compte est bloqué par la banque.') + (a.statusReason ? ' ' + t(a.statusReason) : '') })) : null,
    el('div.balance',
      el('div.lbl', { text: t('Solde disponible') }),
      el('div.amount.num', num(a.balance), el('small', { text: 'DA' })),
      el('div.acct.num', { text: acct(a.accountNumber) }),
      el('div.holder', { text: a.firstName + ' ' + a.lastName })),
    el('div.fx',
      el('div.card', el('div.caption', { text: t('Compte en euros') }), el('div.v.num', { text: money(a.balanceEur, 'EUR') })),
      el('div.card', el('div.caption', { text: t('Compte en dollars') }), el('div.v.num', { text: money(a.balanceUsd, 'USD') }))),
    el('div.quick', q('transfer', 'Virement', 'pay/transfer'), q('in', 'Versement', 'pay/deposit'), q('out', 'Retrait', 'pay/withdraw'), q('currency', 'Change', 'pay/exchange')),
    el('div.section-row', el('div.section', { text: t('Dernières opérations') }), el('button.link', { type: 'button', text: t('Tout voir'), onclick: () => go('statement') })),
    recent);
}

// ==================================================================== relevé

function pageStatement() {
  const curs = ['DZD', 'EUR', 'USD'];
  let cur = 0, all = [];
  const list = el('div.card.flush', el('div.empty', { text: t('Chargement…') }));
  const draw = () => {
    const l = sorted(all).filter(x => (x.currency || 'DZD') === curs[cur]);
    if (!l.length) { list.replaceChildren(el('div.empty', badge('list', 'gray'), el('div', { text: t('Aucune opération pour le moment.') }))); return; }
    const out = []; let day = '';
    for (const x of l) { const d = fmtDate(x.date); if (d !== day) { day = d; out.push(el('div.day', { text: fmtDay(x.date) })); } out.push(txRow(x)); }
    list.replaceChildren(...out);
  };
  api('getStatement').then(l => { all = l || []; draw(); }).catch(e => list.replaceChildren(el('div.empty', { text: e.message })));
  const dl = el('button.icon-btn', { type: 'button', 'aria-label': t('Télécharger le relevé PDF'), onclick: () => pdfSheet(curs[cur]) }, I('download', 22));
  return el('div.screen', header(t('Relevé de compte'), t("L'historique de toutes vos opérations."), dl, 'more'),
    segmented(['DZD', 'EUR', 'USD'], 0, i => { cur = i; draw(); }), list);
}

/** Relevé PDF : construit par la passerelle avec le même générateur que l'application de bureau. */
function pdfSheet(cur) {
  let period = 1, currency = ['DZD', 'EUR', 'USD'].indexOf(cur);
  const go1 = btn(t('Télécharger'), { icon: 'download' });
  go1.addEventListener('click', async () => {
    go1.busy(true);
    try {
      const r = await fetch('/api/statementPdf', { method: 'POST', credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', 'X-UstoPay': '1' },
        body: JSON.stringify([['DZD', 'EUR', 'USD'][currency], period, S.lang]) });
      if (!r.ok) {
        let j = null; try { j = await r.json(); } catch (e) { /* vide */ }
        if (r.status === 401) { sh.close(); expired(j && j.error); return; }
        throw new Error(t((j && j.error) || 'Le serveur bancaire est injoignable. Réessayez dans un instant.'));
      }
      const name = (/filename="([^"]+)"/.exec(r.headers.get('Content-Disposition') || '') || [])[1] || 'releve.pdf';
      const url = URL.createObjectURL(await r.blob());
      const a = el('a', { href: url, download: name });
      document.body.append(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
      sh.close();
      toast(t('Relevé PDF prêt'));
    } catch (e) { go1.busy(false); toast(e.message, 'err'); }
  });
  const sh = sheet(el('div',
    el('span.badge.big', I('download', 28)), el('h2', { text: t('Relevé PDF') }),
    el('p.msg', { text: t('Un relevé officiel avec le détail des opérations, à enregistrer ou à partager.') }),
    el('div.caption', { text: t('Période'), style: 'margin:14px 0 8px' }),
    segmented([t('Ce mois'), t('Mois dernier'), t('Tout')], 0, i => { period = [1, 2, 0][i]; }),
    el('div.caption', { text: t('Devise'), style: 'margin-bottom:8px' }),
    segmented(['DZD', 'EUR', 'USD'], currency, i => { currency = i; }),
    S.lang === 'ar' ? el('p.caption', { text: t('Le relevé PDF est rédigé en français.'), style: 'margin:0 0 12px' }) : null,
    el('div.btns', go1, btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() }))));
}

// ==================================================================== bénéficiaires et virements permanents

function pageBeneficiaries() {
  const list = el('div.card.flush', el('div.empty', { text: t('Chargement…') }));
  const orders = el('div.card.flush', el('div.empty', { text: t('Chargement…') }));
  let bens = [];
  const loadBens = () => api('getBeneficiaries').then(l => {
    bens = l || [];
    if (!bens.length) { list.replaceChildren(el('div.empty', badge('star', 'gray'), el('div', { text: t('Aucun bénéficiaire enregistré.') }))); return; }
    list.replaceChildren(...bens.map(b => el('div.row',
      el('span.avatar-sm', { text: (b.nickname || b.holderName || '?').trim().charAt(0).toUpperCase() }),
      el('div.grow', el('div.t', { text: b.nickname || b.holderName }), el('div.s.num', { text: (b.nickname ? b.holderName + ' · ' : '') + acct(b.accountNumber) })),
      el('button.icon-btn', { type: 'button', 'aria-label': t('Virement'), onclick: () => { S.prefill = b.accountNumber; go('pay/transfer'); } }, I('transfer', 20)),
      el('button.icon-btn.danger', { type: 'button', 'aria-label': t('Supprimer'), onclick: async () => {
        const ok = await confirmSheet({ icon: 'trash', tint: 'red', title: t('Supprimer ce bénéficiaire ?'),
          message: f('{0} ne sera plus proposé dans vos virements.', b.nickname || b.holderName), label: 'Supprimer', danger: true });
        if (!ok) return;
        try { await api('removeBeneficiary', b.id); toast(t('Bénéficiaire supprimé')); loadBens(); } catch (e) { toast(e.message, 'err'); }
      } }, I('trash', 20)))));
  }).catch(e => list.replaceChildren(el('div.empty', { text: e.message })));

  const loadOrders = () => api('getStandingOrders').then(l => {
    const act = (l || []).filter(o => o.active);
    if (!act.length) { orders.replaceChildren(el('div.empty', badge('repeat', 'gray'), el('div', { text: t('Aucun virement permanent.') }))); return; }
    orders.replaceChildren(...act.map(o => el('div.row',
      badge('repeat', 'indigo', 20),
      el('div.grow',
        el('div.t', { text: o.toName || acct(o.toAccount) }),
        el('div.s.wrap', { text: f('{0} chaque mois · prochain le {1}', money(o.amount), fmtDate(o.nextDate)) }),
        el('div.s.wrap', { text: (o.occurrences ? f('{0} sur {1} effectués', o.executed, o.occurrences) : t('Sans limite')) + (o.label ? ' · ' + o.label : '') })),
      el('button.icon-btn.danger', { type: 'button', 'aria-label': t('Annuler'), onclick: async () => {
        const ok = await confirmSheet({ icon: 'repeat', tint: 'red', title: t('Annuler ce virement permanent ?'),
          message: f('Plus aucun virement ne partira vers {0}.', o.toName || acct(o.toAccount)), label: 'Annuler le virement', danger: true });
        if (!ok) return;
        try { await api('cancelStandingOrder', o.id); toast(t('Virement permanent annulé')); loadOrders(); } catch (e) { toast(e.message, 'err'); }
      } }, I('close', 20)))));
  }).catch(e => orders.replaceChildren(el('div.empty', { text: e.message })));

  loadBens(); loadOrders();
  const add = el('button.icon-btn', { type: 'button', 'aria-label': t('Ajouter un bénéficiaire'), onclick: () => addBeneficiarySheet(loadBens) }, I('plus', 22));
  return el('div.screen', header(t('Bénéficiaires'), t('Vos destinataires habituels et vos virements automatiques.'), add, 'more'),
    list,
    el('div.section-row', el('div.section', { text: t('Virements permanents') }),
      el('button.link', { type: 'button', text: t('Programmer'), onclick: () => standingOrderSheet(bens, loadOrders) })),
    orders,
    el('p.caption', { text: t('Un virement permanent part automatiquement chaque mois, à la même date. Vous pouvez l’annuler à tout moment.'), style: 'margin:10px 4px 0' }));
}

/** Champ « numéro de compte » qui vérifie le titulaire auprès du serveur dès 14 chiffres. */
function accountLookup(label) {
  const inp = input({ inputmode: 'numeric', placeholder: '0000 0000 0000 00', maxlength: 17 });
  const fl = field(label, inp);
  let seq = 0;
  fl.holder = null;
  fl.check = async () => {
    const n = digits(inp.value);
    fl.holder = null;
    if (n.length < 14) { fl.say(''); return; }
    const my = ++seq;
    fl.say(t('Vérification…'));
    try { const h = await api('lookupHolder', n); if (my === seq) { fl.holder = h; fl.say(f('Titulaire : {0}', h), 'ok'); } }
    catch (e) { if (my === seq) fl.say(e.message, 'err'); }
  };
  inp.addEventListener('input', () => { inp.value = acct(digits(inp.value).slice(0, 14)); fl.check(); });
  fl.set = n => { inp.value = acct(n); fl.check(); };
  fl.number = () => digits(inp.value);
  return fl;
}

function addBeneficiarySheet(done) {
  const fAcc = accountLookup(t('Numéro de compte'));
  const nick = input({ placeholder: t('Ex. : Loyer, Maman, Sara'), maxlength: 40 });
  const save = btn(t('Enregistrer le bénéficiaire'), { icon: 'star' });
  save.addEventListener('click', async () => {
    const n = fAcc.number();
    if (n.length !== 14) { fAcc.say(t('Le numéro doit comporter 14 chiffres.'), 'err'); fAcc.input.focus(); return; }
    if (!fAcc.holder) { await fAcc.check(); if (!fAcc.holder) return; }
    save.busy(true);
    try {
      const b = await api('addBeneficiary', n, nick.value.trim());
      sh.close(); toast(f('{0} ajouté à vos bénéficiaires', b.nickname || b.holderName)); done();
    } catch (e) { save.busy(false); fAcc.say(e.message, 'err'); }
  });
  const sh = sheet(el('div', el('h2', { text: t('Nouveau bénéficiaire') }), fAcc, field(t('Nom du bénéficiaire (facultatif)'), nick),
    el('div.btns', save, btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() }))));
  setTimeout(() => fAcc.input.focus(), 350);
}

function standingOrderSheet(bens, done) {
  const fAcc = accountLookup(t('Compte bénéficiaire'));
  const chips = el('div.chips', bens.map(b => el('button', { type: 'button', text: b.nickname || b.holderName, onclick: () => { fAcc.set(b.accountNumber); amt.focus(); } })));
  const amt = moneyInput();
  const fAmt = field(t('Montant mensuel'), amt, { suffix: 'DA' });
  const lbl = input({ placeholder: t('Ex. : loyer'), maxlength: 80 });
  let start = 0, count = 0;
  const COUNTS = [0, 3, 6, 12];
  const prog = btn(t('Programmer le virement'), { icon: 'repeat' });
  prog.addEventListener('click', async () => {
    const n = fAcc.number(), v = amount(amt.value);
    if (n.length !== 14) { fAcc.say(t('Le numéro doit comporter 14 chiffres.'), 'err'); fAcc.input.focus(); return; }
    if (!fAcc.holder) { await fAcc.check(); if (!fAcc.holder) return; }
    if (!(v > 0)) { fAmt.say(t('Montant invalide.'), 'err'); amt.focus(); return; }
    fAmt.say('');
    const now = new Date();
    const first = start === 0 ? now : new Date(now.getFullYear(), now.getMonth() + 1, 1);
    const iso = first.getFullYear() + '-' + pad(first.getMonth() + 1) + '-' + pad(first.getDate());
    const k = COUNTS[count];
    try {
      const o = await confirmPw({ icon: 'repeat', title: t('Programmer un virement permanent'),
        message: f('{0} chaque mois vers {1} ({2}).', money(v), fAcc.holder, acct(n)) + ' '
          + f('Première exécution : {0}', fmtDate(iso)) + (start === 0 ? ' ' + t('(immédiatement)') : '') + '. '
          + (k ? f('{0} virements au total.', k) : t('Sans limite de durée, annulable à tout moment.')),
        label: 'Programmer', call: pw => api('createStandingOrder', pw, n, v, lbl.value.trim(), iso, k) });
      if (!o) return;
      sh.close();
      await refreshAccount();
      toast(f('Virement permanent programmé · {0}', o.lastResult || f('prochain le {0}', fmtDate(o.nextDate))));
      done();
    } catch (e) { toast(e.message, 'err'); }
  });
  const sh = sheet(el('div', el('h2', { text: t('Virement permanent') }), chips, fAcc, fAmt, field(t('Motif'), lbl),
    el('div.caption', { text: t('Première exécution'), style: 'margin:2px 0 8px' }),
    segmented([t("Aujourd'hui"), t('Le 1er du mois prochain')], 0, i => { start = i; }),
    el('div.caption', { text: t('Durée'), style: 'margin-bottom:8px' }),
    segmented([t('Sans limite'), t('3 mois'), t('6 mois'), t('12 mois')], 0, i => { count = i; }),
    el('div.btns', prog, btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() }))), { tall: true });
}

// ==================================================================== connexion avec Face ID (clés d'accès)
//
// Le téléphone crée une paire de clés protégée par Face ID ; seule la clé publique part au serveur.
// Pour se connecter, il signe un défi aléatoire du serveur après Face ID. Le visage ne quitte jamais le téléphone.
// Une clé est liée à l'adresse du site : elle ne fonctionne que sur l'adresse où elle a été créée (adresse fixe).

const b64u = buf => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const unb64u = s => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4)), c => c.charCodeAt(0));
const apple = () => /iPhone|iPad|Macintosh/.test(navigator.userAgent);
const BIO = () => (apple() ? 'Face ID' : t('Empreinte digitale'));
const device = () => (/iPhone/.test(navigator.userAgent) ? 'iPhone' : /iPad/.test(navigator.userAgent) ? 'iPad'
  : /Android/.test(navigator.userAgent) ? 'Android' : /Macintosh/.test(navigator.userAgent) ? 'Mac' : t('Navigateur'));

/** Clé d'accès enregistrée sur CE téléphone, pour CETTE adresse : { account, id, host }. */
function localPasskey(account) {
  try {
    const k = JSON.parse(localStorage.getItem('passkey') || 'null');
    return k && k.host === location.hostname && (!account || k.account === account) ? k : null;
  } catch (e) { return null; }
}

async function passkeySupported() {
  try {
    return !!(window.PublicKeyCredential && window.isSecureContext
      && await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable());
  } catch (e) { return false; }
}

/** Bouton « Se connecter avec Face ID » de l'écran de connexion (si ce téléphone a une clé pour ce compte). */
function passkeyButton(account, err, shake) {
  const key = localPasskey(account);
  if (!key || !window.PublicKeyCredential) return null;
  let challenge = null, at = 0;
  const refresh = () => api('passkeyLoginChallenge', account).then(c => { challenge = c; at = Date.now(); }).catch(() => {});
  refresh();
  const timer = setInterval(() => { if (!b.isConnected) clearInterval(timer); else refresh(); }, 90000);
  const b = el('button.btn.bio', { type: 'button' }, I('faceid', 24), el('span', { text: f('Se connecter avec {0}', BIO()) }));
  b.addEventListener('click', async () => {
    err.textContent = '';
    if (!challenge || Date.now() - at > 100000) { await refresh(); }
    const c = challenge; challenge = null;
    if (!c) { err.textContent = t('Le serveur bancaire est injoignable. Réessayez dans un instant.'); return; }
    let cred;
    try {
      // l'appel doit partir directement du toucher (Safari) : aucune attente réseau avant
      cred = await navigator.credentials.get({ publicKey: {
        challenge: unb64u(c), rpId: location.hostname, userVerification: 'required', timeout: 60000,
        allowCredentials: [{ type: 'public-key', id: unb64u(key.id), transports: ['internal', 'hybrid'] }] } });
    } catch (e) {
      refresh();
      err.textContent = e.name === 'NotAllowedError' ? f('{0} annulé.', BIO()) : e.message;
      return;
    }
    b.busy(true);
    try {
      const r = cred.response;
      await api('loginWithPasskey', account, b64u(cred.rawId), b64u(r.clientDataJSON), b64u(r.authenticatorData), b64u(r.signature), null);
      await enter();
    } catch (x) {
      b.busy(false); refresh();
      err.textContent = x.message; shake();
      if (/plus activé|no longer|لم يعد/.test(x.message)) { localStorage.removeItem('passkey'); b.remove(); document.querySelector('.or')?.remove(); }
    }
  });
  b.busy = on => { b.disabled = on; b.classList.toggle('loading', on); };
  return b;
}

/** Après une connexion par mot de passe : proposer Face ID une fois (si le téléphone le permet). */
async function offerPasskey() {
  if (!S.acc || localPasskey(S.acc.accountNumber) || localStorage.getItem('passkeyAsked') === S.acc.accountNumber) return;
  if (!S.acc.guideSeen || !(await passkeySupported())) return;
  localStorage.setItem('passkeyAsked', S.acc.accountNumber);
  setTimeout(async () => {
    if (SHEETS.length || document.querySelector('.guide')) return;
    const yes = await confirmSheet({ icon: 'faceid', title: f('Activer {0} ?', BIO()),
      message: f('La prochaine fois, connectez-vous en un regard avec {0}, sans taper votre mot de passe.', BIO()), label: 'Activer' });
    if (yes) setupPasskey();
  }, 900);
}

/**
 * Activation en deux temps : 1) mot de passe → le serveur renvoie un défi ; 2) un toucher lance Face ID
 * (Safari exige que la création de la clé parte directement d'un toucher).
 */
async function setupPasskey(done) {
  let challenge;
  try {
    challenge = await confirmPw({ icon: 'faceid', title: f('Activer {0}', BIO()),
      message: t('Confirmez avec votre mot de passe pour autoriser ce téléphone.'), label: 'Continuer',
      call: pw => api('passkeyRegistrationChallenge', pw) });
  } catch (e) { toast(e.message, 'err'); }
  if (!challenge) { done && done(false); return; }
  let ok = false;
  const go1 = btn(f('Activer {0}', BIO()), { icon: 'faceid' });
  go1.addEventListener('click', async () => {
    const a = S.acc;
    let cred;
    try {
      cred = await navigator.credentials.create({ publicKey: {
        rp: { name: 'UstoPay', id: location.hostname },
        user: { id: new TextEncoder().encode(a.accountNumber), name: acct(a.accountNumber), displayName: a.firstName + ' ' + a.lastName },
        challenge: unb64u(challenge),
        pubKeyCredParams: [{ type: 'public-key', alg: -7 }],
        authenticatorSelection: { authenticatorAttachment: 'platform', userVerification: 'required', residentKey: 'preferred' },
        attestation: 'none', timeout: 60000 } });
    } catch (e) {
      toast(e.name === 'NotAllowedError' ? f('{0} annulé.', BIO()) : e.message, 'err');
      return;
    }
    go1.busy(true);
    try {
      await api('registerPasskey', b64u(cred.response.clientDataJSON), b64u(cred.response.attestationObject), null, device());
      localStorage.setItem('passkey', JSON.stringify({ account: a.accountNumber, id: b64u(cred.rawId), host: location.hostname }));
      await refreshAccount();
      ok = true; sh.close();
      successSheet('faceid', f('{0} activé', BIO()), [f('À la prochaine connexion, touchez « Se connecter avec {0} ».', BIO())]);
    } catch (e) { go1.busy(false); toast(e.message, 'err'); }
  });
  const sh = sheet(el('div.center', el('span.badge.big', { style: 'margin:8px auto 0' }, I('faceid', 30)),
    el('h2', { text: t('Presque terminé') }),
    el('p.msg', { text: f('Touchez le bouton, puis regardez votre téléphone : {0} crée une clé qui reste dans ce téléphone.', BIO()) }),
    el('div.btns', go1, btn(t('Annuler'), { kind: 'plain', onclick: () => sh.close() }))), { onclose: () => done && done(ok) });
}

/** Carte du profil : interrupteur Face ID pour ce téléphone. */
function passkeyCard() {
  const card = el('div.card', { style: 'margin-top:12px' });
  passkeySupported().then(ok => {
    if (!ok) {
      if (!window.isSecureContext || location.hostname.match(/^\d/)) card.replaceChildren(el('div.row', { style: 'padding:4px 0' }, badge('faceid', 'gray', 20),
        el('div.grow', el('div.t', { text: BIO() }), el('div.s.wrap', { text: t("Disponible sur l'adresse fixe du serveur (https://…ts.net).") }))));
      else card.remove();
      return;
    }
    const on = !!localPasskey(S.acc.accountNumber);
    const sw = switchEl(on, async v => {
      if (v) {
        sw.input.checked = false;
        setupPasskey(done => { sw.input.checked = !!done; });
      } else {
        const yes = await confirmSheet({ icon: 'faceid', tint: 'red', title: f('Désactiver {0} ?', BIO()),
          message: t('Vous vous connecterez avec votre mot de passe, sur tous vos appareils.'), label: 'Désactiver', danger: true });
        if (!yes) { sw.input.checked = true; return; }
        try { await api('removePasskeys'); localStorage.removeItem('passkey'); await refreshAccount(); toast(f('{0} désactivé', BIO())); }
        catch (e) { sw.input.checked = true; toast(e.message, 'err'); }
      }
    });
    card.replaceChildren(el('div.row', { style: 'padding:4px 0' }, badge('faceid', '', 20),
      el('div.grow', el('div.t', { text: f('Connexion avec {0}', BIO()) }),
        el('div.s.wrap', { text: on ? t('Activée sur ce téléphone') : t('Connectez-vous sans mot de passe') })), sw));
  });
  return card;
}

// ==================================================================== guide de première connexion

/**
 * Visite guidée : une carte flottante par étape ; la barre d'onglets reste visible au-dessus du voile
 * et sa pastille glisse vers l'onglet présenté. À la fin, le serveur retient que le guide a été vu.
 */
function startGuide() {
  if (document.querySelector('.guide')) return;
  closeAllSheets();
  const steps = [
    { icon: 'sparkle', title: t('Bienvenue sur UstoPay'), text: f('Bonjour {0} ! Voici votre banque en quelques secondes.', S.acc.firstName) },
    { icon: 'home', tab: 'home', title: t('Accueil'), text: t('Votre solde en dinars, euros et dollars, les raccourcis et vos dernières opérations.') },
    { icon: 'card', tab: 'cards', title: t('Cartes'), text: t('Vos cartes bancaires : touchez une carte pour la retourner, voir ses numéros, la bloquer ou régler ses plafonds.') },
    { icon: 'transfer', tab: 'pay', title: t('Payer'), text: t('Virements, versements, retraits et change de devises. Chaque opération est confirmée par votre mot de passe.') },
    { icon: 'grid', tab: 'more', title: t('Plus'), text: t('Relevé PDF, bénéficiaires, virements permanents, messagerie avec votre conseiller, crédit et profil.') },
    { icon: 'mizan', fab: true, title: 'Mizan', text: t('Votre assistant : touchez le bouton rond pour lui poser une question ou lui demander une opération.') },
    { icon: 'shield', title: t('Votre sécurité'), text: t('Ne communiquez jamais votre mot de passe. UstoPay ne vous le demandera jamais par message ou par téléphone.') },
  ];
  let i = 0;
  const home = PARENT[S.route] || S.route;
  const veil = el('div.guide-veil');
  const icon = el('span.badge.big'), title = el('h2'), text = el('p.msg'), dots = el('div.dots', steps.map(() => el('span')));
  const next = btn(t('Suivant'), { icon: null });
  const skip = el('button.link', { type: 'button', text: t('Passer') });
  const card = el('div.guide', { role: 'dialog', 'aria-modal': 'true' }, icon, title, text, dots, el('div.guide-actions', skip, next));
  const show = () => {
    const st = steps[i];
    icon.replaceChildren(I(st.icon, 28));
    title.textContent = st.title; text.textContent = st.text;
    [...dots.children].forEach((d, k) => d.classList.toggle('on', k === i));
    next.querySelector('span').textContent = i === steps.length - 1 ? t("C'est parti") : t('Suivant');
    skip.classList.toggle('hidden', i === steps.length - 1);
    card.classList.remove('swap'); void card.offsetWidth; card.classList.add('swap');
    BAR.el?.classList.toggle('spot', !!st.tab);
    document.querySelector('.fab')?.classList.toggle('spot', !!st.fab);
    if (st.tab && BAR.el) movePill(st.tab, true);
    BAR.el?.querySelectorAll('button').forEach(b => b.classList.toggle('hover', b.dataset.route === st.tab));
  };
  const end = () => {
    veil.classList.remove('in'); card.classList.remove('in');
    BAR.el?.classList.remove('spot'); document.querySelector('.fab')?.classList.remove('spot');
    BAR.el?.querySelectorAll('.hover').forEach(b => b.classList.remove('hover'));
    if (BAR.el && BAR.active !== home) movePill(home, true);
    setTimeout(() => { veil.remove(); card.remove(); }, 300);
    if (S.acc && !S.acc.guideSeen) { S.acc.guideSeen = true; api('markGuideSeen').catch(() => {}); } // [RMI] retenu sur tous les appareils
  };
  next.addEventListener('click', () => { if (++i >= steps.length) end(); else show(); });
  skip.addEventListener('click', end);
  document.body.append(veil, card);
  show();
  requestAnimationFrame(() => requestAnimationFrame(() => { veil.classList.add('in'); card.classList.add('in'); }));
}

// ==================================================================== cartes

function cardFace(c) {
  const tier = TIERS[c.tier] || TIERS.CLASSIC;
  const holder = (c.clientName || (S.acc.firstName + ' ' + S.acc.lastName)).toUpperCase();
  const expiry = c.expiry ? c.expiry.slice(5, 7) + '/' + c.expiry.slice(2, 4) : '--/--';
  const root = el('div.bank-card', { role: 'button', 'aria-label': t('Carte') + ' ' + tier.label });
  for (const [k, v] of [['--c1', tier.c[0]], ['--c2', tier.c[1]], ['--c3', tier.c[2]], ['--ink', tier.ink], ['--acc', tier.acc]]) root.style.setProperty(k, v);
  const front = el('div.face.front',
    el('div.top', el('span.logo', { text: 'UstoPay' }), el('span.tier', { text: tier.label })),
    el('div.top', el('span.chip' + (tier.silver ? '.silver' : '')), el('span', { style: 'opacity:.8;margin-top:7%' }, I('contactless', 22))),
    el('div.masked', { text: c.maskedNumber || '•••• •••• •••• ••••' }),
    el('div.bottom', el('span', { text: holder }), el('span', el('small', { text: 'VALID THRU' }), expiry)));
  if (c.status !== 'ACTIVE') {
    front.append(el('div.state', el('span', I(c.status === 'BLOCKED' ? 'lock' : 'calendar', 18), t(CARD_STATUS[c.status] || c.status))));
  }
  const back = el('div.face.back');
  root.append(el('div.inner', front, back));
  root.fillBack = d => back.replaceChildren(el('div.stripe'), el('div.back-body',
    el('div', el('small', { text: 'CARD NUMBER' }), el('div.full', { text: d.number })),
    el('div.back-row', el('div', el('small', { text: 'VALID THRU' }), el('b', { text: d.validThru })),
      el('div', el('small', { text: 'CVV' }), el('span.cvv', { text: d.cvv }))),
    el('div', { style: 'margin-top:auto;font-weight:700;letter-spacing:.08em;font-size:12px' }, (d.holder || holder).toUpperCase())));
  root.clearBack = () => back.replaceChildren();
  return root;
}

function pageCards() {
  const body = el('div', el('div.card', el('div.empty', { text: t('Chargement…') })));
  const add = el('button.icon-btn', { type: 'button', 'aria-label': t('Demander une carte'), onclick: requestCardSheet }, I('plus', 22));
  const load = async () => {
    let cards;
    try { cards = await api('getMyCards'); } catch (e) { body.replaceChildren(el('div.card.empty', { text: e.message })); return; }
    const shown = cards.filter(c => ['ACTIVE', 'BLOCKED', 'PENDING'].includes(c.status));
    if (!shown.length) {
      body.replaceChildren(el('div.card.empty', badge('card', '', 26), el('div.strong', { text: t("Vous n'avez pas encore de carte.") }),
        el('p.caption', { text: t('Demandez une carte bancaire : votre conseiller valide la demande.') }),
        btn(t('Demander une carte'), { icon: 'plus', onclick: requestCardSheet })));
      return;
    }
    let index = Math.min(S.cardIndex || 0, shown.length - 1);
    const faces = shown.map(cardFace);
    const slides = faces.map((fc, i) => el('div.slide', fc));
    const car = el('div.carousel', slides);
    const dots = el('div.dots', shown.length > 1 ? shown.map((_, i) => el('i', { class: i === index ? 'on' : null })) : null);
    const panel = el('div');
    const select = i => {
      index = i; S.cardIndex = i;
      [...dots.children].forEach((d, j) => d.classList.toggle('on', j === i));
      panel.replaceChildren(cardPanel(shown[i], faces[i], load));
    };
    faces.forEach((fc, i) => fc.addEventListener('click', () => {
      if (i !== index) { slides[i].scrollIntoView({ behavior: 'smooth', inline: 'center', block: 'nearest' }); return; }
      if (shown[i].status !== 'PENDING') toggleDetails(shown[i], fc, () => select(index));
    }));
    let raf = 0;
    car.addEventListener('scroll', () => {
      cancelAnimationFrame(raf);
      raf = requestAnimationFrame(() => {
        const w = slides[0].getBoundingClientRect().width + 14;
        const i = Math.max(0, Math.min(shown.length - 1, Math.round(Math.abs(car.scrollLeft) / w)));
        if (i !== index) select(i);
      });
    }, { passive: true });
    body.replaceChildren(car, dots, panel);
    // les détails déjà révélés (encore valables) restent affichés
    faces.forEach((fc, i) => { const d = S.details[shown[i].id]; if (d) { fc.fillBack(d); fc.classList.add('flipped'); } });
    select(index);
    if (index > 0) requestAnimationFrame(() => slides[index].scrollIntoView({ inline: 'center', block: 'nearest' }));
  };
  load();
  return el('div.screen', header(t('Mes cartes'), t('Touchez une carte pour voir son numéro.'), add), body);
}

function hideDetails(c, face) {
  const d = S.details[c.id];
  if (d) clearTimeout(d.timer);
  delete S.details[c.id];
  face.classList.remove('flipped');
  setTimeout(() => { if (!S.details[c.id]) face.clearBack(); }, 700);   // le numéro ne reste pas dans la page
}

async function toggleDetails(c, face, after) {
  if (S.details[c.id]) { hideDetails(c, face); after(); return; }
  try {
    const d = await confirmPw({ icon: 'eye', title: t('Afficher les détails de la carte'),
      message: t('Le numéro complet, la date de validité et le CVV de votre carte. Ils seront masqués automatiquement après une minute.'),
      label: 'Afficher', call: pw => api('revealCard', pw, c.id) });
    if (!d) return;
    S.details[c.id] = d;
    d.timer = setTimeout(() => { if (document.body.contains(face)) { hideDetails(c, face); after(); } else delete S.details[c.id]; }, 60000);
    face.fillBack(d);
    requestAnimationFrame(() => face.classList.add('flipped'));
    after();
  } catch (e) { toast(e.message, 'err'); }
}

function cardPanel(c, face, reload) {
  const tier = TIERS[c.tier] || TIERS.CLASSIC;
  if (c.status === 'PENDING') {
    return el('div.card', el('div.head', badge('calendar', 'orange'), el('div.grow',
      el('div.strong', { text: f('Carte {0} demandée', tier.label) }),
      el('div.caption', { text: f('Demande du {0} : votre conseiller doit la valider.', fmtDate(c.requestedAt)) }))));
  }
  const shown = !!S.details[c.id];
  const act = (icon, label, onclick, opts = {}) => el('button', { type: 'button', onclick, disabled: opts.disabled, class: opts.danger ? 'danger' : null },
    el('span.badge', I(icon, 23)), el('span', { text: t(label) }));
  const blocked = c.status === 'BLOCKED';
  const actions = el('div.card-actions',
    act(shown ? 'eyeoff' : 'eye', shown ? 'Masquer' : 'Détails', () => toggleDetails(c, face, () => face.closest('.screen') && reloadPanel())),
    act(blocked ? 'unlock' : 'lock', blocked ? 'Débloquer' : 'Bloquer', async () => {
      if (c.blockedByBank) { toast(t('Cette carte a été bloquée par la banque : contactez votre conseiller.'), 'err'); return; }
      if (!blocked && !(await confirmSheet({ icon: 'lock', tint: 'orange', title: t('Bloquer la carte ?'),
        message: t('Les paiements et retraits seront refusés jusqu’à ce que vous la débloquiez. Vous pouvez la débloquer à tout moment.'), label: 'Bloquer' }))) return;
      try { await api('setCardBlocked', c.id, !blocked); toast(t(blocked ? 'Carte débloquée' : 'Carte bloquée')); reload(); } catch (e) { toast(e.message, 'err'); }
    }),
    act('sliders', 'Plafonds', () => limitsSheet(c, reload), { disabled: blocked }),
    act('alert', 'Opposition', async () => {
      if (!(await confirmSheet({ icon: 'alert', tint: 'red', title: t('Faire opposition ?'),
        message: t('En cas de perte ou de vol : la carte est annulée définitivement. Vous pourrez en demander une nouvelle.'), label: 'Faire opposition', danger: true }))) return;
      try { await api('reportCardLost', c.id); toast(t('Opposition enregistrée')); S.cardIndex = 0; reload(); } catch (e) { toast(e.message, 'err'); }
    }, { danger: true }));
  const copy = shown ? el('button.btn.secondary', { type: 'button', style: 'margin:4px 0 12px', onclick: async () => {
    try { await navigator.clipboard.writeText(S.details[c.id].number.replace(/\s/g, '')); toast(t('Numéro copié')); }
    catch (e) { toast(t('Copie impossible sur cet appareil.'), 'err'); }
  } }, I('copy', 20), el('span', { text: t('Copier le numéro') })) : null;
  const yes = v => t(v ? 'Activés' : 'Désactivés');
  const info = el('div.card.flush',
    el('div.row', el('div.grow', el('div.s', { text: t('Statut') }), el('div.t', { text: t(CARD_STATUS[c.status]) + (c.blockedByBank ? ' · ' + t('par la banque') : '') })),
      el('span.pill.' + (blocked ? 'red' : 'green'), { text: t(CARD_STATUS[c.status]) })),
    el('div.row', el('div.grow', el('div.s', { text: t('Plafond de paiement') }), el('div.t.num', { text: money(c.paymentLimit) + ' / ' + t('mois') }))),
    el('div.row', el('div.grow', el('div.s', { text: t('Plafond de retrait') }), el('div.t.num', { text: money(c.withdrawalLimit) + ' / ' + t('mois') }))),
    el('div.row', el('div.grow', el('div.s', { text: t('Paiements en ligne') }), el('div.t', { text: yes(c.onlinePayments) }))),
    el('div.row', el('div.grow', el('div.s', { text: t('Sans contact') }), el('div.t', { text: yes(c.contactless) }))),
    el('div.row', el('div.grow', el('div.s', { text: t('Cotisation annuelle') }), el('div.t.num', { text: money(tier.fee) }))));
  const root = el('div', actions, copy, info);
  function reloadPanel() { root.replaceWith(cardPanel(c, face, reload)); }
  return root;
}

function limitsSheet(c, reload) {
  const tier = TIERS[c.tier] || TIERS.CLASSIC;
  const pay = rangeField(t('Paiements par mois'), c.paymentLimit, tier.pay, 1000);
  const wd = rangeField(t('Retraits par mois'), c.withdrawalLimit, tier.wd, 1000);
  const online = switchEl(c.onlinePayments), contactless = switchEl(c.contactless);
  const save = btn(t('Enregistrer'));
  save.addEventListener('click', async () => {
    save.busy(true);
    try {
      await api('setCardSettings', c.id, pay.value, wd.value, online.input.checked, contactless.input.checked);
      sh.close(); toast(t('Plafonds enregistrés')); reload();
    } catch (e) { save.busy(false); toast(e.message, 'err'); }
  });
  const sh = sheet(el('div', el('div.head', badge('sliders'), el('div.grow', el('h2', { text: t('Plafonds et options') }),
    el('div.caption', { text: f('Carte {0} · maximum de la gamme', tier.label) }))),
    el('div', { style: 'height:12px' }), pay, wd,
    el('div.card.flush', { style: 'margin-bottom:16px' },
      el('label.row', el('div.grow', el('div.t', { text: t('Paiements en ligne') })), online),
      el('label.row', el('div.grow', el('div.t', { text: t('Sans contact') })), contactless)),
    save));
}

function requestCardSheet() {
  const salary = S.acc.monthlySalary || 0;
  const rows = Object.entries(TIERS).map(([k, tr]) => {
    const ok = salary >= tr.min;
    const dot = el('span.tier-dot');
    tr.c.forEach((col, i) => dot.style.setProperty('--c' + (i + 1), col));
    return el('button.row', { type: 'button', disabled: !ok, style: ok ? null : 'opacity:.45', onclick: async () => {
      if (!(await confirmSheet({ icon: 'card', title: f('Demander la carte {0} ?', tr.label),
        message: f('Cotisation annuelle : {0}, débitée à l’émission de la carte. Votre conseiller valide la demande.', money(tr.fee)), label: 'Envoyer la demande' }))) return;
      try { await api('requestCard', k); sh.close(); toast(t('Demande de carte envoyée')); render(); } catch (e) { toast(e.message, 'err'); }
    } }, dot, el('div.grow', el('div.t', { text: tr.label }),
      el('div.s', { text: f('{0} / an · paiements jusqu’à {1}', money(tr.fee), money(tr.pay)) }),
      ok ? null : el('div.s.red', { text: f('Salaire minimum : {0}', money(tr.min)) })), ok ? I('chev', 18) : null);
  });
  const sh = sheet(el('div', el('h2', { text: t('Demander une carte') }), el('p.msg', { text: t('Choisissez une gamme. Votre conseiller valide la demande.') }),
    el('div.card.flush.tiers', rows)));
}

// ==================================================================== payer : virement, versement, retrait, change

function pagePay() {
  const tabs = ['transfer', 'deposit', 'withdraw', 'exchange'];
  let i = Math.max(0, tabs.indexOf(S.sub));
  const body = el('div');
  const show = k => { i = k; history.replaceState(null, '', '#/pay/' + tabs[k]); S.sub = tabs[k]; body.replaceChildren(
    [transferForm, () => cashForm(false), () => cashForm(true), exchangeForm][k]()); };
  const seg = segmented([t('Virement'), t('Versement'), t('Retrait'), t('Change')], i, show);
  show(i);
  const scr = el('div.screen', header(t('Payer'), f('Solde disponible : {0}', money(S.acc.balance))), seg, body);
  scr.querySelector('.subtitle').classList.add('pay-balance');
  return scr;
}

function transferForm() {
  const acc = input({ inputmode: 'numeric', placeholder: '0000 0000 0000 00', maxlength: 17 });
  const fAcc = field(t('Compte du bénéficiaire'), acc);
  const amt = moneyInput();
  const fAmt = field(t('Montant'), amt, { suffix: 'DA' });
  const lbl = input({ placeholder: t('Facultatif'), maxlength: 80 });
  const fLbl = field(t('Libellé'), lbl);
  const chips = el('div.chips');
  let holder = null, seq = 0;
  const lookup = async () => {
    const n = digits(acc.value);
    holder = null;
    if (n.length < 14) { fAcc.say(''); return; }
    const my = ++seq;
    fAcc.say(t('Vérification…'));
    try { const h = await api('lookupHolder', n); if (my === seq) { holder = h; fAcc.say(f('Titulaire : {0}', h), 'ok'); } }
    catch (e) { if (my === seq) fAcc.say(e.message, 'err'); }
  };
  acc.addEventListener('input', () => { acc.value = acct(digits(acc.value).slice(0, 14)); lookup(); });
  if (S.prefill) { acc.value = acct(S.prefill); S.prefill = null; setTimeout(() => { lookup(); amt.focus(); }, 0); }
  api('getBeneficiaries').then(l => {
    if (!l || !l.length) return;
    chips.append(...l.map(b => el('button', { type: 'button', text: b.nickname || b.holderName, onclick: () => { acc.value = acct(b.accountNumber); lookup(); amt.focus(); } })));
  }).catch(() => {});
  const send = btn(t('Envoyer'), { icon: 'up' });
  send.addEventListener('click', async () => {
    const n = digits(acc.value), v = amount(amt.value);
    if (n.length !== 14) { fAcc.say(t('Le numéro doit comporter 14 chiffres.'), 'err'); acc.focus(); return; }
    if (!holder) { await lookup(); if (!holder) return; }
    if (!(v > 0)) { fAmt.say(t('Montant invalide.'), 'err'); amt.focus(); return; }
    fAmt.say('');
    try {
      const tx = await confirmPw({ icon: 'transfer', title: t('Confirmer le virement'),
        message: f('Virement de {0} vers {1} ({2}).', money(v), holder, acct(n)), label: 'Envoyer',
        call: pw => api('transfer', pw, n, v, lbl.value.trim()) });
      if (!tx) return;
      await refreshAccount();
      successSheet('check', t('Virement envoyé'), [f('{0} envoyés à {1}', money(v), holder), f('Nouveau solde : {0}', money(S.acc.balance))]);
      acc.value = amt.value = lbl.value = ''; holder = null; fAcc.say('');
    } catch (e) { toast(e.message, 'err'); }
  });
  return el('div.card', chips, fAcc, fAmt, fLbl, send);
}

function cashForm(withdraw) {
  const amt = moneyInput();
  const fAmt = field(t('Montant'), amt, { suffix: 'DA' });
  const lbl = input({ placeholder: t('Facultatif'), maxlength: 80 });
  amt.addEventListener('input', () => {
    const v = amount(amt.value);
    if (withdraw && v > LARGE_WITHDRAWAL) fAmt.say(f('Au-delà de {0}, le retrait est validé par votre conseiller.', money(LARGE_WITHDRAWAL)), 'err');
    else fAmt.say('');
  });
  // Un versement n'est jamais immédiat : le compte est crédité quand le conseiller a reçu l'argent au guichet.
  const note = withdraw ? null : el('p.caption', { style: 'margin:0 0 14px', text: t("Remettez l'argent au guichet : votre compte sera crédité dès que votre conseiller l'aura reçu.") });
  const go1 = btn(t(withdraw ? 'Retirer' : 'Demander le versement'), { icon: withdraw ? 'out' : 'in' });
  go1.addEventListener('click', async () => {
    const v = amount(amt.value), label = lbl.value.trim();
    if (!(v > 0)) { fAmt.say(t('Montant invalide.'), 'err'); amt.focus(); return; }
    const large = withdraw && v > LARGE_WITHDRAWAL, request = large || !withdraw;
    try {
      const r = await confirmPw({ icon: withdraw ? 'out' : 'in', tint: withdraw ? 'orange' : 'green',
        title: t(large ? 'Demande de retrait' : withdraw ? 'Confirmer le retrait' : 'Demande de versement'),
        message: large ? f('Retrait de {0} : au-delà de {1}, votre conseiller doit valider la demande.', money(v), money(LARGE_WITHDRAWAL))
          : withdraw ? f('Retrait de {0} de votre compte.', money(v))
          : f('Versement de {0} : remettez cette somme au guichet, votre compte sera crédité dès que votre conseiller l’aura reçue.', money(v)),
        label: request ? 'Envoyer la demande' : 'Confirmer',
        call: pw => api(large ? 'requestWithdrawal' : withdraw ? 'withdraw' : 'deposit', pw, v, label) });
      if (!r) return;
      await refreshAccount();
      if (large) successSheet('calendar', t('Demande envoyée'), [t('Votre conseiller va examiner votre demande de retrait.')]);
      else if (!withdraw) successSheet('calendar', t('Demande envoyée'), [f('Remettez {0} au guichet.', money(v)), t('Votre compte sera crédité dès réception, vous serez prévenu.')]);
      else successSheet('check', t(withdraw ? 'Retrait effectué' : 'Versement effectué'), [f('Nouveau solde : {0}', money(S.acc.balance))]);
      amt.value = lbl.value = ''; fAmt.say('');
    } catch (e) { toast(e.message, 'err'); }
  });
  return el('div.card', fAmt, field(t('Libellé'), lbl), note, go1);
}

function exchangeForm() {
  const curs = ['DZD', 'EUR', 'USD'];
  const sel = v => el('select', curs.map(c => el('option', { value: c, text: c + ' · ' + SYM[c], selected: c === v ? true : null })));
  const from = sel('DZD'), to = sel('EUR');
  const amt = moneyInput();
  const fAmt = field(t('Montant à changer'), amt, { suffix: 'DZD' });
  const preview = el('div.card', { style: 'background:var(--accent-soft);box-shadow:none;margin-bottom:14px' }, el('div.caption', { text: t('Vous recevrez') }), el('div.strong.num', { style: 'font-size:24px', text: '—' }));
  const rate = r => S.rates && S.rates.rates && S.rates.rates[r];
  const convert = (v, a, b) => {
    if (a === b) return v;
    const dzd = a === 'DZD' ? v : v * rate(a)[0];
    return b === 'DZD' ? dzd : dzd / rate(b)[1];
  };
  const bal = c => c === 'DZD' ? S.acc.balance : c === 'EUR' ? S.acc.balanceEur : S.acc.balanceUsd;
  const update = () => {
    fAmt.querySelector('.suffix').textContent = from.value;
    fAmt.say(f('Disponible : {0}', money(bal(from.value), from.value)));
    const v = amount(amt.value);
    preview.lastChild.textContent = v > 0 && S.rates && from.value !== to.value ? '≈ ' + money(convert(v, from.value, to.value), to.value) : '—';
  };
  [from, to].forEach(s => s.addEventListener('change', update));
  amt.addEventListener('input', update);
  const go1 = btn(t('Changer'), { icon: 'currency' });
  go1.addEventListener('click', async () => {
    const v = amount(amt.value);
    if (from.value === to.value) { toast(t('Choisissez deux devises différentes.'), 'err'); return; }
    if (!(v > 0)) { fAmt.say(t('Montant invalide.'), 'err'); return; }
    try {
      const tx = await confirmPw({ icon: 'currency', tint: 'indigo', title: t('Confirmer le change'),
        message: f('Change de {0} en {1}, au cours de la banque.', money(v, from.value), to.value), label: 'Changer',
        call: pw => api('exchange', pw, from.value, to.value, v) });
      if (!tx) return;
      await refreshAccount();
      successSheet('check', t('Change effectué'), [money(v, from.value) + ' → ' + money(convert(v, from.value, to.value), to.value)]);
      amt.value = ''; update();
    } catch (e) { toast(e.message, 'err'); }
  });
  const swap = el('button.icon-btn', { type: 'button', 'aria-label': t('Inverser'), style: 'margin:0 auto 12px', onclick: () => { const a = from.value; from.value = to.value; to.value = a; update(); } }, I('transfer', 20));
  update();
  return el('div.card', el('div.grid2', field(t('De'), from), field(t('Vers'), to)), swap, fAmt, preview, go1);
}

// ==================================================================== plus

function pageMore() {
  const row = (icon, tint, label, to, extra) => el('button.row', { type: 'button', onclick: () => go(to) }, badge(icon, tint, 20),
    el('div.grow', el('div.t', { text: t(label) })), extra || null, I('chev', 18));
  const themes = ['auto', 'light', 'dark'];
  return el('div.screen', header(t('Plus'), f('{0} · compte {1}', S.acc.firstName + ' ' + S.acc.lastName, acct(S.acc.accountNumber))),
    el('div.card.flush',
      row('list', '', 'Relevé de compte', 'statement'),
      row('star', 'orange', 'Bénéficiaires', 'beneficiaries'),
      row('chat', 'green', 'Messagerie', 'messages', S.unread ? el('span.count', { text: S.unread }) : null),
      row('currency', 'indigo', 'Taux de change', 'rates'),
      row('percent', 'orange', 'Crédit', 'credit'),
      row('person', 'gray', 'Profil', 'profile')),
    el('div.section', { text: t('Préférences') }),
    el('div.card',
      el('div.caption', { text: t('Langue'), style: 'margin-bottom:8px' }),
      segmented(['Français', 'English', 'العربية'], ['fr', 'en', 'ar'].indexOf(S.lang), i => { S.lang = ['fr', 'en', 'ar'][i]; localStorage.setItem('lang', S.lang); applyPrefs(); render(); }),
      el('div.caption', { text: t('Thème'), style: 'margin-bottom:8px' }),
      segmented([t('Auto'), t('Clair'), t('Sombre')], themes.indexOf(S.theme), i => { S.theme = themes[i]; localStorage.setItem('theme', S.theme); applyPrefs(); })),
    el('div', { style: 'height:16px' }),
    btn(t('Déconnexion'), { kind: 'secondary', icon: 'logout', onclick: logout }));
}

// ==================================================================== messagerie

let threadBox = null;
async function loadThread() {
  if (!threadBox) return;
  try {
    const l = await api('getMessages');
    if (!threadBox) return;
    const atEnd = window.innerHeight + window.scrollY >= document.body.scrollHeight - 40;
    const sig = l.length + ':' + (l.length ? l[l.length - 1].id : 0);
    if (threadBox.dataset.sig === sig) return;
    threadBox.dataset.sig = sig;
    threadBox.replaceChildren(...(l.length ? l.map(m => el('div.bubble' + (m.fromBanker ? '' : '.me'), m.text, el('span.time', { text: fmtDT(m.date) })))
      : [el('div.empty', badge('chat', 'green'), el('div', { text: t('Écrivez à votre conseiller : il vous répond ici.') }))]));
    S.unread = 0;
    if (atEnd || !threadBox.dataset.scrolled) { threadBox.dataset.scrolled = '1'; requestAnimationFrame(() => window.scrollTo(0, document.body.scrollHeight)); }
  } catch (e) { /* on réessaiera */ }
}

function pageMessages() {
  threadBox = el('div.thread', el('div.empty', { text: t('Chargement…') }));
  const box = el('textarea', { rows: 1, placeholder: t('Votre message…'), maxlength: 2000 });
  const send = el('button.send', { type: 'button', 'aria-label': t('Envoyer') }, I('up', 20));
  box.addEventListener('input', () => { box.style.height = 'auto'; box.style.height = Math.min(120, box.scrollHeight) + 'px'; });
  send.addEventListener('click', async () => {
    const text = box.value.trim();
    if (!text) return;
    send.disabled = true;
    try { await api('sendMessage', text); box.value = ''; box.style.height = ''; threadBox.dataset.sig = ''; await loadThread(); window.scrollTo(0, document.body.scrollHeight); }
    catch (e) { toast(e.message, 'err'); }
    send.disabled = false;
  });
  loadThread();
  const scr = el('div.screen', { style: 'padding-bottom:calc(var(--bottom) + 90px)' },
    header(t('Messagerie'), t('Votre conseiller vous répond ici.'), null, 'more'), threadBox,
    el('div.composer.fixed', el('div.input', box), send));
  return scr;
}

// ==================================================================== taux de change

function pageRates() {
  const body = el('div', el('div.card.empty', { text: t('Chargement…') }));
  api('getExchangeRates').then(r => {
    S.rates = r;
    const box = (c, name) => el('div.card', el('div.head', badge('currency', 'indigo'), el('div.grow', el('div.strong', { text: t(name) }), el('div.caption', { text: '1 ' + SYM[c] }))),
      el('div.grid2', { style: 'margin-top:14px' },
        el('div', el('div.caption', { text: t('Achat') }), el('div.strong.num', { style: 'font-size:22px', text: money(r.rates[c][0]) })),
        el('div', el('div.caption', { text: t('Vente') }), el('div.strong.num', { style: 'font-size:22px', text: money(r.rates[c][1]) }))));
    body.replaceChildren(box('EUR', 'Euro'), box('USD', 'Dollar américain'),
      el('p.caption.center', { style: 'margin-top:14px', text: f('Dernière mise à jour : {0}', fmtDT(r.updatedAt)) }));
  }).catch(e => body.replaceChildren(el('div.card.empty', { text: e.message })));
  return el('div.screen', header(t('Taux de change'), t("Les cours d'achat et de vente de l'euro et du dollar, fixés par la banque."), null, 'more'), body);
}

// ==================================================================== crédit (Qard Hassan)

function pageCredit() {
  const months = [12, 24, 36, 60, 120, 240];
  let m = 1, last = null, timer = 0, seq = 0;
  const amt = moneyInput({ placeholder: '500 000' });
  const fAmt = field(t('Montant souhaité'), amt, { suffix: 'DA' });
  const monthly = el('div.num', { style: 'font-size:32px;font-weight:800', text: '—' });
  const total = el('div.strong.num', { text: '—' }), max = el('div.strong.num', { text: '—' });
  const status = el('div.caption', { text: t('Saisissez un montant pour lancer la simulation.') });
  const ask = btn(t('Demander ce crédit'));
  ask.disabled = true;
  const simulate = () => {
    clearTimeout(timer);
    timer = setTimeout(async () => {
      const v = amount(amt.value), my = ++seq;
      last = null; ask.disabled = true;
      if (!(v > 0)) { monthly.textContent = '—'; status.textContent = t(amt.value ? 'Montant invalide.' : 'Saisissez un montant pour lancer la simulation.'); status.className = 'caption'; return; }
      try {
        const c = await api('simulateCredit', v, months[m]);
        if (my !== seq) return;
        monthly.textContent = money(c.monthlyPayment); total.textContent = money(c.amount); max.textContent = money(Math.floor(c.maxAmount));
        const ok = c.status === 'PREVIEW';
        status.textContent = ok ? t('Éligible.') + ' ' + t(c.reason || '') : t(c.reason || '');
        status.className = 'caption strong ' + (ok ? 'green' : 'red');
        if (ok) { last = c; ask.disabled = false; }
      } catch (e) { if (my === seq) { status.textContent = e.message; status.className = 'caption strong red'; } }
    }, 250);
  };
  amt.addEventListener('input', simulate);
  ask.addEventListener('click', async () => {
    const c = last;
    if (!c) return;
    try {
      const r = await confirmPw({ icon: 'percent', title: t('Confirmer la demande'),
        message: f('Financement Qard Hassan de {0} sur {1} mois, sans intérêts.', money(c.amount), c.months) + '\n'
          + f('Mensualité : {0}', money(c.monthlyPayment)),
        label: 'Envoyer la demande', call: pw => api('requestCredit', pw, c.amount, c.months) });
      if (!r) return;
      await refreshAccount();
      if (r.status === 'ACCEPTED') successSheet('check', t('Crédit accordé'), [f('{0} versés sur votre compte.', money(r.amount))]);
      else toast(f('Demande refusée : {0}', t(r.reason || '')), 'err');
      amt.value = ''; simulate(); loadMine();
    } catch (e) { toast(e.message, 'err'); }
  });
  const mine = el('div');
  const loadMine = () => api('getMyCredits').then(l => {
    const run = (l || []).filter(c => c.status === 'ACCEPTED');
    if (!run.length) { mine.replaceChildren(); return; }
    mine.replaceChildren(el('div.section', { text: t('Mes crédits') }), el('div.card.flush', run.map(c => el('div.row',
      badge('percent', c.closed ? 'gray' : 'orange', 20),
      el('div.grow', el('div.t.num', { text: money(c.amount) + ' · ' + f('{0} mois', c.months) }),
        el('div.s', { text: c.closed ? t('Remboursé') : f('{0}/{1} échéances payées · capital restant dû {2}', c.paidInstallments, c.months, money(c.remainingPrincipal)) }))))));
  }).catch(() => {});
  loadMine();
  return el('div.screen', header(t('Crédit'), t('Financement islamique sans intérêts (Qard Hassan), réponse immédiate.'), null, 'more'),
    el('div.card', fAmt, el('div.caption', { text: t('Durée'), style: 'margin:0 4px 8px' }),
      segmented([t('1 an'), t('2 ans'), t('3 ans'), t('5 ans'), t('10 ans'), t('20 ans')], m, i => { m = i; simulate(); })),
    el('div.card',
      el('div.caption', { text: t('Mensualité') }), monthly,
      el('div', { style: 'display:grid;grid-template-columns:1fr 1fr 1fr;gap:10px;margin:14px 0' },
        el('div', el('div.caption', { text: t('Intérêts') }), el('div.strong.green', { text: '0 %' })),
        el('div', el('div.caption', { text: t('Total à rembourser') }), total),
        el('div', el('div.caption', { text: t('Montant maximum') }), max)),
      status, el('div', { style: 'height:14px' }), ask),
    mine);
}

// ==================================================================== profil

function pageProfile() {
  const a = S.acc;
  const line = (label, value) => el('div.row', el('div.grow', el('div.s', { text: t(label) }), el('div.t', { text: value || '—' })));
  return el('div.screen', header(t('Profil'), null, null, 'more'),
    el('div.card.center', { style: 'margin-bottom:12px' }, el('span.badge.big', { style: 'margin:0 auto 10px' }, I('person', 28)),
      el('div.strong', { style: 'font-size:20px', text: a.firstName + ' ' + a.lastName }), el('div.caption.num', { text: acct(a.accountNumber) })),
    el('div.card.flush',
      line('E-mail', a.email), line('Téléphone', a.phone), line('Adresse', a.address),
      line('Salaire mensuel', money(a.monthlySalary)), line('Date de naissance', a.birthDate ? fmtDate(a.birthDate) : ''),
      line('Client depuis le', fmtDate(a.createdAt))),
    passkeyCard(),
    el('div.btns', { style: 'margin-top:16px' },
      btn(t('Modifier mes coordonnées'), { kind: 'secondary', icon: 'edit', onclick: editProfile }),
      btn(t('Changer le mot de passe'), { kind: 'secondary', icon: 'key', onclick: changePasswordSheet }),
      btn(t('Revoir le guide'), { kind: 'plain', icon: 'sparkle', onclick: startGuide })));
}

function editProfile() {
  const a = S.acc;
  const mail = field(t('E-mail'), input({ type: 'email', value: a.email || '' }));
  const phone = field(t('Téléphone'), input({ type: 'tel', value: a.phone || '' }));
  const addr = field(t('Adresse'), input({ value: a.address || '' }));
  const sal = field(t('Salaire mensuel net'), moneyInput({ value: String(a.monthlySalary || 0) }), { suffix: 'DA' });
  const save = btn(t('Enregistrer'));
  save.addEventListener('click', async () => {
    const s = amount(sal.input.value);
    if (isNaN(s)) { sal.say(t('Montant invalide.'), 'err'); return; }
    save.busy(true);
    try { await api('updateProfile', mail.input.value.trim(), phone.input.value.trim(), addr.input.value.trim(), s); await refreshAccount(); sh.close(); toast(t('Profil mis à jour')); render(); }
    catch (e) { save.busy(false); toast(e.message, 'err'); }
  });
  const sh = sheet(el('div', el('h2', { text: t('Mes coordonnées') }), el('div', { style: 'height:10px' }), mail, phone, addr, sal, save));
}

function changePasswordSheet() {
  const old = input({ type: 'password', autocomplete: 'current-password' });
  const nw = input({ type: 'password', autocomplete: 'new-password' });
  const again = input({ type: 'password', autocomplete: 'new-password' });
  const err = el('div.error');
  const save = btn(t('Enregistrer'));
  save.addEventListener('click', async () => {
    if (nw.value !== again.value) { err.textContent = t('Les deux mots de passe ne correspondent pas.'); return; }
    save.busy(true);
    try { await api('changePassword', old.value, nw.value); sh.close(); toast(t('Mot de passe modifié')); }
    catch (e) { save.busy(false); err.textContent = e.message; }
  });
  const sh = sheet(el('div', el('h2', { text: t('Changer le mot de passe') }), el('div', { style: 'height:10px' }),
    field(t('Mot de passe actuel'), old), field(t('Nouveau mot de passe'), nw), field(t('Confirmer le mot de passe'), again), err, save));
}

// ==================================================================== Mizan

function fab() {
  return el('button.fab', { type: 'button', 'aria-label': t('Parler à Mizan'), onclick: openMizan }, I('mizan', 30));
}

const SUGGESTIONS = ['Quel est mon solde ?', 'Mes 5 dernières opérations', 'Combien puis-je emprunter sur 24 mois ?', 'Quelle carte me conseilles-tu ?'];

/** Texte de Mizan : paragraphes, listes « - » et **gras**, construits sans HTML (aucune injection possible). */
function rich(text) {
  const frag = document.createDocumentFragment();
  let ul = null;
  const inline = (parent, s) => {
    s.split(/(\*\*[^*]+\*\*)/).forEach(p => { if (/^\*\*[^*]+\*\*$/.test(p)) parent.append(el('strong', { text: p.slice(2, -2) })); else if (p) parent.append(p); });
  };
  String(text || '').replace(/\r/g, '').split('\n').forEach((line, i, all) => {
    const m = /^\s*(?:[-*•]|\d+[.)])\s+(.*)$/.exec(line);
    if (m) { if (!ul) { ul = el('ul'); frag.append(ul); } const li = el('li'); inline(li, m[1]); ul.append(li); return; }
    ul = null;
    const h = /^#{1,4}\s+(.*)$/.exec(line);
    if (h) { frag.append(el('strong', { text: h[1] })); }
    else inline(frag, line);
    if (i < all.length - 1) frag.append('\n');
  });
  return frag;
}

function openMizan() {
  if (S.mizan.sheet) return;
  const msgs = el('div.msgs');
  const box = el('textarea', { rows: 1, placeholder: t('Posez votre question à Mizan…'), maxlength: 2000, enterkeyhint: 'send' });
  const send = el('button.send', { type: 'button', 'aria-label': t('Envoyer') }, I('up', 20));
  const fresh = el('button.icon-btn.ghost', { type: 'button', 'aria-label': t('Nouvelle conversation'), onclick: async () => {
    try { await api('resetAssistant'); } catch (e) { /* conversation locale effacée quand même */ }
    S.mizan.items = []; draw();
  } }, I('plus', 22));
  const close = el('button.icon-btn.ghost', { type: 'button', 'aria-label': t('Fermer'), onclick: () => sh.close() }, I('close', 22));
  const head = el('div.head', el('span.badge', I('mizan', 24)), el('div.grow', el('div.strong', { style: 'font-size:18px', text: 'Mizan' }),
    el('div.caption', { text: t('Votre conseiller virtuel') })), fresh, close);

  function itemEl(it) {
    if (it.kind === 'me') return el('div.bubble.me', { text: it.text });
    if (it.kind === 'err') return el('div.bubble.err', { text: it.text });
    if (it.kind === 'bot') return el('div.bubble', rich(it.text));
    return actionEl(it);
  }
  function actionEl(it) {
    const a = it.action;
    const card = el('div.action', el('div.t', { text: a.title }), a.details ? el('div.d', { text: a.details }) : null);
    if (it.state) { card.append(el('div.done', { text: it.state })); return card; }
    card.append(el('div.caption', { style: 'margin-bottom:10px', text: t("Action préparée par Mizan : rien n'est fait sans votre confirmation.") }));
    let pw = null, pf = null;
    if (a.needsPassword) {
      pw = input({ type: 'password', autocomplete: 'current-password', placeholder: t('Votre mot de passe') });
      pf = field(null, pw, { help: t("Saisissez votre mot de passe pour confirmer. Il n'est jamais envoyé à Mizan.") });
      card.append(pf);
    }
    const ok = btn(t('Confirmer'), { kind: a.sensitive ? 'danger' : '' });
    const no = btn(t('Annuler'), { kind: 'secondary' });
    const answer = async confirm => {
      if (confirm && pw && !pw.value) { pf.say(t('Saisissez votre mot de passe.'), 'err'); pw.focus(); return; }
      (confirm ? ok : no).busy(true);
      try {
        // [RMI] le mot de passe part au serveur avec la confirmation ; Mizan (le modèle d'IA) ne le voit jamais
        const res = await api('answerAssistantAction', a.id, confirm, confirm && pw ? pw.value : null);
        it.state = confirm ? '✓ ' + t('Confirmée') : t('Annulée');
        if (res) S.mizan.items.push({ kind: 'bot', text: res });
        draw();
        if (confirm) refreshAccount();
      } catch (e) {
        (confirm ? ok : no).busy(false);
        if (pf && /mot de passe|Trop de tentatives|password|كلمة/i.test(e.message)) { pf.say(e.message, 'err'); pw.value = ''; pw.focus(); }
        else { it.state = e.message; draw(); }
      }
    };
    ok.addEventListener('click', () => answer(true));
    no.addEventListener('click', () => answer(false));
    card.append(el('div.btns', ok, no));
    return card;
  }
  function draw() {
    const kids = [el('div.bubble', rich(t("Bonjour ! Je suis Mizan, votre assistant UstoPay. Je peux consulter vos comptes, expliquer vos opérations et préparer des virements, changes, demandes de crédit ou de carte — vous confirmez toujours avant que quoi que ce soit soit fait.")))];
    if (!S.mizan.items.some(i => i.kind === 'me')) kids.push(el('div.chips', SUGGESTIONS.map(q => el('button', { type: 'button', text: t(q), onclick: () => ask(t(q)) }))));
    kids.push(...S.mizan.items.map(itemEl));
    if (S.mizan.busy) kids.push(el('div.bubble.typing', el('i'), el('i'), el('i')));
    msgs.replaceChildren(...kids);
    send.disabled = S.mizan.busy;
    requestAnimationFrame(() => { msgs.scrollTop = msgs.scrollHeight; });
  }
  async function ask(text) {
    text = (text || '').trim();
    if (!text || S.mizan.busy) return;
    S.mizan.items.push({ kind: 'me', text });
    S.mizan.busy = true; box.value = ''; box.style.height = ''; draw();
    try {
      const r = await api('askAssistant', text);   // [RMI] c'est le serveur qui interroge le modèle d'IA
      if (r.text) S.mizan.items.push({ kind: 'bot', text: r.text });
      for (const a of r.actions || []) S.mizan.items.push({ kind: 'action', action: a });
    } catch (e) { S.mizan.items.push({ kind: 'err', text: e.message }); }
    S.mizan.busy = false;
    if (S.mizan.sheet) draw();
  }
  box.addEventListener('input', () => { box.style.height = 'auto'; box.style.height = Math.min(120, box.scrollHeight) + 'px'; });
  box.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing && matchMedia('(pointer: fine)').matches) { e.preventDefault(); ask(box.value); } });
  send.addEventListener('click', () => ask(box.value));
  const sh = sheet(el('div.chat', head, msgs, el('div.composer', el('div.input', box), send)), { tall: true, onclose: () => {
    S.mizan.sheet = null; document.querySelector('.fab')?.classList.remove('gone');
  } });
  S.mizan.sheet = sh;
  S.mizan.draw = draw;
  document.querySelector('.fab')?.classList.add('gone');
  draw();
}

// ==================================================================== démarrage

(async () => {
  applyPrefs();
  await loadI18n();
  try {
    if (await api('session')) { await enter(); return; }
  } catch (e) { /* pas connecté */ }
  render();
})();

})();
