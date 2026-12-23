// Java's regex dialect, translated for Node. Test build only.
const Real=global.RegExp;
function tr(p,f){ let i=0,o='',cls=0;
 const m=/^(\^?)\(\?([ims]+)\)/.exec(p); if(m){ for(const c of m[2]) if(!f.includes(c)) f+=c; p=m[1]+p.slice(m[0].length) } if(p.startsWith('(?i:')){ f+=f.includes('i')?'':'i'; p='(?:'+p.slice(4) }
 while(i<p.length){ const c=p[i];
  if(c==='\\'){ const x=/^\\x\{([0-9A-Fa-f]+)\}/.exec(p.slice(i)); if(x){o+='\\u{'+x[1]+'}';i+=x[0].length;continue}
    const n=p[i+1]; if(p.startsWith('\\p{Cntrl}&&[^\\n]',i)){o+='\\x00-\\x09\\x0b-\\x1f\\x7f';i+=16;continue}
    if(p.startsWith('\\p{Cntrl}',i)){o+='\\x00-\\x1f\\x7f';i+=9;continue}
    if(p.startsWith('\\p{Alnum}',i)){o+='A-Za-z0-9';i+=9;continue}
    if(n==='Q'){const e=p.indexOf('\\E',i);o+=p.slice(i+2,e<0?undefined:e).replace(/[\\^$.*+?()[\]{}|\/]/g,'\\$&');i=e<0?p.length:e+2;continue}
    if('"\'`#@<>=!:;,%&~ -_'.includes(n)&&!(cls&&n==='-')){o+=n;i+=2;continue}
    if(n==='h'){o+=cls?' \\t':'[ \\t]';i+=2;continue} if(n==='R'){o+='(?:\\r\\n|\\n|\\r)';i+=2;continue} if(n==='z'||n==='Z'){o+='$';i+=2;continue} if(n==='A'){o+='^';i+=2;continue}
    o+=c+n;i+=2;continue }
  if(cls){ if(c==='['){ o+='\\[';i++;continue } if(c===']'){cls=0;o+=c;i++;continue} o+=c;i++;continue }
  if(c==='['){cls=1;o+=c;i++; if(p[i]==='^'){o+='^';i++} if(p[i]===']'){o+='\\]';i++} continue}
  if(c===']'){o+='\\]';i++;continue}
  if(c==='{'&&!/^\{\d+(,\d*)?\}/.test(p.slice(i))){o+='\\{';i++;continue}
  if(c==='}'&&!/\{\d+(,\d*)?$/.test(o)){o+='\\}';i++;continue}
  if((c==='+')&&/[*+?}]$/.test(o)&&!/\\[*+?}]$/.test(o)){i++;continue}
  o+=c;i++ }
 return [o,f] }
global.RegExp=new Proxy(Real,{construct(t,[p,f]){ if(typeof p==='string'){ try{ return new Real(p,f) }catch(e){ const [a,b]=tr(p,f||''); return new Real(a,b) } } return new Real(p,f) }});
