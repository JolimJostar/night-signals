'use strict';

// Only data and follow-up rules live here. No mod commands are executed.
const Chain = (() => {
  const categories = [
    ['Sounds', 'blue', [
      ['steps', 'Walking footsteps', 'steps', 'A walk follows a fixed path nearby.'],
      ['sprint', 'Sprinting footsteps', 'steps', 'Fast footsteps close in from behind as the player moves or turns.'],
      ['mimic', 'Mimic steps', 'wave', 'Echo the player’s real walking rhythm.'],
      ['mining', 'Phantom mining', 'pick', 'A hidden miner works behind solid rock.'],
      ['splash', 'Water splash', 'drop', 'A disturbance breaks the surface of open water.'],
      ['legacy_sound', 'Custom sound', 'volume', 'Play a sound from the configured list.']
    ]],
    ['Apparitions', 'purple', [
      ['watcher', 'Watcher', 'eye', 'A figure emerges from cover and retreats when noticed.'],
      ['starer', 'Starer', 'person', 'A distant figure appears with a visible name.'],
      ['random_starer', 'Random starer', 'dice', 'Choose a figure from eligible profiles.'],
      ['copy', 'Player double', 'users', 'A watcher wears the player’s appearance.'],
      ['jumpscare', 'Jumpscare', 'skull', 'A brief particle mask, sound cue or both.']
    ]],
    ['Hauntings', 'amber', [
      ['chest', 'Chest lid', 'chest', 'A nearby lid opens and closes for one viewer.'],
      ['stuck_door', 'Stuck door', 'door', 'An eligible door briefly resists the viewer’s attempts to open it.'],
      ['stare', 'The Stare', 'eye', 'Nearby mobs turn together to face the viewer.', 'Shared mobs'],
      ['door_reopen', 'Door reopens', 'door', 'A real door opens after being closed.', 'Shared door']
    ]],
    ['Visitors', 'mint', [
      ['tab_join', 'Phantom join', 'users', 'An offline name appears in the player list.'],
      ['visitor', 'Visitor', 'person', 'A fictional player joins and may speak.'],
      ['void_loop', 'Void loop', 'loop', 'Void death notices speed up before a departure.'],
      ['wrong_dimension', 'Wrong dimension', 'box', 'A visitor earns impossible advancements and leaves.'],
      ['reconnect', 'Reconnect', 'loop', 'A visitor disconnects and returns repeatedly.'],
      ['other_you', 'The other you', 'users', 'Private messages and a matching figure where cover permits.'],
      ['last_message', 'Last message', 'message', 'A visitor repeats a greeting after leaving.']
    ]],
    ['World & travel', 'rose', [
      ['lightning', 'Lightning', 'bolt', 'A cosmetic flash without a world entity.', 'Nearby viewers'],
      ['long_night', 'Long night', 'moon', 'Pause the shared Overworld clock.', 'Shared clock'],
      ['backrooms', 'Backrooms', 'door', 'Travel to a room or level with a way back.', 'Travel'],
      ['bedrock', 'Bedrock platform', 'box', 'Move the player to a safely placed platform.', 'Build & travel'],
      ['dungeon', 'Dungeon', 'chest', 'Place a dungeon in verified empty space and move the player inside.', 'Build & travel']
    ]]
  ];
  const events = new Map();
  for (const [group, color, list] of categories) {
    for (const [id, name, icon, description, scope = 'Private'] of list)
      events.set(id, {id, name, icon, description, scope, group, color});
  }
  // Informational defaults from docs/events.md. These never participate in follow-up odds.
  const perTick = {steps:500000, sprint:500000, mimic:720000, mining:500000, splash:1000000,
    watcher:120000, starer:420000, random_starer:420000, jumpscare:1080000,
    chest:72000, stare:720000, tab_join:720000, visitor:720000, lightning:1800000,
    void_loop:4320000, wrong_dimension:4320000, reconnect:4320000, other_you:4320000, last_message:4320000};
  const otherTriggers = {stuck_door:'Door use', door_reopen:'Door closed', dungeon:'Login',
    bedrock:'Login · off by default', long_night:'Midnight', legacy_sound:'Command', copy:'Command', backrooms:'Command'};
  function trigger(id) {
    return perTick[id] ? '1 in ' + perTick[id].toLocaleString('en-US') + ' per eligible tick'
      : otherTriggers[id] || 'Custom event';
  }
  const suggestions = {
    mimic:['Player discovers the mimic', 'Mimic shrieks undiscovered'],
    steps:['Player investigates', 'Footsteps fade'],
    sprint:['Player turns around', 'Sprint ends'],
    watcher:['Player approaches', 'Player keeps their distance'],
    mining:['Player investigates', 'Player keeps moving'],
    visitor:['Player replies', 'No reply'],
    stuck_door:['Player tries again', 'Player walks away'],
    stare:['Player follows their gaze', 'Player ignores the mobs']
  };
  const blank = () => ({format:'night-signals-followups/2',name:'Untitled network',idea:'',custom:[],rules:[]});
  const event = (d,id) => events.get(id) || d.custom.find(e => e.id === id);
  const rulesFor = (d,id) => d.rules.filter(r => r.source === id);
  const remaining = r => 100 - r.choices.reduce((sum,c) => sum + c.chance,0);
  const choice = (target,chance,delay = 0,condition = '',notes = '') => ({target,chance,delay,condition,notes});
  function custom(d,name,description = '') {
    let i = 1;
    while (event(d,'idea-'+i)) i++;
    const e = {id:'idea-'+i,name,description};
    d.custom.push(e);
    return e.id;
  }
  function addOutcome(d,source,when) {
    const rule = {source,when,choices:[]};
    d.rules.push(rule);
    return rule;
  }
  function initialize(d,source) {
    if (rulesFor(d,source).length) return;
    for (const when of suggestions[source] || ['Event completes']) addOutcome(d,source,when);
  }
  function addChoice(rule,target) {
    const available = remaining(rule);
    if (available <= 0) throw Error('Lower another chance first. This outcome already uses 100%.');
    const c = choice(target,Math.min(25,available));
    rule.choices.push(c);
    return c;
  }
  // Draw from the quiet share only. Other follow-ups keep their exact odds.
  function setChance(rule,index,value) {
    if (!Number.isFinite(value)) throw Error('Enter a numeric percentage.');
    const c = rule.choices[index];
    c.chance = Math.max(0,Math.min(c.chance + remaining(rule),Math.round(value)));
    return c.chance;
  }
  function sample() {
    const d = blank();
    d.name = 'Cave echoes';
    d.idea = 'Let the player’s reaction to the mimic decide which effects can follow. Keep some encounters quiet.';
    initialize(d,'mimic');
    const [found,missed] = d.rules;
    found.choices.push(choice('watcher',20,12,'Cover nearby','A figure briefly emerges from cover along the player’s route.'));
    missed.choices.push(choice('mining',25,8,'In a cave','After the shriek fades, a pickaxe starts up behind solid rock.'),
      choice('steps',10,15,'','A few walking steps sound nearby.'));
    addOutcome(d,'mining','Player investigates').choices.push(choice('watcher',15,10,'Cover nearby'));
    return d;
  }

  // Fixed slices of a single roll. Ineligible slices become silence, never a reroll.
  function roll(rule, available, ticket) {
    if (!Number.isInteger(ticket) || ticket < 1 || ticket > 100) throw Error('Expected a roll from 1 to 100.');
    for (const [i,c] of rule.choices.entries()) {
      ticket -= c.chance;
      if (ticket <= 0) return available[i] ? c : null;
    }
    return null;
  }

  function validate(d) {
    if (d?.format === 'night-signals-chain/1') return validate(convert(d));
    const str = (s,n) => typeof s === 'string' && s.length <= n;
    const int = (v,n) => Number.isInteger(v) && v >= 0 && v <= n;
    if (d?.format !== blank().format || !str(d.name,80) || !str(d.idea,350000) ||
        !Array.isArray(d.custom) || d.custom.length > 100 || !Array.isArray(d.rules) || d.rules.length > 200)
      throw Error('Expected a Chain Studio network with up to 200 outcomes and 100 custom events.');
    const ids = new Set(events.keys());
    for (const e of d.custom) {
      if (!e || !str(e.id,16) || !/^idea-[1-9][0-9]*$/.test(e.id) || ids.has(e.id) ||
          !str(e.name,100) || !e.name.trim() || !str(e.description,3000)) throw Error('Invalid custom event.');
      ids.add(e.id);
    }
    const outcomes = new Set();
    let total = 0;
    for (const r of d.rules) {
      if (!r || !ids.has(r.source) || !str(r.when,180) || !r.when.trim() || !Array.isArray(r.choices))
        throw Error('Each outcome needs a source event and a name.');
      const key = r.source + ':' + r.when.trim().toLowerCase();
      if (outcomes.has(key)) throw Error('This event already has an outcome with that name.');
      outcomes.add(key);
      total += r.choices.length;
      if (total > 500) throw Error('A network can contain up to 500 follow-ups.');
      for (const c of r.choices) {
        if (!c || !ids.has(c.target) || !str(c.condition,240) || !str(c.notes,5000) ||
            !int(c.delay,86400) || !int(c.chance,100)) throw Error('Invalid follow-up event, text or timing.');
      }
      if (remaining(r) < 0) throw Error('The chances for one outcome cannot exceed 100%.');
    }
    return d;
  }

  // Import older trees as editable local rules. Keep the original browser data untouched.
  function convert(old) {
    const d = blank();
    const str = (v,max) => typeof v === 'string' && v.length <= max;
    if (!str(old.name,80) || !str(old.trigger,120) || !str(old.idea,3000) ||
        !Array.isArray(old.nodes) || old.nodes.length > 100) throw Error('Invalid earlier draft.');
    d.name = old.name;
    d.idea = [old.idea, 'Earlier trigger — ' + old.trigger].filter(Boolean).join('\n');
    const nodes = new Map();
    const retired = ['head','sign','self_head','random_head'];
    for (const n of old.nodes) {
      if (!n || !Number.isSafeInteger(n.id) || n.id < 1 || nodes.has(n.id) || !Number.isSafeInteger(n.parent) ||
          !str(n.title,80) || !str(n.notes,3000) || !str(n.when,120) ||
          !Number.isInteger(n.chance) || n.chance < 0 || n.chance > 100 ||
          !Number.isInteger(n.delay) || n.delay < 0 || n.delay > 86400) throw Error('Invalid earlier step.');
      let id = n.type;
      if (id === 'custom' || retired.includes(id)) id = custom(d,n.title.trim() ||
        (id === 'custom' ? 'Custom idea' : 'Archived idea ' + n.id),n.notes);
      else if (!events.has(id) && id !== 'quiet') throw Error('Unknown earlier event.');
      nodes.set(n.id,{...n,event:id});
    }
    for (const n of nodes.values()) {
      const seen = new Set();
      for (let p = n; p.parent; ) {
        if (seen.has(p.id)) throw Error('Loop in earlier draft.');
        seen.add(p.id);
        p = nodes.get(p.parent);
        if (!p || p.event === 'quiet') throw Error('Broken link in earlier draft.');
      }
      if (!n.parent) {
        d.idea += '\nEarlier start — ' + (event(d,n.event)?.name || 'Quiet ending') + ' ' +
          [n.when,n.title,n.delay+'s',n.chance+'%',n.notes].filter(Boolean).join(' · ');
        continue;
      }
      const parent = nodes.get(n.parent).event;
      const base = n.when.trim() || 'Event completes';
      let name = base, suffix = 1;
      while (rulesFor(d,parent).some(r=>r.when.toLowerCase() === name.toLowerCase())) name = base + ' (' + (++suffix) + ')';
      const r = addOutcome(d,parent,name);
      if (n.event === 'quiet') d.idea += '\nQuiet ending — ' + [name,n.delay+'s',n.chance+'%',n.notes].join(' · ');
      else r.choices.push(choice(n.event,n.chance,n.delay,'',[n.title,n.notes].filter(Boolean).join('\n')));
    }
    return d;
  }

  function proposal(d) {
    const lines = ['Please polish my Night Signals follow-up rules for Minecraft 26.3. Keep normal event rolls unchanged. Review pacing, outcomes, missing mechanics, privacy and player build safety.',
      '',d.name || 'Untitled network',d.idea,'',
      'After each event actually ends, resolve one matching outcome and roll once. Unmatched outcomes, unavailable choices and unallocated chance end quietly. Never reroll or repeat an event in the same encounter. Recheck conditions after the delay.'];
    for (const e of d.custom) lines.push('Proposed event ' + e.name + ' [' + e.id + '] — ' + e.description);
    for (const id of new Set(d.rules.map(r=>r.source))) {
      lines.push('',event(d,id).name + ' [' + id + ']');
      for (const r of rulesFor(d,id)) {
        lines.push('  When ' + r.when);
        for (const c of r.choices) {
          const e = event(d,c.target);
          lines.push('    ' + c.chance + '% → ' + e.name + ' [' + e.id + ', ' + (e.scope || 'New idea') +
            '] after ' + c.delay + 's' + (c.condition ? ' if ' + c.condition : '') + (c.notes ? ' — ' + c.notes : ''));
        }
        lines.push('    ' + remaining(r) + '% → End quietly');
      }
    }
    return lines.join('\n');
  }
  return {categories,events,perTick,trigger,suggestions,blank,sample,custom,initialize,event,addOutcome,
    addChoice,setChance,rulesFor,remaining,roll,validate,proposal};
})();
if (typeof module !== 'undefined') module.exports = Chain;
