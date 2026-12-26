'use strict';
const $ = (selector,root=document) => root.querySelector(selector);
function element(tag,text,style='') {
  const node=document.createElement(tag);
  node.textContent=text;
  node.className=style;
  return node;
}
function confirmRemoval(label,description,remove) {
  const box=element('details','','withdraw');
  const title=element('summary',label);
  const close=()=>{box.open=false;title.focus()};
  box.append(title,element('p',description),button('戻る',close),
    button('取り消しを確定',()=>{close();remove()}));
  box.onkeydown=e=>{
    if(e.key==='Escape'&&box.open){e.stopPropagation();close()}
  };
  return box;
}
document.querySelectorAll('[data-remove]').forEach(marker=>{
  const form=marker.closest('form');
  marker.replaceWith(confirmRemoval(marker.dataset.remove,marker.dataset.effect,()=>form.requestSubmit()));
});
function button(text,action,style='') {
  const b=element('button',text,style);
  b.type='button';
  b.onclick=action;
  return b;
}

