'use strict';

// Only data and tree operations live here. No mod commands are executed.
const Chain = (() => {
  const categories = [
    ['Sounds', 'blue', [
      ['steps', 'Footsteps', 'steps', 'A walk or a sprint sounds close behind the player.'],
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
    ]],
    ['Story tools', 'mint', [
      ['quiet', 'Quiet ending', 'moon', 'Let the tension fade without another scare.', 'Ending'],
      ['custom', 'Custom idea', 'spark', 'Describe what you want the player to experience.', 'New idea']
    ]]
  ];
  const events = new Map();
  for (const [group, color, list] of categories) {
    for (const [id, name, icon, description, scope = 'Private'] of list)
      events.set(id, {id, name, icon, description, scope, group, color});
  }
  const children = (draft, id) => draft.nodes.filter(n => n.parent === id);
  const find = (draft, id) => draft.nodes.find(n => n.id === id);
  const label = node => node.title.trim() || events.get(node.type).name;
  const blank = () => ({format: 'night-signals-chain/1', name: 'Untitled chain',
    trigger: 'Nightfall', idea: '', nodes: []});
  const limit = 100;

  function add(draft, parent, type, insert = false) {
    if (!events.has(type) || (parent && !find(draft, parent))) throw Error('Choose a valid event.');
    if (draft.nodes.length >= limit) throw Error('A draft can contain up to 100 steps.');
    if (parent && find(draft, parent).type === 'quiet') throw Error('A quiet ending must be the last step.');
    const next = children(draft, parent);
    if (insert && next.length && type === 'quiet') throw Error('Use a new branch for a quiet ending.');
    const id = Math.max(0, ...draft.nodes.map(n => n.id)) + 1;
    const node = {id, parent, type, title: '', notes: '', delay: parent ? 5 : 0,
      chance: 100, when: ''};
    if (insert) for (const child of next) child.parent = id;
    draft.nodes.push(node);
    return node;
  }

  function descendants(draft, id) {
    return [id, ...children(draft, id).flatMap(n => descendants(draft, n.id))];
  }

  function move(draft, id, parent) {
    const node = find(draft, id);
    if (!node || (parent && !find(draft, parent)) || descendants(draft, id).includes(parent))
      throw Error('A branch cannot loop back into itself.');
    if (find(draft, parent)?.type === 'quiet') throw Error('A quiet ending cannot have a next step.');
    node.parent = parent;
  }

  function remove(draft, id, subtree) {
    const node = find(draft, id);
    if (!node) throw Error('Select a step to remove.');
    const removed = subtree ? descendants(draft, id) : [id];
    if (!subtree) for (const child of children(draft, id)) {
      child.parent = node.parent;
      child.when = [node.when, child.when].filter(Boolean).join(' → ').slice(0, 120);
    }
    draft.nodes = draft.nodes.filter(n => !removed.includes(n.id));
  }

  function validate(draft) {
    const str = (v, max) => typeof v === 'string' && v.length <= max;
    const int = (v, max) => Number.isInteger(v) && v >= 0 && v <= max;
    const validId = v => int(v, 1000000000) && v > 0;
    if (draft?.format !== blank().format || !str(draft.name, 80) || !str(draft.trigger, 120)
        || !str(draft.idea, 3000) || !Array.isArray(draft.nodes) || draft.nodes.length > limit)
      throw Error('Expected a Chain Studio draft with up to 100 steps.');
    // Keep old branches editable without offering removed effects in the library.
    const retired = new Map([['sign','Phantom sign'], ['head','Player head'],
      ['random_head','Random head'], ['self_head','Own head']]);
    const ids = new Set();
    for (const n of draft.nodes) {
      if (!n || !validId(n.id) || ids.has(n.id) || !int(n.parent, 1000000000) ||
          (!events.has(n.type) && !retired.has(n.type)) || !str(n.title, 80) || !str(n.when, 120) ||
          !str(n.notes, 3000) || !int(n.delay, 86400) || !int(n.chance, 100))
        throw Error('Invalid step, timing or event ID in draft.');
      ids.add(n.id);
    }
    for (let n of draft.nodes) {
      const path = new Set();
      while (n.parent) {
        if (path.has(n.id)) throw Error('The draft contains a loop.');
        path.add(n.id);
        n = find(draft, n.parent);
        if (!n || n.type === 'quiet') throw Error('A step has an invalid parent.');
      }
    }
    for (const n of draft.nodes) {
      if (!retired.has(n.type)) continue;
      if (!n.title.trim()) n.title = retired.get(n.type) + ' (removed)';
      n.type = 'custom';
    }
    return draft;
  }

  function sample() {
    const draft = {...blank(), name: 'The Hollow Trail', trigger: 'Nightfall',
      idea: 'Make the player wonder if someone is following them. Reward curiosity with a clue and let the other path end quietly.'};
    const steps = add(draft, 0, 'steps');
    steps.notes = 'A second pair of footsteps follows just behind the player. It stops a beat late.';
    const watcher = add(draft, steps.id, 'watcher');
    watcher.delay = 12;
    watcher.notes = 'A figure steps out from behind a tree at the edge of vision. It slips back into cover when noticed.';
    const echo = add(draft, watcher.id, 'mimic');
    Object.assign(echo, {when: 'Player approaches', delay: 8, notes: 'As the player reaches the tree, their footsteps echo from behind.'});
    const end = add(draft, watcher.id, 'quiet');
    Object.assign(end, {when: 'Player walks away', delay: 3, notes: 'The woods fall silent. Nothing else follows.'});
    return draft;
  }

  function condition(draft, n) {
    const siblings = children(draft, n.parent);
    return n.when.trim() || (siblings.length > 1 ? 'Path ' + (siblings.indexOf(n) + 1) : 'Next');
  }

  function proposal(draft) {
    const lines = ['Please polish this Night Signals chain proposal for Minecraft 26.3. Keep my premise, refine pacing, and flag missing conditions or new mechanics. Preserve player builds and private effects. Return a revised design for review.',
      '', draft.name || 'Untitled chain', 'Start when ' + (draft.trigger || '[trigger undecided]'), draft.idea, '',
      'Choose one matching path at each split. Wait after the previous step ends, then roll the listed chance. A miss or unavailable effect ends the path quietly.'];
    function visit(parent, prefix) {
      children(draft, parent).forEach((n, i) => {
        const event = events.get(n.type);
        const number = prefix + (i + 1);
        lines.push('', number + '. ' + condition(draft, n) + ' → ' + label(n) +
          ' [' + n.type + ', ' + event.scope + '] · wait ' + n.delay + 's · ' + n.chance + '%',
          n.notes || event.description);
        visit(n.id, number + '.');
      });
    }
    visit(0, '');
    return lines.join('\n');
  }

  return {categories, events, sample, blank, validate, add, move, remove, label, children, find, condition, proposal};
})();
if (typeof module !== 'undefined') module.exports = Chain;
