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
async function send(url,data) {
  const response=await fetch(url,{
    method:'POST',
    headers:{'Content-Type':'application/json','X-CSRF-TOKEN':$('meta[name="_csrf"]').content},
    body:JSON.stringify(data)
  });
  if (response.redirected || response.status===403) throw Error('ログイン状態と操作権限をご確認ください。');
  if (response.status===409) throw Error('別の画面で更新されました。入力内容を控え、最新版を開いてください。');
  if (response.status===429) throw Error('短時間に投稿が集中しています。1分ほど待ってください。');
  if (response.status===422) throw Error('招待先には登録済みの別のユーザー名を入力してください。');
  if (!response.ok) throw Error('保存できませんでした。入力内容を確認してください。');
  const text=await response.text();
  return text ? JSON.parse(text) : null;
}
