// holes.mjs : clear to magenta and hunt for pixels nothing drew, all along the coast, looking every way the camera can
import { open, PAGE } from './cdp.mjs';
const b = await open(PAGE); let bad = 0, n = 0; const L = [];
try {
  await b.ev(`wakeDebug.quality(0.42); __go(9);
    window.__cc = gl.clearColor.bind(gl); gl.clearColor = function(r,g,bb,a){ if (r === light.fogA[0] && a === 1) __cc(1,0,1,1); else __cc(r,g,bb,a); };
    window.__holes = function(){ var fw=0; render(); gl.bindFramebuffer(gl.FRAMEBUFFER, null); var w=canvas.width,h=canvas.height; var p=new Uint8Array(w*h*4); gl.readPixels(0,0,w,h,gl.RGBA,gl.UNSIGNED_BYTE,p); var c=0,x=0,y=0; for(var i=0;i<p.length;i+=4) if(p[i]>200&&p[i+1]<60&&p[i+2]>200){c++; x+=(i/4)%w; y+=Math.floor(i/4/w);} return [c, c?Math.round(x/c/w*100):0, c?Math.round(y/c/h*100):0]; }; 1`);
  for (let km = +process.argv[2] || 2; km < (+process.argv[3] || 840); km += +process.argv[4] || 14) for (const a of [30, 110, 320]) {
    const r = await b.ev(`(function(){wakeDebug.jump(${km}); wakeDebug.agl(${a}); var n=0; while(!wakeDebug.ready(9000)&&n++<80) __go(0.2); wakeDebug.agl(${a}); var out=[]; for(var i=0;i<5;i++){ __go(0.7); out.push(__holes()); } return JSON.stringify(out);})()`);
    for (const h of JSON.parse(r)) { n++; if (h[0] > 3) { bad++; L.push(`km ${km} agl ${a}: ${h[0]} px at ${h[1]}%,${h[2]}%`); } }
  }
  console.log(n, 'frames,', bad, 'with holes'); console.log(L.slice(0, 25).join('\n')); console.log(b.logs.slice(0, 3).join('\n'));
} finally { await b.close(); }
