'use strict';

const $ = selector => document.querySelector(selector);
const $$ = selector => [...document.querySelectorAll(selector)];
const {events, rulesFor, remaining} = Chain;
const esc = s => String(s).replaceAll('&', '&amp;').replaceAll('<', '&lt;')
  .replaceAll('>', '&gt;').replaceAll('"', '&quot;');

const paths = {
  folder:'M3 5h7l2 3h9v12H3z M3 11h18', plus:'M5 12h14M12 5v14', minus:'M5 12h14',
  play:'M6 4l13 8-13 8z', share:'M8 10l8-5m-8 9 8 5M8 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 5a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 19a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  check:'M4 12l5 5L20 6', close:'M6 6l12 12M6 18 18 6', search:'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0M15 15l6 6',
  undo:'M8 4l-5 5 5 5M3 9h11a6 6 0 0 1 0 12', redo:'M16 4l5 5-5 5M21 9H10a6 6 0 0 0 0 12',
  down:'M6 9l6 6 6-6', right:'M9 6l6 6-6 6', arrow:'M4 12h16m-6-6 6 6-6 6',
  fit:'M3 9V3h6m6 0h6v6m0 6v6h-6m-6 0H3v-6', help:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M9 9a3 3 0 1 1 4 3q-1 0-1 2m0 3v.1',
  pen:'M4 16 16 4l4 4L8 20H4zM14 6l4 4', trash:'M3 6h18M9 6V3h6v3m3 0-1 15H7L6 6m4 4v7m4-7v7',
  copy:'M9 9h11v12H9zM5 15H3V3h12v2', clock:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 7v5l3 2',
  dice:'M4 4h16v16H4zM8 8h.5m3.5 4h.5m3.5 4h.5', steps:'M3 10q0-8 4-8t3 9H3zm1 4h5v3H4zM14 16q-2-10 3-10t4 10zm1 3h5v3h-5z',
  wave:'M2 12h3l2-6 4 14 3-17 3 13 2-4h3', pick:'M3 21 17 7M5 4q13-3 15 15l-6-9z',
  drop:'M12 2Q5 10 5 14a7 7 0 0 0 14 0Q19 10 12 2z', volume:'M3 9h4l5-4v14l-5-4H3zM16 8q4 4 0 8m3-11q6 7 0 14',
  eye:'M2 12Q12-4 22 12 12 28 2 12zM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  person:'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0M4 21a8 7 0 0 1 16 0',
  users:'M12 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0M2 20a6 6 0 0 1 12 0M16 4q7 4 0 7m1 4q5 0 5 5',
  skull:'M8 21v-4a8 8 0 1 1 8 0v4zM8 11h1m6 0h1m-4 10v-3',
  chest:'M3 5h18v14H3zM3 11h7m4 0h7m-11-1h4v4h-4z', door:'M3 21h18M6 21V3h12v18m-4-9h.5',
  box:'M12 2 2 7v10l10 5 10-5V7zM2 7l10 5 10-5M12 12v10',
  loop:'M3 12a9 9 0 1 1 3 7M3 5v7h7', message:'M3 4h18v13H9l-6 4z',
  bolt:'M14 2 4 14h7l-1 8 10-12h-7z', moon:'M20 15A9 9 0 0 1 9 3a9 9 0 1 0 11 12z',
  spark:'M10 4q1 8 8 8-7 1-8 9-1-8-8-9 7-1 8-8zM19 2v6m-3-3h6',
  save:'M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5', branch:'M12 3v8M5 20v-6q0-3 3-3h8q3 0 3 3v6',
  library:'M3 4v16m5-16v16m5-16 6 16', sliders:'M3 7h6m4 0h8M9 4v6M3 17h11m4 0h3m-7-3v6'
};
const icon = (name, size = 17) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[name]}"/></svg>`;
const picture = (type, wide = false) => `<canvas aria-hidden="true" width="${wide ? 176 : 64}" height="64" data-scene="${type}"></canvas>`;
const scenes = new Map();
function paint(container) {
  for (const canvas of container.querySelectorAll('canvas')) {
    const key = canvas.dataset.scene + canvas.width;
    if (!scenes.has(key)) {
      const original = canvas.cloneNode();
      paintScene(original);
      scenes.set(key, original);
    }
    canvas.getContext('2d').drawImage(scenes.get(key), 0, 0);
  }
}
const action = (key, text, glyph, extra = '') => `<button data-action="${key}" ${extra}>${glyph ? icon(glyph) : ''}${text}</button>`;
const tool = (key, glyph, title) => action(key, '', glyph, `class="icon" title="${title}"`);
const view = $('#view'), tree = $('#tree'), modal = $('#modal'), inspector = $('#inspector');
$$('[data-icon]').forEach(b => {
  b.insertAdjacentHTML('afterbegin', icon(b.dataset.icon));
  if (b.title) b.setAttribute('aria-label', b.title);
});

const storageKey = 'night-signals.followups.v2';
const oldKey = 'night-signals.chain-studio.v1';
let drafts = [Chain.sample()], active = 0, source = 'mimic', row = 1, col = 0;
let undo = [], redo = [], overview = false, storageBlocked = false;
const current = () => drafts[active];
const title = d => d.name.trim() || 'Untitled network';
const rules = () => rulesFor(current(),source);
const outcome = () => rules()[row];
const link = () => outcome()?.choices[col];
const info = id => events.get(id) || {...Chain.event(current(),id),group:'Custom events',scope:'New idea',color:'mint',icon:'spark'};
try {
  const saved = JSON.parse(localStorage.getItem(storageKey));
  if (saved) {
    if (!Array.isArray(saved.drafts) || !Number.isInteger(saved.active) || !saved.drafts[saved.active])
      throw Error('Invalid saved data.');
    drafts = saved.drafts.map(Chain.validate);
    active = saved.active;
    source = Chain.event(current(),saved.source) ? saved.source : current().rules[0]?.source || 'mimic';
    row = rules().findIndex(r=>r.choices.length);
    col = row < 0 ? -1 : 0;
  } else {
    const old = JSON.parse(localStorage.getItem(oldKey));
    for (const d of old?.drafts || []) {
      try { drafts.push(Chain.validate(d)); } catch { /* The original remains in its own store. */ }
    }
  }
} catch { storageBlocked = true; }
let toastTimer;
function toast(text) {
  $('#toast').hidden = false;
  $('#toast').textContent = text;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => $('#toast').hidden = true, 3200);
}

function save() {
  let ok = false;
  try {
    if (!storageBlocked) {
      localStorage.setItem(storageKey, JSON.stringify({drafts, active, source}));
      ok = true;
    }
  } catch { /* Keep the in-memory draft exportable. */ }
  $('#status').innerHTML = ok ? icon('check', 15) + 'Saved locally' : 'Unsaved · export JSON';
  $('#status').classList.toggle('warning', !ok);
  $('[data-action=undo]').disabled = !undo.length;
  $('[data-action=redo]').disabled = !redo.length;
  $('[data-action=preview]').disabled = !rules().length;
}
const snapshot = () => ({draft: structuredClone(current()), source,row,col});
function checkpoint() {
  undo.push(snapshot());
  if (undo.length > 80) undo.shift();
  redo = [];
}
function historyStep(from,to) {
  if (!from.length) return;
  to.push(snapshot());
  const state = from.pop();
  drafts[active] = state.draft;
  ({source,row,col} = state);
  overview = false;
  render();
}
function errorMessage(err) {
  if (!modal.open) return toast(err.message);
  let warning = modal.querySelector('.error');
  if (!warning) {
    warning = document.createElement('p');
    warning.className = 'warning error';
    modal.firstElementChild.after(warning);
  }
  warning.textContent = err.message;
}
function edit(change) {
  const d = structuredClone(current());
  try {
    const [id,i = -1,j = -1] = change(d);
    Chain.validate(d);
    checkpoint();
    drafts[active] = d;
    focusEvent(id,i,j);
    if (j >= 0) panel('right');
  } catch (err) {errorMessage(err);}
}
function panel(side) { document.body.dataset.panel = side; }
function focusEvent(id,i = -1,j = -1) {
  modal.close();
  source = id;
  row = i;
  col = j;
  overview = false;
  panel('');
  render();
}
function switchDraft(i) {
  active = i;
  undo = [];
  redo = [];
  focusEvent(current().rules[0]?.source || current().custom[0]?.id || 'mimic');
}
function newDraft(draft) {
  drafts.push(draft);
  switchDraft(drafts.length - 1);
}
function library(query = '', picking = false) {
  const q = query.trim().toLowerCase();
  let result = '';
  const groups = [...Chain.categories, ['Custom events','mint',current().custom.map(e=>[e.id])]];
  for (const [group,color,list] of groups) {
    const matches = list.map(([id])=>info(id)).filter(e =>
      [e.id,e.name,group].some(s => s.toLowerCase().includes(q)) && (!picking || e.id !== source));
    if (!matches.length) continue;
    result += `<details open class="${color}"><summary>${group}${icon('down',14)}</summary>`;
    for (const e of matches) {
      const count = rulesFor(current(),e.id).length;
      const mark = picking ? (e.scope !== 'Private' ? `<small>${esc(e.scope)}</small>` : icon('plus',15)) : count ? `<b class="badge">${count}</b>` : '';
      result += `<button data-event="${e.id}" draggable="${!picking}"
        class="${!picking && e.id === source ? 'active' : ''}" title="${esc(e.description)}">
        <i>${icon(e.icon,18)}</i><span>${esc(e.name)}</span>${mark}</button>`;
    }
    result += '</details>';
  }
  return result || '<p class="empty">No matching events</p>';
}
function updateLibrary() {
  $('#count').textContent = events.size + current().custom.length;
  const closed = $$('#events details:not([open])').map(el=>el.querySelector('summary').textContent);
  $('#events').innerHTML = library($('#search').value);
  if (!$('#search').value) for (const el of $$('#events details')) {
    if (closed.includes(el.querySelector('summary').textContent)) el.open = false;
  }
}
$('#search').oninput = updateLibrary;
function eventButton(id,attrs='') {
  const e = info(id);
  return `<button class="source ${e.color}" data-source="${id}" ${attrs}>${picture(id)}
    <span><strong>${esc(e.name)}</strong><small>${Chain.trigger(id)}</small></span></button>`;
}
function followup(c,i,j,r,quiet) {
  const e = info(c.target);
  const selected = i === row && j === col;
  const max = c.chance + quiet;
  const label = esc(e.name + ' chance in ' + r.when);
  return `<div class="choice ${e.color} ${selected ? 'chosen' : ''}">
    <button data-rule="${i}" data-pick="${j}" title="${esc(c.notes || e.description)}">
      ${picture(c.target)}<span><strong>${esc(e.name)}</strong>
        <small>${c.delay ? '+' + c.delay + 's' : 'Immediate'}</small>
        ${c.condition ? '<small class="conditionText">' + esc(c.condition) + '</small>' : ''}</span>
    </button><button class="icon" data-source="${c.target}" title="Open this event’s outcomes">${icon('arrow',16)}</button>
    <div class="odds" data-choice="${j}">
      <input type="range" min="0" max="${max}" value="${c.chance}" aria-label="${label}" aria-valuetext="${c.chance}%">
      <label class="percent"><input type="number" min="0" max="${max}" value="${c.chance}" inputmode="numeric"
        aria-label="${label} in percent">%</label>
    </div>
  </div>`;
}
function branch(r,i) {
  const quiet = remaining(r);
  return `<section class="outcome ${i === row ? 'focused' : ''}" data-drop="${i}">
    <button class="outcome-title" data-rule="${i}" title="${esc(r.when)}">
      ${icon('branch',17)}<strong>${esc(r.when)}</strong>${icon('pen',14)}</button>
    <div class="meter" aria-hidden="true">${r.choices.map(c=>`<div class="${info(c.target).color}" style="width:${c.chance}%"></div>`).join('')}</div>
    ${r.choices.map((c,j)=>followup(c,i,j,r,quiet)).join('')}
    <div class="quiet">${icon('moon',16)}End quietly<span class="grow"></span><b>${quiet}%</b></div>
    <button data-add="${i}" class="wide">${icon('plus',16)}Add follow-up</button>
  </section>`;
}

let zoom = 1, offsetX = 0, offsetY = 0, autoFit = true;
function graph(fit = false) {
  const d = current(), list = rules(), count = new Set(d.rules.map(r=>r.source)).size;
  $('#name').innerHTML = `<strong>${esc(title(d))}${icon('pen',15)}</strong>
    <small>${count} source event${count === 1 ? '' : 's'} · ${d.rules.length} outcomes</small>`;
  $('#map').innerHTML = icon(overview ? 'undo' : 'branch') + (overview ? 'Back' : 'Network');
  $('#map').classList.toggle('active',overview);
  $('#hint').textContent = overview ? 'Select an event to edit its outcomes' : 'Drag an event onto an outcome';
  if (overview) return mapView(fit);
  const width = Math.max(380, list.length*306 - 24);
  let lines = '';
  for (let i=0; i<list.length; i++) {
    const end = list.length === 1 ? width/2 : i*306 + 141, start = width/2, dir = Math.sign(end-start);
    const path = dir ? `V10q0 12 ${12*dir} 12H${end-12*dir}q${12*dir} 0 ${12*dir} 12` : '';
    lines += `<path d="M${start} 0${path}V46"/>`;
  }
  tree.style.width = width + 'px';
  tree.innerHTML = `<div class="sourceWrap">
    <div class="eyebrow">${icon('dice',15)}${Chain.perTick[source] ? 'Natural event roll' : 'Source event'}</div>
    ${eventButton(source,'title="Event details"')}
    </div>
    ${list.length ? `<svg class="links" width="${width}" height="46">${lines}</svg>
      <div class="columns">${list.map(branch).join('')}</div>` :
      `<div class="empty-state"><h2>What could happen next?</h2><p>Define the outcomes for this event, then give each one its own possible follow-ups.</p>
      ${action('start','Use suggested outcomes','spark','class="primary"')}</div>`}
    ${action('outcome','Add outcome','plus','class="newOutcome"')}`;
  paint(tree);
  position(fit);
}
function position(fit) {
  if (fit || autoFit) {
    const w = tree.offsetWidth, h = tree.offsetHeight;
    zoom = Math.max(.58,Math.min(1.08,(view.clientWidth-20)/w,(view.clientHeight-16)/h));
    offsetX = (view.clientWidth-w*zoom)/2;
    offsetY = Math.max(7,(view.clientHeight-h*zoom)/2);
    // Keep the edited choice reachable on large networks.
    if (fit && row >= 0 && !overview) {
      const branch = tree.querySelector('[data-drop="' + row + '"]');
      const selected = branch?.querySelector('.chosen') || branch;
      if (selected) {
        if (w * zoom > view.clientWidth) offsetX = view.clientWidth/2 - (branch.offsetLeft + branch.offsetWidth/2)*zoom;
        if ((selected.offsetTop + selected.offsetHeight)*zoom > view.clientHeight)
          offsetY = view.clientHeight/2 - (selected.offsetTop+selected.offsetHeight/2)*zoom;
      }
    }
    autoFit = true;
  }
  transform();
}
function mapView(fit) {
  const d = current();
  const sources = [...new Set(d.rules.map(r=>r.source))];
  const target = id => {
    const e = info(id);
    return `<button class="${e.color}" data-source="${id}"><i>${icon(e.icon,16)}</i><span>${esc(e.name)}</span></button>`;
  };
  tree.style.width = '646px';
  tree.innerHTML = `<div class="network"><div class="row"><h2>All outcomes</h2><span class="grow"></span>
    <small>Source → Outcome → Possible follow-ups</small></div>` +
    sources.map(id=>`<section><div>${target(id)}</div><div class="routes">${rulesFor(d,id).map((r,i)=>
      `<div class="route"><button data-jump="${id}" data-index="${i}">${esc(r.when)}</button>
        <div>${r.choices.map(c=>`<div class="row" title="${esc(c.condition)}">${icon('arrow',14)}${target(c.target)}<b>${c.chance}%</b></div>`).join('')}
        <div class="row">${icon('moon',14)}End quietly<span class="grow"></span>${remaining(r)}%</div></div></div>`).join('')}</div></section>`).join('')+
    (sources.length ? '' : '<p>Select an event to start adding outcomes.</p>') + '</div>';
  position(fit);
}
function transform() {
  tree.style.transform = `translate(${offsetX}px,${offsetY}px) scale(${zoom})`;
  $('#zoom').textContent = Math.round(zoom * 100) + '%';
}
function scale(value, x = view.clientWidth/2, y = view.clientHeight/2) {
  const z = Math.min(2, Math.max(.2, value));
  offsetX = x - (x-offsetX) * z/zoom;
  offsetY = y - (y-offsetY) * z/zoom;
  autoFit = false;
  zoom = z;
  transform();
}


function textField(field,caption,value,max,placeholder='') {
  const attrs = `data-field="${field}" maxlength="${max}" placeholder="${esc(placeholder)}"`;
  return `<label>${caption}${max>240 ? `<textarea ${attrs}>${esc(value)}</textarea>` : `<input ${attrs} value="${esc(value)}">`}</label>`;
}
function numberField(field,caption,value,max,unit) {
  return `<label>${caption}<span class="number"><input type="number" min="0" max="${max}" value="${value}" data-field="${field}"><span>${unit}</span></span></label>`;
}
function details() {
  const c = link(), r = outcome(), e = info(c?.target || source);
  let html = `<div class="row"><h2>${c ? 'Follow-up' : r ? 'Outcome' : 'Source event'}</h2><span class="grow"></span>
    ${r ? tool('remove','trash',c ? 'Remove follow-up' : 'Remove outcome') : ''}
    ${tool('close-panel','close','Close panel')}</div>
    <div class="scene ${e.color}">${picture(e.id,true)}<span>${icon(e.icon,15)}${esc(e.scope)}</span></div>`;
  if (c) {
    html += `<button class="choose" data-action="replace"><strong>${esc(e.name)}</strong>${icon('down')}</button>
      <p class="desc">${esc(e.description)}</p>
      <div class="pair">${numberField('chance','Chance',c.chance,c.chance+remaining(r),'%')}${numberField('delay','Delay',c.delay,86400,'sec')}</div>
      <p class="desc" id="balance">${remaining(r)}% left for a quiet ending</p>
      ${textField('condition','Required conditions',c.condition,240,'Any environment')}
      ${textField('notes','Design notes',c.notes,5000,'What should the player experience?')}
      <div class="branches">${action('next','Edit its outcomes','arrow','class="wide"')}</div>`;
  } else {
    html += `<h2>${esc(e.name)}</h2><p class="desc">${esc(e.description)}</p>`;
    if (r) {
      html += textField('when','When this event ends…',r.when,180) +
        `<div class="branches"><h3>Possible follow-ups</h3>${r.choices.map((c,j)=>`
        <button class="option" data-rule="${row}" data-pick="${j}"><span>${esc(info(c.target).name)}</span>${c.chance}%</button>`).join('')}
        <p class="desc">${remaining(r)}% end quietly</p><button data-add="${row}" class="wide">${icon('plus')}Add follow-up</button></div>`;
    } else {
      html += `<p class="desc">${Chain.trigger(source)}. The normal trigger stays unchanged.</p>
        ${!events.has(source) ? action('rename','Edit custom event','pen','class="wide"') : ''}
        <div class="branches"><h3>Outcomes</h3>${rules().map((r,i)=>`
          <button class="option" data-rule="${i}"><span>${esc(r.when)}</span>${icon('right')}</button>`).join('')}
        ${action('outcome','Add outcome','plus','class="wide"')}</div>
        <p class="desc">Choose one outcome after the event ends. Each outcome gets a separate roll. Any unused chance ends quietly.</p>`;
    }
  }
  inspector.innerHTML = html;
  inspector.scrollTop = 0;
  paint(inspector);
}
function render() {
  updateLibrary();
  graph(true);
  details();
  save();
}
function select(i,j) {
  row = i; col = j;
  const fromMap = overview;
  overview = false;
  graph(fromMap);
  details();
  panel('right');
}

// Keep the controls mounted while dragging, including when the edited choice changes.
function selectOdds(input) {
  const control = input.closest('.odds');
  if (!control) return;
  const i = +control.closest('[data-drop]').dataset.drop, j = +control.dataset.choice;
  if (row === i && col === j) return;
  row = i;
  col = j;
  tree.querySelector('.chosen')?.classList.remove('chosen');
  tree.querySelector('.focused')?.classList.remove('focused');
  control.closest('.choice').classList.add('chosen');
  control.closest('.outcome').classList.add('focused');
  details();
}
tree.addEventListener('focusin',e=>selectOdds(e.target));

function adjustChance(input) {
  const r = outcome();
  if (!input.dataset.edited) {
    checkpoint();
    input.dataset.edited = 'yes';
  }
  const requested = Number(input.value);
  const chance = Chain.setChance(r,col,requested);
  const quiet = remaining(r);
  if (requested > +input.max)
    toast('This outcome has room for up to ' + chance + '%.');
  const branch = tree.querySelector(`[data-drop="${row}"]`);
  if (branch) {
    const bars = branch.querySelectorAll('.meter div');
    const controls = branch.querySelectorAll('.odds');
    r.choices.forEach((c,j)=>{
      bars[j].style.width = c.chance + '%';
      for (const field of controls[j].querySelectorAll('input')) {
        field.max = c.chance + quiet;
        if (field !== input || requested !== chance) field.value = c.chance;
        if (field.type === 'range') field.setAttribute('aria-valuetext',c.chance + '%');
      }
    });
    branch.querySelector('.quiet b').textContent = quiet + '%';
  } else graph();
  const field = inspector.querySelector('[data-field=chance]');
  if (field !== input || requested !== chance) field.value = chance;
  $('#balance').textContent = quiet + '% left for a quiet ending';
  save();
}
tree.oninput = e => {
  if (!e.target.closest('.odds')) return;
  selectOdds(e.target);
  adjustChance(e.target);
};
tree.addEventListener('change',e=>{
  if (e.target.closest('.odds')) delete e.target.dataset.edited;
});
tree.addEventListener('focusout',e=>{
  if (!e.target.closest('.odds')) return;
  delete e.target.dataset.edited;
  if (link()) e.target.value = link().chance;
});

inspector.oninput = e => {
  const input = e.target, key = input.dataset.field;
  if (!key) return;
  if (key === 'chance') return adjustChance(input);
  const item = link() || outcome();
  let value = input.value;
  if (input.type === 'number') value = Math.min(+input.max,Math.max(0,Math.round(Number(value))));
  if (key === 'when') {
    const invalid = !value.trim() || rules().some(r=>r!==item && r.when.trim().toLowerCase()===value.trim().toLowerCase());
    input.setCustomValidity(invalid ? 'Enter a unique outcome name.' : '');
    if (invalid) return;
  }
  if (!input.dataset.edited) {
    checkpoint();
    input.dataset.edited = 'yes';
  }
  item[key] = value;
  if (input.type === 'number' && (Number(input.value) > +input.max || Number(input.value) < 0)) {
    input.value = value;
  }
  graph();
  save();
};
inspector.addEventListener('focusout', e => {
  const input = e.target, key = input.dataset.field;
  if (!key) return;
  if (!input.validity.valid && key === 'when') toast('An outcome needs a unique name. Kept the last valid name.');
  input.setCustomValidity('');
  delete input.dataset.edited;
  const item = link() || outcome();
  if (item) input.value = item[key];
});

function dialog(titleText, body) {
  modal.innerHTML = `<div class="row"><h2 id="dialog-title">${esc(titleText)}</h2><span class="grow"></span>${tool('cancel','close','Close')}</div>` + body;
  if (!modal.open) modal.showModal();
  modal.scrollTop = 0;
  paint(modal);
}

let picker = null;
function pick(i,replace = false) {
  if (!replace && !remaining(rules()[i])) {
    toast('All 100% is assigned. Reduce a follow-up chance to make room.');
    return;
  }
  picker = {i,replace};
  dialog(replace ? 'Change follow-up' : 'Add follow-up',
    `<p>${esc(info(source).name)} → ${esc(rules()[i].when)}</p>
    <input id="filter" placeholder="Search events" aria-label="Find an event">
    <div class="picker">${library('', true)}</div>
    ${action('custom-link','Custom event','plus','class="wide"')}`);
  $('#filter').oninput = e => $('.picker').innerHTML = library(e.target.value,true);
  $('#filter').focus();
}
function attach(d,id,i,replace) {
  if (source === id) throw Error('Choose a different event. Repeats end quietly.');
  const r = rulesFor(d,source)[i];
  if (replace) r.choices[col].target = id;
  else Chain.addChoice(r,id);
  return [source,i,replace ? col : r.choices.length-1];
}
function form(name,fields,submit) {
  dialog(name,`<form>${fields}<div class="actions"><button class="primary" type="submit">Save</button>
    ${action('cancel','Cancel','','type="button"')}</div></form>`);
  const f = modal.querySelector('form');
  f.onsubmit = e => {
    e.preventDefault();
    const values = Object.fromEntries([...f.querySelectorAll('[data-field]')].map(el=>[el.dataset.field,el.value.trim()]));
    submit(values);
  };
  f.querySelector('input').select();
}
function custom(mode) {
  const e = mode === 'rename' ? info(source) : null;
  form(e ? 'Edit custom event' : 'New custom event',
    textField('name','Event name',e?.name || '',100) + textField('description','What happens?',e?.description || '',3000),
    values=>edit(d=>{
      if (!values.name) throw Error('Give the event a name.');
      if (e) { Object.assign(Chain.event(d,source),values); return [source]; }
      const id = Chain.custom(d,values.name,values.description);
      if (mode === 'link') return attach(d,id,picker.i,picker.replace);
      return [id];
    }));
}
function listDrafts() {
  dialog('My drafts', `<p>Drafts are saved in this browser. Download a JSON copy to keep or move a network.</p>
    <div class="draft-list">${drafts.map((d,i) => `<div class="row"><button data-open="${i}">
    ${icon(i === active ? 'check' : 'branch')}<span>${esc(title(d))}</span> <small>${d.rules.length} outcomes</small></button>
    ${action('delete-draft','','trash',`class="icon" title="Delete draft" data-index="${i}"`)}</div>`).join('')}</div>
    <div class="actions">${action('new','New draft','plus')}${action('clone','Copy current','copy')}
    ${action('sample','Load example','moon')}${action('import','Import JSON','folder')}</div>`);
}
function share() {
  dialog('Share proposal', `<p>Paste this brief into chat for polishing. Download the editable draft to bring a revision back into Chain Studio.</p>
    <textarea readonly id="brief" aria-label="Proposal">${esc(Chain.proposal(current()))}</textarea>
    <div class="actions">${action('copy','Copy proposal','copy','class="primary"')}${action('download','Download JSON','save')}${action('import','Import JSON','folder')}</div>`);
}
function download() {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([JSON.stringify(current(),null,2)], {type:'application/json'}));
  link.download = title(current()).replace(/[<>:"/\\|?*]/g,'-') + '.network.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 10000);
}
$('#file').onchange = async e => {
  const file = e.target.files[0];
  if (!file) return;
  e.target.value = '';
  try {
    if (file.size > 10000000) throw Error('Choose a JSON draft under 10 MB.');
    const draft = Chain.validate(JSON.parse(await file.text()));
    newDraft(draft);
    toast('Imported as a new draft');
  } catch(err) {
    dialog('Could not import draft', '<p>' + esc(err.message) + '</p>' + action('import','Choose another file','folder'));
  }
};


// Preview makes a fresh decision only after the user supplies the latest outcome.
let route = [], pending;
function preview() {
  const id = route.at(-1), list = rulesFor(current(),id);
  const choices = list.map((r,i)=>`<button class="option" data-test="${i}"><span>${esc(r.when)}</span>${icon('right')}</button>`).join('');
  dialog('Test a roll',`<div class="story">${picture(id,true)}<small>${route.map(k=>esc(info(k).name)).join(' → ')}</small>
    <h2>${esc(info(id).name)}</h2><p>${esc(info(id).description)}</p></div>
    <p>${list.length ? 'The event has ended. What happened?' : 'No outcomes configured. This encounter ends here.'}</p>
    ${choices}<div class="actions">${action('preview','Restart','loop')}${action('cancel','Done','check')}</div>`);
}
function testOutcome(i) {
  const r = rulesFor(current(),route.at(-1))[i];
  pending = {r};
  const toggles = r.choices.map((c,j)=>{
    const repeated = route.includes(c.target);
    return `<label class="available"><input type="checkbox" data-available="${j}" ${repeated?'disabled':'checked'}>
      <span>${esc(info(c.target).name)}<small>${esc(repeated?'Already played':c.condition || 'Available')}</small></span>${c.chance}%</label>`;
  }).join('');
  dialog(r.when,`<p>Check the effects that are available now. Unchecked chances end quietly.</p>
    ${toggles}<p id="quiet"></p><div class="actions">${action('roll','Roll 1–100','dice','class="primary"')}${action('back','Back','undo')}</div>
    <div id="result" aria-live="polite"></div>`);
  const update = () => {
    const inputs = $$('[data-available]');
    pending.available = inputs.map(input=>input.checked);
    $('#quiet').textContent = (100 - r.choices.reduce((sum,c,j)=>sum+(pending.available[j]?c.chance:0),0)) + '% chance of a quiet ending';
    $('#result').innerHTML = '';
    pending.choice = null;
  };
  $$('[data-available]').forEach(input=>input.onchange=update);
  update();
}
function roll() {
  const ticket = Math.floor(Math.random()*100)+1;
  const c = Chain.roll(pending.r,pending.available,ticket);
  pending.choice = c;
  $('#result').innerHTML = `<h2>Rolled ${ticket} · ${c ? esc(info(c.target).name) : 'Quiet ending'}</h2>
    ${c ? `<p>Wait ${c.delay}s. ${esc(c.notes || info(c.target).description)}</p>
    ${action('continue','Continue','arrow')}` : '<p>This encounter ends here.</p>'}`;
}
function help() {
  dialog('How follow-ups work',`<p>Pick an event in the library. The game keeps its normal trigger and odds. The displayed defaults are for reference.</p>
    <p>Name the outcomes of that event. Drag a slider or type a percentage on each follow-up card. Other chances stay fixed. A single roll selects at most one. Unused odds, failed conditions and repeated events end quietly.</p>
    <p>Use the arrow beside a follow-up to edit that event’s own outcomes. All incoming links share those rules. Network shows every source in the draft.</p>
    <p>Test roll lets you supply the player’s reaction and availability at each decision. It does not simulate Minecraft terrain or detect real player behavior.</p>
    <p>Drag the background to pan and scroll to zoom. Use Share proposal for a chat brief or JSON backup. These are proposals and require separate implementation.</p>`);
}
let deleting;
const actions = {
  new() { form('New draft',textField('name','Draft name','Untitled network',80) +
      '<label>First event to edit<select id="first">' + [...events.values()].map(e=>
        `<option value="${e.id}" ${source===e.id?'selected':''}>${esc(e.name)}</option>`).join('') + '</select></label>',
      ({name})=>{
        const d = Chain.blank();
        d.name = name;
        Chain.initialize(d,$('#first').value);
        newDraft(d);
      }); },
  clone() { newDraft({...structuredClone(current()),name: (title(current()).slice(0,72) + ' (copy)')}); },
  sample() { newDraft(Chain.sample()); },
  drafts: listDrafts,
  'delete-draft'(b) {
    deleting = +b.dataset.index;
    dialog('Delete draft?', '<p>' + esc(title(drafts[deleting])) + ' will be removed from this browser. This cannot be undone.</p>' +
      action('drafts','Cancel') + action('confirm-delete','Delete draft','trash','class="danger"'));
  },
  'confirm-delete'() {
    drafts.splice(deleting,1);
    if (!drafts.length) drafts.push(Chain.blank());
    switchDraft(deleting < active ? active - 1 : Math.min(active,drafts.length-1));
  },
  cancel() { modal.close(); },
  undo() { historyStep(undo,redo); }, redo() { historyStep(redo,undo); },
  in() { scale(zoom*1.15); }, out() { scale(zoom/1.15); }, scale() { scale(1); }, fit() { graph(true); },

  settings() {
    form('Draft details',textField('name','Draft name',current().name,80) +
      textField('idea','Design notes',current().idea,350000),values=>edit(d=>{
        Object.assign(d,values);
        return [source,row,col];
      }));
  },
  map() { overview = !overview; panel(''); graph(true); },
  library() { panel('left'); }, inspect() { panel('right'); }, 'close-panel'() { panel(''); },
  custom() { custom('new'); }, 'custom-link'() { custom('link'); }, rename() { custom('rename'); },
  start() { edit(d=>{ Chain.initialize(d,source); return [source,0]; }); },
  outcome() {
    form('Add outcome',textField('when','What happened?', '',180,'Player investigates'),({when})=>edit(d=>{
      Chain.addOutcome(d,source,when);
      return [source,rulesFor(d,source).length-1];
    }));
  },
  next() {focusEvent(link().target);},
  replace() { pick(row,true); },
  remove() {
    if (!outcome()) return;
    if (link()) return edit(d=>{rulesFor(d,source)[row].choices.splice(col,1); return [source,row];});
    dialog('Remove outcome?', '<p>This also removes its follow-up choices. Other outcomes stay unchanged.</p>' +
      action('prune','Remove outcome','trash','class="danger"'));
  },
  prune() { edit(d=>{ d.rules.splice(current().rules.indexOf(outcome()),1); return [source]; }); },
  preview() {route=[source];preview();}, back:preview, roll,
  continue() { route.push(pending.choice.target); preview(); },
  share, help, download,
  import() { $('#file').click(); },
  async copy(b) {
    const brief = $('#brief');
    try { await navigator.clipboard.writeText(brief.value); }
    catch {
      brief.select();
      if (!document.execCommand('copy')) { b.textContent = 'Press Ctrl+C'; return; }
    }
    b.innerHTML = icon('check') + 'Copied';
  }
};


document.addEventListener('click', e=>{
  const b = e.target.closest('button');
  if (!b) return;
  const data = b.dataset;
  if (data.action) actions[data.action](b);
  else if ('open' in data) switchDraft(+data.open);
  else if (data.event) {
    if (modal.open) edit(d=>attach(d,data.event,picker.i,picker.replace));
    else focusEvent(data.event);
  } else if ('add' in data) pick(+data.add);
  else if ('rule' in data) select(+data.rule,+(data.pick ?? -1));
  else if ('test' in data) testOutcome(+data.test);
  else if (data.jump) focusEvent(data.jump,+data.index);
  else if (data.source) {
    if (b.classList.contains('source')) select(-1,-1);
    else focusEvent(data.source);
  }
});
document.addEventListener('keydown', e => {
  if (modal.open || e.target.matches('input,textarea') || e.altKey) return;
  const key = e.key.toLowerCase();
  if (e.ctrlKey || e.metaKey) {
    if (!['z','y'].includes(key)) return;
    e.preventDefault();
    if (key === 'y' || e.shiftKey) actions.redo(); else actions.undo();
  } else if (key === '/') {
    e.preventDefault();
    panel('left');
    $('#search').focus();
  } else if (key === 'escape') panel('');
  else if (key === 'delete') actions.remove();
});
modal.addEventListener('click', e => {
  if (e.target !== modal) return;
  const rect = modal.getBoundingClientRect();
  if (e.clientX < rect.left || e.clientX > rect.right || e.clientY < rect.top || e.clientY > rect.bottom) modal.close();
});

let drag;
document.addEventListener('dragstart',e=>{
  const b = e.target.closest('[draggable=true]');
  if (!b) return;
  drag = b.dataset.event;
  e.dataTransfer.effectAllowed = 'copy';
  e.dataTransfer.setData('text/plain',drag);
});
function clearDrop() { $('.drop')?.classList.remove('drop'); }
document.addEventListener('dragend',()=>{drag=null; clearDrop();});
view.ondragover = e=>{
  if (!drag) return;
  const b = e.target.closest('[data-drop]');
  clearDrop();
  if (b) {b.classList.add('drop'); e.preventDefault();}
};
view.ondrop = e=>{
  clearDrop();
  const b = e.target.closest('[data-drop]');
  if (!drag || !b) return;
  e.preventDefault();
  edit(d=>attach(d,drag,+b.dataset.drop,false));
  drag=null;
};
view.onwheel = e => {
  e.preventDefault();
  const rect = view.getBoundingClientRect();
  scale(zoom * Math.exp(-e.deltaY * .001),e.clientX-rect.left,e.clientY-rect.top);
};
view.onpointerdown = e => {
  if (e.target.closest('button,.odds') || e.button !== 0) return;
  panel('');
  const dx = e.clientX - offsetX, dy = e.clientY - offsetY;
  view.setPointerCapture(e.pointerId);
  view.onpointermove = event => {
    autoFit = false;
    offsetX = event.clientX - dx;
    offsetY = event.clientY - dy;
    transform();
  };
};
view.onlostpointercapture = () => view.onpointermove = null;
new ResizeObserver(() => graph()).observe(view);
render();
