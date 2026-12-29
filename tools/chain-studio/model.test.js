'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const Chain = require('./model.js');

test('library excludes retired effects, diagnostics and world hooks', () => {
  const doc = fs.readFileSync(path.join(__dirname, '../../docs/events.md'), 'utf8');
  const ids = doc.split('\n').filter(row => row.startsWith('| [`') && !row.includes('Removed'))
    .map(row => row.split('`')[1]).filter(id => !['preview','door_unload','old_villages'].includes(id));
  assert.deepEqual([...Chain.events.keys()].sort(), [...ids, 'custom', 'quiet'].sort());
});

test('sample has two readable paths and round-trips', () => {
  const d = Chain.sample();
  const copy = Chain.validate(JSON.parse(JSON.stringify(d)));
  assert.deepEqual(copy,d);
  const text = Chain.proposal(copy);
  assert.match(text,/1\.1\.1\. Player approaches → Mimic steps/);
  assert.match(text,/1\.1\.2\. Player walks away → Quiet ending/);
  assert.match(text,/watcher, Private.*12s/);
});

test('a blank chain can mix custom ideas and existing steps', () => {
  const d = Chain.blank();
  const idea = Chain.add(d,0,'custom');
  Object.assign(idea,{title:'Часы',notes:'Tick twice.',delay:24,chance:35});
  Chain.add(d,idea.id,'steps');
  const end = Chain.add(d,idea.id,'quiet');
  assert.equal(Chain.condition(d,end),'Path 2');
  assert.match(Chain.proposal(d),/Часы.*24s · 35%\nTick twice/);
  assert.throws(() => Chain.add(d,end.id,'steps'));
  Chain.validate(d);
});

test('insert preserves the split, and detach reconnects it', () => {
  const d = Chain.sample();
  const n = Chain.add(d,2,'splash',true);
  assert.deepEqual(Chain.children(d,n.id).map(k => k.id),[3,4]);
  assert.throws(() => Chain.add(d,2,'quiet',true));
  Chain.remove(d,n.id,false);
  assert.deepEqual(d,Chain.sample());
});

test('move and prune operate on the whole subtree and refuse loops', () => {
  const d = Chain.sample();
  const n = Chain.add(d,0,'mimic');
  Chain.move(d,2,n.id);
  assert.equal(Chain.children(d,2).length,2);
  assert.throws(() => Chain.move(d,n.id,3),/loop/);
  assert.throws(() => Chain.move(d,n.id,4));
  Chain.remove(d,2,true);
  assert.deepEqual(d.nodes.map(k => k.id),[1,n.id]);
  Chain.validate(d);
});

test('retired steps survive imports as editable ideas', () => {
  for (const type of ['sign','head','self_head','random_head']) {
    const draft = Chain.sample();
    const old = draft.nodes[1];
    Object.assign(old, {type, title:'My idea', notes:'Preserve this.'});
    const expected = {...old, type:'custom'};
    assert.equal(Chain.events.has(type),false);
    assert.deepEqual(Chain.validate(draft).nodes[1],expected);
    assert.equal(Chain.children(draft,old.id).length,2);
  }
});

test('invalid imports cannot replace a draft', () => {
  for (const changes of [{parent:2},{parent:99},{parent:4},{id:4},{type:'fire'},{type:'__proto__'},
    {delay:NaN},{chance:101},{delay:-1},{notes:123},{title:'x'.repeat(81)}]) {
    const d = Chain.sample();
    Object.assign(d.nodes[0],changes);
    assert.throws(() => Chain.validate(d));
  }
  assert.throws(() => Chain.validate({}));
  const d = Chain.blank();
  for (let i = 0; i < 100; i++) Chain.add(d,i,'watcher');
  Chain.validate(d);
  assert.throws(() => Chain.add(d,100,'watcher'));
});
