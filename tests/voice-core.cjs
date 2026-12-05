const fs=require('fs'),vm=require('vm'),assert=require('assert');
const html=fs.readFileSync('app/src/main/assets/index.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];new vm.Script(js);
const core=html.split('/* VOICE_CORE_START */')[1].split('/* VOICE_CORE_END */')[0];
const env={};vm.createContext(env);vm.runInContext(core,env);
const sr=48000,N=2048;let seed=12345;const rand=()=>((seed=(1664525*seed+1013904223)>>>0)/4294967296)*2-1;
for(const [name,buffer,expected] of [
['silence',new Float32Array(N),false],
['soft hum',Float32Array.from({length:N},(_,i)=>.026*Math.sin(2*Math.PI*260*i/sr)),true],
['higher vocal-like',Float32Array.from({length:N},(_,i)=>.04*Math.sin(2*Math.PI*620*i/sr)+.012*Math.sin(2*Math.PI*1240*i/sr)),true],
['random noise',Float32Array.from({length:N},()=>rand()*.09),false]])assert.equal(env.voiceEvidence(buffer,sr,.004).voiced,expected,name);
let s={holdMs:0,runMs:0,totalVoiceMs:0,lastSpark:-3000,lastPraise:-10000},stars=0,praises=0;
for(let i=1;i<=35;i++){const r=env.advanceVoice(s,true,85,i*85,false);stars+=+r.spark;praises+=+r.praise}
assert.equal(stars,1);assert.equal(praises,1);assert(env.advanceVoice(s,false,85,3060,false).singing);assert(!env.advanceVoice(s,true,85,3150,true).singing);
for(let i=0;i<20;i++)assert(!env.advanceVoice(s,false,85,3200+i*85,false).praise);
console.log('JS syntax, synthetic audio detection, pause hold, cooldown and praise suppression passed.');

assert(html.includes('function changeScene(s)'));assert(html.includes('function touchBunny(s)'));assert(html.includes('function musicLevel()'));assert(html.includes('softMotion'));assert(html.includes('friendlyChime'));

const backup=html.split('/* BACKUP_CORE_START */')[1].split('/* BACKUP_CORE_END */')[0];vm.runInContext(backup,env);
const clean=env.sanitizeBackup({format:'likastar-progress-1',album:{0:3,1:-4,2:4.5,3:1000000,99:4},settings:{voice:false,musicVolume:9,scene:'bogus',outfit:'rose',effects:'bad'}},['garden'],['rose'],18);
assert.equal(JSON.stringify(clean),JSON.stringify({album:{0:3,3:99999},settings:{voice:false,musicVolume:.65,outfit:'rose'}}));
assert.throws(()=>env.sanitizeBackup({format:'other',album:{}},[],[],18));
assert(html.includes('function audienceArt()'));assert(html.includes('function pianoView()'));assert(html.includes('function dressView()'));assert(html.includes('function bubbleView()'));assert(html.includes('function bloomFlower(s)'));
console.log('Portable backup validation passed.');
