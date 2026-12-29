'use strict';

const $ = selector => document.querySelector(selector);
const $$ = selector => [...document.querySelectorAll(selector)];
const {events, children, find, label, condition} = Chain;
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
  sign:'M2 5h20v11H2zM12 16v6m-5-12h10', box:'M12 2 2 7v10l10 5 10-5V7zM2 7l10 5 10-5M12 12v10',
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

const storageKey = 'night-signals.chain-studio.v1';
let drafts = [Chain.sample()], active = 0, selected = 2, undo = [], redo = [];
let storageBlocked = false;
try {
  const saved = JSON.parse(localStorage.getItem(storageKey));
  if (saved) {
    if (!Array.isArray(saved.drafts) || !Number.isInteger(saved.active) || !saved.drafts[saved.active])
      throw Error('Invalid saved data.');
    drafts = saved.drafts.map(Chain.validate);
    active = saved.active;
    selected = drafts[active].nodes[0]?.id || 0;
  }
} catch { storageBlocked = true; }
const current = () => drafts[active];
const get = id => find(current(), id);
const next = id => children(current(), id);
const title = d => d.name.trim() || 'Untitled chain';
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
      localStorage.setItem(storageKey, JSON.stringify({drafts, active}));
      ok = true;
    }
  } catch { /* Keep the in-memory draft exportable. */ }
  $('#status').innerHTML = ok ? icon('check', 15) + 'Saved locally' : 'Unsaved · export JSON';
  $('#status').classList.toggle('warning', !ok);
  $('[data-action=undo]').disabled = !undo.length;
  $('[data-action=redo]').disabled = !redo.length;
  $('[data-action=preview]').disabled = !current().nodes.length;
}
const snapshot = () => ({draft: structuredClone(current()), selected});
function checkpoint() {
  undo.push(snapshot());
  if (undo.length > 80) undo.shift();
  redo = [];
}
function historyStep(from, to) {
  if (!from.length) return;
  to.push(snapshot());
  const state = from.pop();
  drafts[active] = state.draft;
  selected = state.selected;
  render(true);
}
function switchDraft(i) {
  active = i;
  selected = current().nodes[0]?.id || 0;
  undo = [];
  redo = [];
  modal.close();
  render(true);
}
function newDraft(draft) {
  drafts.push(draft);
  switchDraft(drafts.length - 1);
}

function library(query = '', picking = false) {
  const q = query.trim().toLowerCase();
  let result = '';
  for (const [group, color, list] of Chain.categories) {
    const matches = list.filter(([id, name]) => (picking || id !== 'custom') &&
      [id, name, group].some(s => s.toLowerCase().includes(q)));
    if (!matches.length) continue;
    result += `<details open class="${color}"><summary>${group}${icon('down', 14)}</summary>`;
    for (const [id, name, glyph, desc] of matches)
      result += `<button data-type="${id}" draggable="${!picking}" title="${esc(desc)}">
        <i>${icon(glyph, 18)}</i>${name}<span class="grow"></span>${icon('plus', 15)}</button>`;
    result += '</details>';
  }
  return result || '<p class="empty">No matching events</p>';
}
$('#count').textContent = events.size - 1;
$('#events').innerHTML = library();
$('#search').oninput = e => $('#events').innerHTML = library(e.target.value);

// Layout reserves one column per leaf. All branches flow down from their parent.
let zoom = 1, offsetX = 0, offsetY = 0, autoFit = true, positions = new Map();
const column = 262, cardW = 224, cardH = 80;
function graph(fit = false) {
  const d = current();
  let leaves = 0, depth = 0;
  positions = new Map();
  function visit(id, level) {
    const kids = next(id).map(n => visit(n.id, level + 1));
    const x = kids.length ? (kids[0].x + kids.at(-1).x) / 2 : ++leaves * column - column / 2;
    depth = Math.max(depth, level);
    const pos = {x, y: level ? 100 + (level - 1) * 162 : 22, bottom: level ? 100 + (level - 1) * 162 + cardH : 44};
    positions.set(id, pos);
    return pos;
  }
  const start = visit(0, 0);
  const width = column * leaves, height = depth ? 100 + (depth - 1) * 162 + cardH + 52 : 155;
  let lines = '', cards = '';
  for (const n of d.nodes) {
    const p = positions.get(n.parent), pos = positions.get(n.id), e = events.get(n.type);
    const y = p.bottom + 27, dx = pos.x - p.x, dir = Math.sign(dx);
    const branch = next(n.parent).length > 1 || n.when.trim();
    const link = dx ? `V${y-12}q0 12 ${12*dir} 12H${pos.x-12*dir}q${12*dir} 0 ${12*dir} 12` : '';
    lines += `<path d="M${p.x} ${p.bottom}${link}V${pos.y}"/>`;
    if (branch) cards += `<button data-select="${n.id}" class="condition" style="left:${pos.x}px;top:${pos.y-27}px" title="${esc(condition(d,n))}">${esc(condition(d,n))}</button>`;
    cards += `<button draggable="true" data-select="${n.id}" data-target="${n.id}" class="card ${e.color} ${selected === n.id ? 'chosen' : ''}"
        style="left:${pos.x-cardW/2}px;top:${pos.y}px" title="${esc(n.notes || e.description)}">
        ${picture(n.type)}<span class="body"><strong>${esc(label(n))}</strong>
        <span class="stats">${icon('clock',14)}${n.delay}s <b></b>${icon('dice',14)}${n.chance}%</span></span></button>`;
  }
  for (const [id, pos] of positions) {
    if (get(id)?.type === 'quiet' || (!id && next(0).length)) continue;
    const hasNext = next(id).length;
    cards += `<button class="add" data-add="${id}" style="left:${pos.x}px;top:${pos.bottom+(hasNext ? 17 : 30)}px" title="Add after this step">${icon('plus', 16)}</button>`;
    if (!hasNext) lines += `<path d="M${pos.x} ${pos.bottom}v30"/>`;
  }
  tree.style.width = width + 'px';
  tree.style.height = height + 'px';
  tree.innerHTML = `<svg class="links" width="${width}" height="${height}">${lines}</svg>
    <button data-select="0" data-target="0" title="${esc(d.trigger)}" class="trigger ${!selected ? 'chosen' : ''}" style="left:${start.x}px">${icon('bolt')}<span>${esc(d.trigger.trim() || 'Set trigger')}</span></button>
    ${cards}${depth ? '' : '<p class="emptyStart">Choose your first event</p>'}`;
  paint(tree);
  $('#name').innerHTML = `<strong>${esc(title(d))}${icon('pen',15)}</strong><small>${d.nodes.length} step${d.nodes.length === 1 ? '' : 's'} · ${leaves} path${leaves === 1 ? '' : 's'}</small>`;
  if (fit || autoFit) {
    zoom = Math.min(1.12, (view.clientWidth - 10) / width, (view.clientHeight - 20) / height);
    zoom = Math.max(.3, zoom);
    offsetX = (view.clientWidth - width * zoom) / 2;
    offsetY = Math.max(6, (view.clientHeight - height * zoom) / 2);
    autoFit = true;
    if (fit && (width * zoom > view.clientWidth || height * zoom > view.clientHeight)) reveal();
  }
  transform();
}
function reveal() {
  const p = positions.get(selected);
  if (!p) return;
  const x = offsetX + p.x * zoom, y = offsetY + p.y * zoom;
  if (x - 115 * zoom < 0 || x + 115 * zoom > view.clientWidth) offsetX = view.clientWidth / 2 - p.x * zoom;
  if (y < 0 || y + 85 * zoom > view.clientHeight) offsetY = view.clientHeight / 2 - p.y * zoom;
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

function textField(key, caption, value, max, placeholder, id = selected) {
  const attrs = `data-id="${id}" data-field="${key}" maxlength="${max}" placeholder="${esc(placeholder)}"`;
  return `<label>${caption}${max > 120 ? `<textarea ${attrs}>${esc(value)}</textarea>` : `<input ${attrs} value="${esc(value)}">`}</label>`;
}
function numberField(key, caption, value, max, unit) {
  return `<label>${caption}<span class="number"><input type="number" min="0" max="${max}" value="${value}" data-id="${selected}" data-field="${key}"><span>${unit}</span></span></label>`;
}
function details() {
  const d = current(), n = get(selected), e = n && events.get(n.type), kids = next(selected);
  let content = `<div class="row"><h2>${n ? 'Event details' : 'Chain details'}</h2><span class="grow"></span>
    ${n ? tool('duplicate','copy','Duplicate step') + tool('remove','trash','Remove step') : ''}
    ${tool('close-panel','close','Close panel')}</div>`;
  if (n) {
    content += `<div class="scene ${e.color}">${picture(n.type,true)}<span>${icon(e.icon,15)}${e.group}</span></div>
      <button class="choose" data-action="replace">${esc(e.name)}${icon('down')}</button>
      <p class="desc">${e.scope !== 'Private' ? '<strong>' + e.scope + ' · </strong>' : ''}${e.description}</p>`;
    if (n.type === 'custom' || n.title) content += textField('title','Event name',n.title,80,'Describe your idea');
    const whenField = textField('when','Path condition',n.when,120,'When does this happen?');
    content += next(n.parent).length > 1 || n.when ? whenField :
      '<details class="when"><summary>Add condition' + icon('down',14) + '</summary>' + whenField + '</details>';
    content += `<div class="pair">${numberField('delay','Delay',n.delay,86400,'sec')}${numberField('chance','Chance',n.chance,100,'%')}</div>
      ${textField('notes','Design notes',n.notes,3000,'What should the player experience?')}`;
  } else {
    content += textField('name','Chain name',d.name,80,'Untitled chain') +
      textField('trigger','Start trigger',d.trigger,120,'At night, after closing a door…') +
      textField('idea','Your premise',d.idea,3000,'What do you want the player to feel?');
    content += '<p class="desc">This is a design draft. The editor never runs commands or changes your world.</p>';
  }
  if (n?.type !== 'quiet') {
    content += `<div class="branches"><div class="row"><h3>Next steps</h3><span class="badge">${kids.length}</span></div>`;
    for (const child of kids) {
      const event = events.get(child.type);
      content += `<button data-select="${child.id}" class="child ${event.color}"><i>${icon(event.icon)}</i>
        <span><strong>${esc(label(child))}</strong><small>${esc(condition(d,child))}</small></span>${icon('right',15)}</button>`;
    }
    content += action('branch',kids.length ? 'Add branch' : 'Add step',kids.length ? 'branch' : 'plus','class="wide"') + '</div>';
  }
  inspector.innerHTML = content;
  inspector.scrollTop = 0;
  paint(inspector);
}
function render(fit = false) {
  graph(fit);
  details();
  save();
}
function panel(side) { document.body.dataset.panel = side; }
function select(id, open = true) {
  selected = id;
  if (open) panel('right');
  graph();
  reveal();
  transform();
  details();
}
inspector.addEventListener('input', e => {
  const input = e.target;
  const field = input.dataset.field;
  if (!field) return;
  if (!input.dataset.edited) {
    checkpoint();
    input.dataset.edited = 'yes';
  }
  const node = get(+input.dataset.id) || current();
  node[field] = input.type === 'number' ? Math.min(+input.max, Math.max(0, Math.round(Number(input.value)))) : input.value;
  graph();
  save();
});
inspector.addEventListener('focusout', e => {
  const input = e.target;
  if (!input.dataset.field) return;
  delete input.dataset.edited;
  if (input.type === 'number') input.value = (get(+input.dataset.id) || {})[input.dataset.field] ?? input.value;
});

function dialog(titleText, body) {
  modal.innerHTML = `<div class="row"><h2 id="dialog-title">${esc(titleText)}</h2><span class="grow"></span>${tool('cancel','close','Close')}</div>` + body;
  if (!modal.open) modal.showModal();
  modal.scrollTop = 0;
  paint(modal);
}
let picker;
function pick(parent, mode) {
  picker = {parent, mode};
  const choices = mode === 'add' && next(parent).length ? `<div class="modes">
    ${action('insert','Insert before next','plus','class="active"')}${action('fork','New branch','branch')}</div>` : '';
  if (choices) picker.mode = 'insert';
  dialog(mode === 'replace' ? 'Change event' : mode === 'branch' ? 'Add a branch' : 'Add an event',
    `${choices}<input id="filter" placeholder="Search events" aria-label="Find an event">
    <div class="picker">${library('', true)}</div>`);
  $('#filter').oninput = e => $('.picker').innerHTML = library(e.target.value,true);
  $('#filter').focus();
}
function edit(change) {
  const d = structuredClone(current());
  try {
    const id = change(d);
    Chain.validate(d);
    checkpoint();
    drafts[active] = d;
    selected = id;
    modal.close();
    panel('right');
    render(true);
    if (get(selected)?.type === 'custom') $('[data-field=title]').focus();
  } catch (err) {
    if (modal.open) {
      let warning = modal.querySelector('.warning');
      if (!warning) {
        warning = document.createElement('p');
        warning.className = 'warning';
        modal.firstElementChild.after(warning);
      }
      warning.textContent = err.message;
    } else toast(err.message);
  }
}
function choose(type, parent, mode) {
  if (mode !== 'replace' && get(parent)?.type === 'quiet') {
    toast('Select an earlier step to add a branch, or change the ending.');
    return;
  }
  edit(d => {
    if (mode === 'replace') {
      const n = find(d, parent);
      if (type === 'quiet' && children(d,parent).length) throw Error('Only the last step can be a quiet ending.');
      if (n.type !== type) { n.type = type; n.title = ''; }
      return parent;
    }
    return Chain.add(d,parent,type,mode === 'insert').id;
  });
}
function listDrafts() {
  dialog('My chains', `<p>Drafts are saved in this browser. Download a JSON copy to keep or move a chain.</p>
    <div class="draft-list">${drafts.map((d,i) => `<div class="row"><button data-open="${i}">
    ${icon(i === active ? 'check' : 'branch')}<span>${esc(title(d))}</span> <small>${d.nodes.length} steps</small></button>
    ${action('delete-draft','','trash',`class="icon" title="Delete draft" data-index="${i}"`)}</div>`).join('')}</div>
    <div class="actions">${action('new','New chain','plus')}${action('clone','Copy current','copy')}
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
  link.download = title(current()).replace(/[<>:"/\\|?*]/g,'-') + '.chain.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 10000);
}
$('#file').onchange = async e => {
  const file = e.target.files[0];
  if (!file) return;
  e.target.value = '';
  try {
    if (file.size > 2000000) throw Error('Choose a JSON draft under 2 MB.');
    const draft = Chain.validate(JSON.parse(await file.text()));
    newDraft(draft);
    toast('Imported as a new draft');
  } catch(err) {
    dialog('Could not import draft', '<p>' + esc(err.message) + '</p>' + action('import','Choose another file','folder'));
  }
};

let route = [];
function preview() {
  const id = route.at(-1) || 0, n = get(id), e = n && events.get(n.type);
  const time = route.reduce((sum,i) => sum + get(i).delay,0);
  const kids = next(id);
  const options = kids.map(k => `<button class="option" data-follow="${k.id}" ${k.chance === 0 ? 'disabled' : ''}>
    <span>${esc(condition(current(),k))} ${icon('arrow',15)} ${esc(label(k))}</span><small>+${k.delay}s · ${k.chance}%</small></button>`).join('');
  dialog('Preview · ' + title(current()), `<div class="story">${picture(n?.type || 'start', true)}
    <small>${n ? 'Step ' + route.length : 'Trigger'} · ${time}s total delay</small>
    <h2>${esc(n ? label(n) : current().trigger || 'Start')}</h2>
    <p>${esc(n ? n.notes || e.description : current().idea || 'Choose how the chain begins.')}</p></div>
    ${kids.length ? '<p>Choose a path to preview a successful roll.</p>' + options : '<p>End of this path</p>'}
    ${kids.some(k => k.chance < 100) ? '<p>A missed roll ends this path quietly.</p>' : ''}
    <div class="actions">${action('back','Back','undo',!id ? 'disabled':'')}${action('preview','Restart','loop')}${action('cancel','Done','check')}</div>`);
}
function help() {
  dialog('Using Chain Studio', `<p>Click the title or trigger to edit your premise. Select a step to set its delay, chance, notes and incoming path condition.</p>
    <p>Click a library event to add it after the selection, or drag it onto a parent. Adding to a step that already has a successor creates a branch. Use the + below a card to insert between steps.</p>
    <p>Drag a card onto another to move its entire branch. Drag empty space to pan, scroll to zoom and use Fit to recenter.</p>
    <p>Preview walks through the story. Delays start after the previous step ends. A missed roll ends that path. Conditions are your design notes and you decide which path applies.</p>
    <p>Share proposal copies a brief for chat or saves JSON. This is a planning tool. Custom chains require separate mod work.</p>`);
}

let deleting;
const actions = {
  new() { newDraft(Chain.blank()); panel('right'); $('[data-field=name]').select(); },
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
  settings() { select(0); $('[data-field=name]').select(); },
  library() { panel('left'); }, inspect() { panel('right'); }, 'close-panel'() { panel(''); },
  replace() { pick(selected, 'replace'); }, branch() { pick(selected,'branch'); },
  insert() { picker.mode = 'insert'; }, fork() { picker.mode = 'branch'; },
  duplicate() {
    edit(d => {
      const n = find(d, selected);
      const copy = Chain.add(d,n.type === 'quiet' ? n.parent : selected,n.type,n.type !== 'quiet');
      Object.assign(copy,{title:n.title, notes:n.notes, delay:n.delay, chance:n.chance});
      return copy.id;
    });
  },
  remove() {
    if (!selected) return;
    if (!next(selected).length) return actions.detach();
    dialog('Remove ' + label(get(selected)) + '?','<p>Keep the following steps by connecting them to the previous step, or remove the whole branch.</p><div class="actions">' +
      action('detach','Remove step only') + action('prune','Remove branch','trash','class="danger"') + '</div>');
  },
  detach() { const parent = get(selected).parent; edit(d => {Chain.remove(d,selected,false); return parent;}); },
  prune() { const parent = get(selected).parent; edit(d => {Chain.remove(d,selected,true); return parent;}); },
  preview() { route = []; preview(); }, back() { route.pop(); preview(); },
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

document.addEventListener('click', e => {
  const b = e.target.closest('button');
  if (!b) return;
  const data = b.dataset;
  if (data.action) {
    if (b.closest('.modes')) {
      $('.modes .active').classList.remove('active');
      b.classList.add('active');
    }
    actions[data.action](b);
  } else if ('open' in data) switchDraft(+data.open);
  else if ('select' in data) select(+data.select);
  else if ('add' in data) pick(+data.add,'add');
  else if ('follow' in data) { route.push(+data.follow); preview(); }
  else if (data.type) {
    if (modal.open) choose(data.type, picker.parent, picker.mode);
    else choose(data.type, selected, 'branch');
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
document.addEventListener('dragstart', e => {
  const b = e.target.closest('[draggable=true]');
  if (!b) return;
  drag = b.dataset;
  e.dataTransfer.effectAllowed = drag.type ? 'copy' : 'move';
  e.dataTransfer.setData('text/plain',drag.type || drag.select);
});
function clearDrop() { $('.drop')?.classList.remove('drop'); }
document.addEventListener('dragend', () => { drag = null; clearDrop(); });
view.ondragover = e => {
  if (!drag) return;
  const target = e.target.closest('[data-target]');
  clearDrop();
  if (!target) return;
  target.classList.add('drop');
  e.preventDefault();
};
view.ondrop = e => {
  clearDrop();
  const target = e.target.closest('[data-target]');
  if (!drag || !target) return;
  e.preventDefault();
  const parent = +target.dataset.target;
  if (drag.type) choose(drag.type,parent,'branch');
  else {
    const id = +drag.select;
    edit(d => { Chain.move(d,id,parent); return id; });
  }
  drag = null;
};
view.onwheel = e => {
  e.preventDefault();
  const rect = view.getBoundingClientRect();
  scale(zoom * Math.exp(-e.deltaY * .001),e.clientX-rect.left,e.clientY-rect.top);
};
view.onpointerdown = e => {
  if (e.target.closest('button') || e.button !== 0) return;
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
render(true);
