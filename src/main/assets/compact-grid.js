// Compact controls for Fretbook's original six-string editor only.
// The site still owns all cell edits, history, audio and saving.
(()=>{
  if(location.origin!=='https://tabs.titor.dev'||document.getElementById('toolkit-pad'))return;
  const byId=id=>document.getElementById(id);
  const grid=byId('grid'),panel=grid?.closest('dialog'),scroll=byId('scroll');
  const top=panel?.querySelector(':scope > .row'),apply=panel?.querySelector('.apply');
  if(!byId('step')||!byId('pitch')||!panel||!scroll||!top||!apply||!top.querySelector('h2')||!byId('techniques')||
    !byId('listen')||!byId('position')||!byId('composer')||!byId('insert')||
    panel.querySelector('[inputmode=none],#keypad,.keypad,[data-keypad]'))return;
  const style=(element,properties)=>Object.assign(element.style,properties);
  // Do not rearrange newer site layouts with a different toolbar.
  if(top.querySelector('h2').textContent.trim()!=='Tab studio'||
     byId('composer').parentElement!==panel||scroll.parentElement!==panel||
     apply.parentElement!==panel||panel.lastElementChild!==apply||
     !panel.querySelector(':scope > p')||!byId('ascii'))return;
  style(panel,{width:'100%',maxWidth:'100%',maxHeight:'100%',height:'100%',margin:'0',
    padding:'6px',borderRadius:'0',scrollPaddingBottom:'48px',overscrollBehavior:'contain'});
  top.querySelector('h2').hidden=true;
  const help=panel.querySelector(':scope > p');
  if(help)help.hidden=true;
  style(top,{flexWrap:'nowrap',gap:'4px'});
  top.append(byId('listen'));
  for(const item of top.children)style(item,{fontSize:'14px',padding:'7px 5px',height:'40px'});
  style(byId('pitch'),{flex:'1',minWidth:'0'});
  top.after(scroll);
  style(scroll,{margin:'6px 0',overflowX:'auto',maxHeight:'none'});
  style(grid,{gap:'2px'});
  const pad=document.createElement('div');
  pad.id='toolkit-pad';
  scroll.after(pad);
  style(pad,{display:'grid',gridTemplateColumns:'repeat(6,1fr)',gap:'3px'});
  const techniques=byId('techniques');
  pad.after(techniques);
  const position=byId('position');
  pad.before(position);
  style(position,{display:'block',fontSize:'12px',margin:'3px'});
  style(techniques,{display:'flex',flexWrap:'nowrap',overflowX:'auto',marginTop:'4px'});
  for(const key of techniques.querySelectorAll('button'))style(key,{flex:'1 0 32px',height:'38px'});
  style(apply,{bottom:'-6px',padding:'5px 0',zIndex:'4'});
  let active,keyboard=false,replace=true;
  grid.addEventListener('focus',event=>{
    if(event.target.id.startsWith('cell-'))event.target.inputMode=keyboard?'text':'none';
  },true);
  function compact(){
    for(const input of grid.querySelectorAll('input[id^="cell-"]')){
      input.inputMode=keyboard?'text':'none';
      input.autocomplete='off';
      style(input,{height:'clamp(30px,5.6dvh,44px)'});
    }
  }
  new MutationObserver(compact).observe(grid,{childList:true});
  compact();
  grid.addEventListener('focusin',event=>{
    if(event.target.id.startsWith('cell-')){
      active=event.target;replace=true;
    }
  });
  function add(label,action){
    const button=document.createElement('button');
    button.type='button';button.textContent=label;
    style(button,{minHeight:'42px',padding:'3px',fontSize:'17px',touchAction:'manipulation'});
    button.addEventListener('pointerdown',e=>e.preventDefault());
    button.onclick=action;pad.append(button);
    return button;
  }
  function selected(){
    if(!active?.isConnected)active=grid.querySelector('input[id^="cell-"]');
    if(!active)return null;
    if(document.activeElement!==active)active.focus({preventScroll:true});
    return active;
  }
  for(const n of '1234567890')add(n,()=>{
    const field=selected();if(!field)return;
    const value=field.value;
    const append=/[hpb/r\\~]$/.test(value)||(!replace&&/^[1-3]$/.test(value)&&Number(value+n)<=36);
    field.value=append?value+n:n;
    field.dispatchEvent(new Event('input',{bubbles:true}));
    replace=false;
  });
  const next=add('→',()=>{
    const field=selected();
    if(field)field.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true,cancelable:true}));
  });
  next.setAttribute('aria-label','Next beat');
  const erase=add('⌫',()=>{
    const field=selected();if(!field)return;
    field.value='';field.dispatchEvent(new Event('input',{bubbles:true}));replace=true;
  });
  erase.setAttribute('aria-label','Clear note');
  const line=document.createElement('div');
  style(line,{display:'flex',gap:'4px',marginTop:'6px'});
  pad.after(line);
  const extra=document.createElement('details');
  const summary=document.createElement('summary');
  summary.textContent='Beat, sound & preview';
  style(summary,{padding:'9px',fontWeight:'600',cursor:'pointer'});
  extra.append(summary);
  const composer=byId('composer');
  for(let n=composer.nextElementSibling;n&&n!==apply;){
    const following=n.nextElementSibling;
    extra.append(n);n=following;
  }
  composer.after(extra);
  style(composer,{marginTop:'6px'});
  style(techniques,{display:'none'});
  function action(label,fn){
    const b=add(label,fn);line.append(b);
    style(b,{flex:'1',fontSize:'14px'});return b;
  }
  action('Techniques',()=>{
    techniques.style.display=techniques.style.display==='none'?'flex':'none';
  });
  action('+ Beat',()=>byId('step').click());
  const abc=action('ABC',()=>{
    keyboard=!keyboard;compact();
    abc.textContent=keyboard?'Fret pad':'ABC';
    pad.style.display=keyboard?'none':'grid';
    if(keyboard)techniques.style.display='none';
    if(active)active.blur();
    if(keyboard)selected();
    else abc.focus({preventScroll:true});
  });
  abc.setAttribute('aria-label','Switch system keyboard');
  panel.addEventListener('close',()=>{
    keyboard=false;pad.style.display='grid';abc.textContent='ABC';extra.open=false;
    techniques.style.display='none';compact();
  });
  byId('composer').addEventListener('toggle',event=>{
    if(event.target.open)event.target.scrollIntoView({block:'start'});
  });
})();