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
  assert.deepEqual([...Chain.events.keys()].sort(), ids.sort());
});

test('initial odds match the eligible tick defaults separately from follow-up odds', () => {
  const doc = fs.readFileSync(path.join(__dirname, '../../docs/events.md'), 'utf8');
  const defaults = {};
  for (const row of doc.split('\n').filter(row => row.includes('| tick | yes |'))) {
    defaults[row.split('`')[1]] = Number(row.split('|')[4].trim());
  }
  assert.deepEqual(Chain.perTick,defaults);
  assert.equal(Chain.trigger('mimic'),'1 in 720,000 per eligible tick');
  assert.equal(Chain.trigger('stuck_door'),'Door use');
});

test('each outcome gets one independent 100-point roll', () => {
  const d = Chain.sample();
  const [noticed,missed] = Chain.rulesFor(d,'mimic');
  const draws = (r,flags) => Array.from({length:100},(_,i)=>Chain.roll(r,flags,i+1)?.target || 'quiet');
  const counts = (r,flags) => Object.fromEntries(Object.entries(Object.groupBy(draws(r,flags),v=>v)).map(([k,v])=>[k,v.length]));
  assert.deepEqual(counts(noticed,[true]),{watcher:20,quiet:80});
  assert.deepEqual(counts(missed,[true,true]),{mining:25,steps:10,quiet:65});
  assert.deepEqual(counts(missed,[false,true]),{steps:10,quiet:90});
  assert.equal(Chain.roll(missed,[false,true],25),null);
  assert.equal(Chain.roll(missed,[false,true],26).target,'steps');
  assert.throws(()=>Chain.roll(missed,[true,true],101));
});

test('editing a chance uses only that outcome’s quiet share and preserves its other choices',()=>{
  const d = Chain.sample();
  const [found,r] = d.rules;
  const before = structuredClone(found);
  const steps = structuredClone(r.choices[1]);
  assert.equal(Chain.setChance(r,0,100),90);
  assert.equal(Chain.remaining(r),0);
  assert.deepEqual(r.choices[1],steps);
  assert.equal(Chain.roll(r,[true,true],90).target,'mining');
  assert.equal(Chain.roll(r,[true,true],91).target,'steps');
  assert.equal(Chain.setChance(r,0,-5),0);
  assert.equal(Chain.setChance(r,1,33.7),34);
  assert.equal(Chain.remaining(r),66);
  assert.throws(()=>Chain.setChance(r,1,NaN));
  assert.deepEqual(found,before);
  assert.deepEqual(Chain.validate(JSON.parse(JSON.stringify(d))),d);
  assert.match(Chain.proposal(d),/34% → Walking footsteps/);
});

test('a shared event has one set of outcomes regardless of how it was reached',()=>{
  const d = Chain.sample();
  const watcher = Chain.addOutcome(d,'watcher','Player approaches');
  Chain.addChoice(watcher,'steps');
  const direct = Chain.roll(d.rules[0],[true],1);
  const afterMining = Chain.roll(d.rules[2],[true],1);
  for (const c of [direct,afterMining]) assert.equal(Chain.rulesFor(d,c.target)[0],watcher);
  Chain.initialize(d,'watcher');
  assert.equal(Chain.rulesFor(d,'watcher').length,1);
  assert.equal(Chain.remaining(watcher),75);
});

test('new rules, custom effects and notes survive proposal and JSON export',()=>{
  const d = Chain.blank();
  Chain.initialize(d,'steps');
  const id = Chain.custom(d,'Шорох','Behind the wall');
  const r = d.rules[0];
  Object.assign(Chain.addChoice(r,id),{chance:90,delay:12,condition:'In a cave',notes:'Тихо'});
  assert.equal(Chain.addChoice(r,'mimic').chance,10);
  assert.throws(()=>Chain.addChoice(r,'steps'));
  assert.deepEqual(Chain.validate(JSON.parse(JSON.stringify(d))),d);
  const text = Chain.proposal(d);
  assert.match(text,/90% → Шорох.*12s if In a cave.*Тихо/);
  assert.match(text,/10% → Mimic steps/);
  assert.match(text,/0% → End quietly/);
});

function oldDraft(type) {
  const first = {id:1,type:'mimic',parent:0,title:'',notes:'Original',when:'',chance:100,delay:0};
  return {format:'night-signals-chain/1',name:'Old',trigger:'Cave',idea:'One',
    nodes:[first,{...first,id:2,parent:1,type,notes:'Keep this',when:'Missed',chance:25,delay:4}]};
}
test('old drafts convert independently of their original browser copy',()=>{
  const old = oldDraft('mining');
  const d = Chain.validate(old);
  assert.match(d.idea,/Cave/);
  assert.equal(d.rules[0].source,'mimic');
  assert.equal(d.rules[0].when,'Missed');
  assert.equal(d.rules[0].choices[0].chance,25);
  assert.deepEqual(old,oldDraft('mining'));
  assert.equal(Chain.remaining(Chain.validate(oldDraft('quiet')).rules[0]),100);
  old.nodes[0].parent=2;
  assert.throws(()=>Chain.validate(old));
});

test('retired effects never reappear as built-in choices',()=>{
  for (const type of ['sign','head','random_head','self_head']) {
    const d = Chain.validate(oldDraft(type));
    assert.equal(Chain.events.has(type),false);
    assert.equal(d.rules[0].choices[0].target,d.custom[0].id);
    assert.equal(d.rules[0].choices[0].notes,'Keep this');
  }
});

test('invalid references, duplicate outcomes and bad probabilities are rejected',()=>{
  for (const patch of [{target:'fire'},{target:'__proto__'},{chance:100},{chance:20.25},
    {chance:-1},{delay:-1},{notes:3},{condition:null}]) {
    const d = Chain.sample();
    Object.assign(d.rules[1].choices[0],patch);
    assert.throws(()=>Chain.validate(d));
  }
  const d = Chain.sample();
  Chain.addOutcome(d,'mimic',d.rules[0].when.toUpperCase());
  assert.throws(()=>Chain.validate(d));
});
