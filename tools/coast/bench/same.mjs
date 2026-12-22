// node same.mjs OLD_DIR NEW_DIR the numbers the game reads must be base's own; and how far the drawn ground strays above them
import { open } from './cdp.mjs'; import crypto from 'node:crypto';
const Q = `(function(){ var o=[], z, k, t=[0,0,0]; for (k=0;k<9000;k++){ z=k*187.3-20000; var u=-900+((k*7919)%5200); o.push(heightAt(shoreX(z)+u,z), shoreX(z), pathX(z), fogTopAt(z), sunAt(z,t), t[0],t[1],t[2]); }
  o.push(JSON.stringify(LANDMARKS)); LANDMARKS.forEach(function(L,i){ if (typeof landmarkPos==='function') { var p={x:0,y:0,z:0}; landmarkPos(L, 0, p); o.push(JSON.stringify(p)); } });
  var life=[]; for (k=0;k<840;k+=7){ var c={z0:k*1000}; var g=chunkJob(c); while(!g.next().done); life.push(JSON.stringify([c.clouds,c.boats,c.gulls,c.spray,c.lamps,c.ships,c.balloons,c.gliders])); freeChunk(c); }
  return JSON.stringify([o, life]); })()`;
const R = {};
const [OLD, NEW] = process.argv.slice(2);
for (const d of [OLD, NEW]) { const b = await open(d); try { await b.ev('__go(2);1'); R[d] = JSON.parse(await b.ev(Q));
  if (d !== OLD) console.log(await b.ev(`(function(){ var w=[0,0,0,0], hi=[], n=0; for (var km=0;km<840;km+=5){ var z0=km*1000; var c={z0:z0}; var g=chunkJob(c); while(!g.next().done); for (var r=0;r<=LNR;r+=2) for (var q=LB0;q<LNC;q++){ var o=(r+1)*LNC+q, u=lU[o]; var d=lY[o]-heightAt(lX[o],z0+r*LRS); n++; if(d>2){w[1]++; if (d>w[0]) {w[0]=d; w[2]=km; w[3]=u;} if(u<0) hi.push([km,Math.round(u),+d.toFixed(1)]); if(d>6) w[4]=(w[4]||0)+1; } } freeChunk(c);} return 'drawn above heightAt: max '+w[0].toFixed(1)+' m at km '+w[2]+' u '+Math.round(w[3])+'; over 2 m '+w[1]+' of '+n+', over 6 m '+(w[4]||0)+'; at sea '+JSON.stringify(hi.slice(0,10)); })()`)); } finally { await b.close(); } }
const [A, B] = [R[OLD], R[NEW]]; let bad = 0; A[0].forEach((v, i) => { if (v !== B[0][i]) { if (bad++ < 5) console.log('DIFF', i, v, B[0][i]); } });
let lb = 0; A[1].forEach((v, i) => { if (v !== B[1][i]) { if (lb++ < 3) { const p = JSON.parse(v), q = JSON.parse(B[1][i]); p.forEach((x, k) => { if (JSON.stringify(x) !== JSON.stringify(q[k])) console.log('life differs km', i * 7, ['clouds','boats','gulls','spray','lamps','ships','balloons','gliders'][k], JSON.stringify(x).slice(0, 160), '||', JSON.stringify(q[k]).slice(0, 160)); }); } } });
console.log(A[0].length, 'numbers compared,', bad, 'different;', A[1].length, 'kilometres of clouds, boats and birds,', lb, 'different');
