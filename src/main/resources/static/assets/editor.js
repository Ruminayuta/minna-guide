'use strict';
const {key,who,rev}=$('#editor').dataset;
const form=$('#form'), fields=form.elements, list=$('#steps');
let stamp=$('#editor').dataset.stamp||'';
let delay, writing=Promise.resolve(), publishing=false;
const statusText=text=>$('#status').textContent=text;
let changeNo=0,unsaved=false,importedGuest=false;
function savedDraft() {
  unsaved=false;
  if(importedGuest) {
    sessionStorage.removeItem('guestDraft');
    importedGuest=false;
  }
}
window.addEventListener('beforeunload',event=>{
  if(!unsaved)return;
  event.preventDefault();
  event.returnValue=true;
});

function numberSteps() {
  [...list.children].forEach((step,i)=>{
    $('legend',step).textContent='手順 '+(i+1);
    $('.up',step).disabled=i===0;
    const remove=$('.remove',step);
    remove.hidden=list.children.length===1;
    if(remove.hidden)remove.open=false;
  });
}
function appendStep(data={}) {
  const step=$('#unit').content.firstElementChild.cloneNode(true);
  for (const name of ['heading','body']) $('.'+name,step).value=data[name]??'';
  $('.up',step).onclick=()=>{ list.insertBefore(step,step.previousElementSibling); changed(); };
  const remove=confirmRemoval('手順を削除','この手順の見出し・説明・道具をまとめて外します。編集中は「元に戻す」で復元できます。',()=>{
    if(list.children.length>1){step.remove();changed();$('#undo').focus()}
  });
  remove.classList.add('remove');
  $('.remove',step).replaceWith(remove);
  step.readTools=buildTools($('.builder',step),JSON.parse(data.tools||'[]'),changed,data.seconds??0);
  list.append(step);
}
function serialize() {
  const data=Object.fromEntries(new FormData(form));
  data.minor=!!fields.minor?.checked;
  data.revision=Number(rev);
  data.steps=[...list.children].map(step=>({
    heading:$('.heading',step).value, body:$('.body',step).value, seconds:Number($('.seconds',step).value), tools:JSON.stringify(step.readTools())
  }));
  return data;
}
function invite() {
  const show=fields.accessMode.value==='INVITE';
  $('#guests').hidden=!show;
  fields.guests.required=show;
}
// 同じ欄への連続入力を1回と数え、写真を含む履歴の容量にも上限を設ける。
const past=[],future=[];
let current,lastField;
function draftData() {
  // 貼り付け途中の文章と空欄のタイマーは下書きだけに含める。
  const data=serialize();
  data.paste=$('#paste').value;
  list.querySelectorAll('.seconds').forEach((c,i)=>{
    if(!c.disabled)data.steps[i].seconds=c.value;
  });
  return data;
}
function remember(stack,value) {
  stack.push(value);
  let size=0;
  for(let i=stack.length-1;i>=0;i--) {
    size+=stack[i].length;
    if(stack.length-i>30||size>12000000){stack.splice(0,i+1);break}
  }
}
function historyButtons() {
  $('#undo').disabled=!past.length;
  $('#redo').disabled=!future.length;
}
function restore(from,to,notice) {
  if(!from.length||publishing)return;
  remember(to,current);
  current=from.pop();lastField=null;
  list.replaceChildren();loadForm(JSON.parse(current));
  $('#problem').textContent='';
  changed(null,true);
  $('#history-status').textContent=notice;
}
$('#undo').onclick=()=>restore(past,future,'元に戻しました');
$('#redo').onclick=()=>restore(future,past,'やり直しました');
function changed(event,restoring=false) {
  numberSteps();
  invite();
  clearTimeout(delay);
  if(publishing) return;
  const data=draftData();
  if(!restoring&&current) {
    const next=JSON.stringify(data);
    const target=event?.target;
    const field=target?.matches('textarea,input[type=number],input[type=text],input:not([type])')?target:null;
    if(next!==current) {
      if(!field||lastField!==field)remember(past,current);
      future.length=0;current=next;lastField=field;
      $('#history-status').textContent='';
    }
  }
  historyButtons();
  unsaved=true;
  const version=++changeNo;
  if(!who) {
    try{sessionStorage.setItem('guestDraft',JSON.stringify(data))}
    catch {statusText('このタブの保存容量を超えました。写真を減らしてください。');return}
    unsaved=false;
    statusText('このタブでお試し中');
    return;
  }
  statusText('下書きの保存待ち');
  delay=setTimeout(()=>{
    writing=writing.then(()=>send('/draft/'+key+'?stamp='+stamp,data))
      .then(result=>{
        stamp=result.stamp;
        if(version!==changeNo)return;
        savedDraft();statusText('下書き保存済み');
      })
      .catch(error=>{if(version===changeNo)statusText('未保存　'+error.message)});
  },600);
}
function loadForm(data) {
  $('#paste').setCustomValidity('');
  $('#paste').setCustomValidity('');
  $('#paste').value=data.paste??'';
  if(data.paste)$('#paste').closest('details').open=true;
  for(const k of ['title','summary','topic','accessMode','guests']) fields[k].value=data[k]??'';
  if(fields.minor){fields.minor.checked=!!data.minor;fields.reason.value=data.reason||''}
  data.steps.forEach(appendStep);
}
function init() {
  const guest=key==='new' && sessionStorage.getItem('guestDraft');
  const saved=$('#editor').dataset.draft;
  let data=JSON.parse($('#published').textContent);
  if(saved) {
    const draft=JSON.parse(saved);
    if(draft.revision===Number(rev)) {data=draft;statusText('下書きを復元しました');}
  }
  const restoreGuest=guest && (!who || confirm('ログイン前の下書きをこの画面に読み込みますか？'+(saved?'保存済みの下書きと入れ替わります。':'')));
  if(restoreGuest)data=JSON.parse(guest);
  if(data)loadForm(data);else appendStep();
  if(who&&restoreGuest){importedGuest=true;changed()}
  numberSteps();invite();
}
init();
current=JSON.stringify(draftData());
form.append(confirmRemoval('下書きを削除',key==='new'?'このガイドの下書きを消して、空の作成画面に戻ります。元には戻せません。':'編集中の変更を破棄します。保存済みのガイドは残ります。',async()=>{
  if(publishing)return;
  publishing=true;clearTimeout(delay);
  form.inert=true;
  try {
    await writing;
    if(who)await send('/draft/'+key+'/discard?stamp='+encodeURIComponent(stamp),{});
    else sessionStorage.removeItem('guestDraft');
    savedDraft();
    location.reload();
  }catch(error){
    form.inert=false;publishing=false;statusText(error.message);
  }
}));
form.onfocusout=()=>{lastField=null};
form.oninput=changed;
form.addEventListener('invalid',event=>{
  const details=event.target.closest('details');
  if(details)details.open=true;
},true);
form.addEventListener('invalid',event=>{
  const details=event.target.closest('details');
  if(details)details.open=true;
},true);
$('#add').onclick=()=>{
  if(list.children.length>=50) return statusText('最大50手順です');
  appendStep();changed();$('.heading',list.lastElementChild).focus();
};
$('#split').onclick=()=>{
  const lines=$('#paste').value.split(/\r?\n/).map(s=>s.trim()).filter(Boolean);
  if(!lines.length) return;
  const empty=list.children.length===1&&!$('.body',list).value&&!$('.heading',list).value&&
    $('.seconds',list).disabled&&!list.firstElementChild.readTools().length;
  if(lines.length+list.children.length-Number(empty)>50 || lines.some(l=>l.length>3000))
    return statusText('最大50手順・各3000文字です');
  if(empty)list.replaceChildren();
  for(const line of lines) appendStep({heading:Array.from(line).slice(0,18).join(''),body:line});
  $('#paste').value='';changed();
};
function hasPendingPaste() {
  const paste=$('#paste');
  if(!paste.value.trim())return false;
  paste.closest('details').open=true;
  paste.focus();
  paste.setCustomValidity('「行ごとに追加」を押すか、使わない文章を消してください。');
  paste.reportValidity();
  return true;
}
$('#paste').oninput=()=>$('#paste').setCustomValidity('');
$('#split').addEventListener('click',()=>$('#paste').setCustomValidity(''));
$('#preview').onclick=()=>{
  if(hasPendingPaste())return;
  const invalid=list.querySelector('.config input:invalid,.seconds:invalid');
  if(invalid){invalid.reportValidity();return}
  const data=serialize(), sample=$('#sample');
  sample.replaceChildren(element('h2',data.title||'タイトル未入力'),element('p',data.summary));
  data.steps.forEach((s,i)=>{
    sample.append(element('h3',(i+1)+'　'+s.heading),element('p',s.body));
    renderTools(sample,JSON.parse(s.tools));
    if(s.seconds>0)sample.append(button('◷ '+clock(s.seconds)+' 開始',()=>startTimer(s.seconds,i+1)));
  });
  $('#modal').showModal();
};
$('#modal').onclose=stopTimer;
form.onsubmit=async e=>{
  e.preventDefault();
  if(!who||publishing||hasPendingPaste())return;
  const data=serialize();
  if(data.steps.some(s=>JSON.parse(s.tools).some(t=>t.type==='photo'&&!t.image)))
    return $('#problem').textContent='写真を選ぶか、写真の道具を外してください。';
  const oversized=data.steps.some(s=>s.tools.length>540000)||JSON.stringify(data).length>3000000;
  if(oversized)return $('#problem').textContent='手順の道具を複数の手順に分けてください。';
  if(!data.title.trim()||data.steps.some(s=>!s.heading.trim()||!s.body.trim()))
    return $('#problem').textContent='タイトル・各手順の見出しと説明を入力してください。';
  publishing=true;clearTimeout(delay);
  const controls=[...form.elements].filter(c=>!c.disabled);
  controls.forEach(c=>c.disabled=true);
  try {
    await writing;
    const result=await send('/publish/'+key+'?stamp='+stamp,data);
    savedDraft();
    location.assign('/g/'+result.id);
  } catch(err) {
    publishing=false;controls.forEach(c=>c.disabled=false);
    changed();
    $('#problem').textContent=err.message;
  }
};
