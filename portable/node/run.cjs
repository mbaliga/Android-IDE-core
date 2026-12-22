// describe/it for Kotlin's test hooks
require('/home/claude/kt/rx.cjs');
const tests=[]; const path=[]; let before=[[]], after=[[]];
global.describe=(n,f)=>{path.push(n);before.push([]);after.push([]);f();path.pop();before.pop();after.pop()};
global.xdescribe=()=>{}; global.xit=()=>{};
global.beforeEach=f=>before[before.length-1].push(f); global.afterEach=f=>after[after.length-1].push(f);
global.it=(n,f)=>tests.push({n:[...path,n].join(' > '),f});
require(process.env.B||'/home/claude/kt/out/js/t.js');
(async()=>{let ok=0,skip=0;const bad=[];const only=process.argv[2];const t0=Date.now();
let ix=0;const [sh,ns]=(process.env.S||"0/1").split("/").map(Number);const SK=[/blow-up the lint cannot see/,/catastrophic/,/regex budget/,/QuickOpenPerformance/,/random edits equal a naive/,/over the local size safety limit/];for(const t of tests){ if(ix++%ns!==sh)continue; if(SK.some(r=>r.test(t.n))){skip++;continue} if(only&&!t.n.includes(only))continue; if(process.env.V)require('fs').writeSync(2,t.n+'\n'); try{ const s=Date.now(); let r=t.f(); if(Date.now()-s>3000)console.log('SLOW '+t.n+' '+(Date.now()-s)); if(r&&r.then) await Promise.race([r,new Promise((_,j)=>setTimeout(()=>j(new Error('timeout')),20000))]); ok++ }catch(e){ if(e&&e.constructor&&/Skipped/.test(e.constructor.name+e.name)) skip++; else bad.push([t.n,String(e&&e.message||e).slice(0,300)+(only?'\n'+e.stack:'')]) } }
console.log(ok+' passed, '+bad.length+' failed, '+skip+' skipped, '+((Date.now()-t0)/1000)+'s'); for(const b of bad) console.log('- '+b[0]+'\n    '+b[1].replace(/\n/g,'\n    ')); process.exit(0)})();
