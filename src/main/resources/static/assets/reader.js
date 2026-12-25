'use strict';
if($('#share')){
  $('#share').value=location.origin+$('#share').value;
  $('#share').onclick=e=>e.target.select();
}
if($('#minor'))$('#minor').onchange=e=>{
  document.querySelectorAll('.revision[data-minor="true"]').forEach(el=>el.hidden=!e.target.checked);
};
const reader=$('#reader');
const {id,who,author,rev,live}=reader.dataset;
const threads=JSON.parse($('#threads').textContent);
const progress=JSON.parse($('#progress').textContent);
const editable=rev===live;
const owner=who===author;
let busy=false;

async function post(action,target,text='',range={},draftKey) {
  if(!who) { location.assign('/account');return; }
  if(busy)return;
  if(pendingText.size>Number(pendingText.has(draftKey))&&
      !confirm('ほかに書きかけの文章があります。操作を続けると、その文章は消えます。続けますか？'))return;
  busy=true;
  const submitted=new Map(pendingText);
  try {
    const result=await send('/g/'+id+'/post',{action,target,text,revision:Number(rev),...range});
    // 送信中に書き足した文章は、再読み込み前の警告対象に残す。
    for(const [key,value] of submitted)if(pendingText.get(key)===value)pendingText.delete(key);
    busy=false;
    let q=threads.find(t=>t.question.id===target || t.messages.some(m=>m.id===target));
    if(['split','directSplit'].includes(action))location.hash='q-'+result.id;
    else if(q || action==='ask'||action==='transfer')location.hash='q-'+(q?q.question.id:result.id);
    location.reload();
  } catch(err) {
    $('#feedback').textContent=err.message;
    busy=false;
  }
}
// 進行中のタイマーや入力を残すため、反応はボタンだけ更新する。
async function react(b,item,label) {
  if(!who){location.assign('/account');return}
  if(b.disabled)return;
  b.disabled=true;
  try {
    const result=await send('/g/'+id+'/post',{action:'vote',target:item.id,revision:Number(rev)});
    item.voted=result.voted==='true';
    item.votes=Number(result.votes);
    b.setAttribute('aria-pressed',item.voted);
    b.textContent=label+' '+item.votes;
  } catch(err) {$('#feedback').textContent=err.message}
  finally {b.disabled=false}
}
if(editable)$('#helpful').onclick=e=>react(e.currentTarget,{id},'役に立った');
const favorite=$('form[action^="/star/"]');
if(favorite)favorite.onsubmit=async e=>{
  e.preventDefault();
  const b=$('button',favorite);
  if(b.disabled)return;
  b.disabled=true;
  try {
    const {starred}=await send('/star/'+id+'?inline=1&add='+b.value,{});
    b.value=String(!starred);
    b.textContent=starred?'★ お気に入り解除':'☆ お気に入り';
  } catch(err) {$('#feedback').textContent=err.message}
  finally {b.disabled=false}
};
function vote(item,label) {
  const b=button(label+' '+item.votes,()=>react(b,item,label));
  b.setAttribute('aria-pressed',item.voted);
  return b;
}
// 同じページで選択範囲を切り替えても、入力途中の文章を元の場所に戻す。
const pendingText=new Map();
window.addEventListener('beforeunload',event=>{
  if(!pendingText.size)return;
  event.preventDefault();
  event.returnValue=true;
});
function composer(label,action,target,preset='',range={}) {
  const wrap=element('details','');
  if(!who) {
    const login=element('a','ログインする');
    login.href='/account';
    wrap.append(element('summary',label),element('p','投稿するには、先にログインしてください。'),login);
    return wrap;
  }
  const key=JSON.stringify([action,target,preset,range]);
  const input=element('textarea','');
  input.value=pendingText.get(key)??preset;
  wrap.open=pendingText.has(key);
  input.oninput=()=>{
    if(input.value===preset)pendingText.delete(key);
    else pendingText.set(key,input.value);
  };
  input.maxLength=['adopt','ask','REPLY'].includes(action)?600:1200;
  input.setAttribute('aria-label',label);
  if(action==='REPLY') wrap.classList.add('reply-form');
  if(['ANSWER','direct','directSplit'].includes(action)) wrap.classList.add('answer-form');
  wrap.append(element('summary',label),input,button('送信する',()=>{
    if(input.value.trim())post(action,target,input.value,range,key);
    else input.focus();
  },'primary'));
  wrap.append(button('キャンセル',()=>{
    if(input.value!==preset&&!confirm('入力中の内容を破棄しますか？'))return;
    pendingText.delete(key);input.value=preset;wrap.open=false;$('summary',wrap).focus();
  }));
  return wrap;
}
function flagMenu(target) {
  const wrap=element('details','');
  const reason=element('textarea','');
  reason.placeholder='理由を記入してください';reason.maxLength=240;reason.setAttribute('aria-label','通報・一時非表示の理由');
  const message=element('p','');
  async function flag(action) {
    if(!reason.value.trim()){reason.focus();return}
    if(action==='pause'&&pendingText.size){
      message.textContent='書きかけの文章があります。先に送信するか、入力欄でキャンセルしてください。';
      return;
    }
    try {
      await send('/g/'+id+'/flag',{target,action,reason:reason.value});
      if(action==='pause')location.reload();
      else wrap.replaceChildren(element('summary','通報を受け付けました'));
    }catch(e){message.textContent=e.message;}
  }
  wrap.append(element('summary',owner?'通報・一時非表示':'通報する'),reason,button('運営に通報',()=>flag('report')));
  if(owner)wrap.append(button('確認まで全員に非表示',()=>flag('pause')));
  wrap.append(message);return wrap;
}
function withdrawal(item,name) {
  const effect={
    '質問':'質問文と評価が消えます。回答・返信や、独立前の元の返信は残ります。',
    '回答':'回答と採用された補足・評価が消えます。質問や返信は残ります。',
    '返信':'返信と評価、独立した質問にコピーされた返信文が消えます。ほかの投稿は残ります。'
  };
  return confirmRemoval(name+'を取り消す','すべての版から'+effect[name]+'元に戻せません。',
    ()=>post('withdraw',item.id));
}
function renderMessage(m,q) {
  const answer=m.kind==='ANSWER';
  const card=element('div','',answer?'answer':'reply');
  const label=[m.pinned?'作成者が固定':'',m.best?'質問者のベスト':'',m.author].filter(Boolean);
  const head=element('div','','message-head');
  head.append(element('strong',answer?'回答':'↳ 返信'),element('small',label.join(' ／ ')));
  card.append(head,element('p',m.body));
  if(m.forkId&&threads.some(t=>t.question.id===m.forkId))card.append(threadLink(m.forkId,'独立した質問へ'));
  const reply=threads.flatMap(t=>t.messages).find(item=>item.id===m.parentId);
  if(m.parentId) {
    if(reply)card.append(element('small','返信「'+reply.body+'」への回答'));
    else card.append(element('small','現在表示されていない返信への回答'));
  }
  if(who&&who!==m.author)card.append(flagMenu(m.id));
  if(who&&who===m.author)card.append(withdrawal(m,answer?'回答':'返信'));
  if(!editable)return card;
  const row=element('div','','actions');
  row.append(vote(m,answer?'役に立った':'共感'));
  if(answer&&owner)row.append(button(m.pinned?'固定を解除':'固定する',()=>post('pin',m.id)));
  if(answer&&q.author===who)row.append(button(m.best?'ベスト解除':'ベストに選ぶ',()=>post('best',m.id)));
  card.append(row);
  if(who) {
    const actions=element('details','');
    actions.append(element('summary','返信・その他'));
    const profile=element('a',m.author+' のプロフィール');
    profile.href='/u/'+encodeURIComponent(m.author);
    actions.append(profile);
    if(q.body)actions.append(composer('メンションで返信','REPLY',q.id,'@'+m.author+' '));
    if(m.author!==who)actions.append(button('自分だけ非表示',()=>post('hide',m.id)));
    if(!answer&&!m.forkId) {
      actions.append(composer('この返信の疑問に回答','direct',m.id),
        composer('回答して別の質問にする','directSplit',m.id));
    }
    if(answer&&reply&&!reply.forkId&&m.author===who)
      actions.append(button('質問と回答を独立させる',()=>post('split',m.id)));
    card.append(actions);
  }
  if(answer&&owner) {
    card.append(composer(m.note?'補足を編集':'ガイドに補足として採用','adopt',m.id,m.note||m.body));
    if(m.note)card.append(confirmRemoval('補足を外す','ガイドの補足を外します。元の回答は残ります。',()=>post('unadopt',m.id)));
  }
  return card;
}
function threadLink(target,title) {
  const link=element('a',title);
  link.href='#q-'+target;
  link.onclick=e=>{
    e.preventDefault();
    const t=threads.find(row=>row.question.id===target);
    if(!t)return;
    history.replaceState(null,'',link.href);
    const part=$('.part[data-n="'+t.question.positionNo+'"]');
    part.openQuestion(t.question);
    $('.panel',part).scrollIntoView({block:'center'});
  };
  return link;
}
function renderThread(t) {
  const q=t.question, card=element('div','','thread');
  if(q.body) {
    card.append(element('small','「'+q.phrase+'」への質問　／　'+q.author),element('h3',q.body));
    if(who&&q.author===who)card.append(withdrawal(q,'質問'));
    else if(who)card.append(flagMenu(q.id));
    if(editable)card.append(vote(q,'私も気になる'));
  } else card.append(element('small','質問は取り消されました'));
  if(q.sourceQuestion&&threads.some(t=>t.question.id===q.sourceQuestion))card.append(threadLink(q.sourceQuestion,'元の質問を見る'));
  t.messages.forEach(m=>card.append(renderMessage(m,q)));
  if(editable&&q.body)card.append(composer('回答を書く','ANSWER',q.id),composer('返信を書く','REPLY',q.id));
  return card;
}
function setup(section) {
  const position=Number(section.dataset.n),sentence=$('.sentence',section),text=sentence.textContent;
  const panel=$('.panel',section),tools=$('.tools',section);
  const items=threads.filter(t=>t.question.positionNo===position);
  const matches=(a,b)=>items.filter(({question:q})=>a<0?q.startAt===a:q.startAt<b&&q.endAt>a);
  let rangeMode=false,first;
  function setRange(active) {
    rangeMode=active;first=null;
    range.textContent=active?'始点を選択・やめる':'範囲指定';
    range.setAttribute('aria-pressed',active);
    panel.hidden=true;
    $('#feedback').textContent='';
    sentence.querySelectorAll('.selected').forEach(w=>w.classList.remove('selected'));
  }
  function show(a,b,focusId) {
    if(rangeMode)setRange(false);
    if(a>=0&&a>=b)return;
    if(b-a>300) { $('#feedback').textContent='選択範囲は300文字以内にしてください。';return; }
    $('#feedback').textContent='';
    const phrase=a<0?(a===-1?'写真':'写真の目印 '+(-a-1)):text.slice(a,b);
    const found=matches(a,b).filter(t=>!focusId||t.question.id===focusId);
    for(const word of sentence.children)word.classList.toggle('selected',+word.dataset.start<b&&+word.dataset.end>a);
    panel.hidden=false;
    panel.replaceChildren(button('閉じる',()=>{
      panel.hidden=true;
      [...sentence.children].forEach(w=>w.classList.remove('selected'));
    },'close'),element('b','「'+phrase+'」の質問 '+found.length+'件'));
    const source=$('#source');
    if(source?.value) {
      const key=source.value, label=source.selectedOptions[0].textContent;
      const info=element('div',label,'answer');
      info.append(button('ここに付け直す',()=>{
        if(source.value!==key)return;
        if(confirm('「'+phrase+'」に質問と回答・補足を引き継ぎますか？'))post('transfer',key,'',{position,start:a,end:b});
      },'primary'));
      panel.append(info);
    }
    found.forEach(t=>panel.append(renderThread(t)));
    if(editable) panel.append(element('small',$('#track').textContent));
    if(editable) panel.append(composer('＋ 新しい質問を書く','ask','', '',{position,start:a,end:b}));
  }
  const range=button('範囲指定',()=>setRange(!rangeMode));
  range.setAttribute('aria-pressed','false');
  section.addEventListener('keydown',event=>{
    if(event.key==='Escape' && rangeMode)setRange(false);
  });
  tools.append(range);
  for(const t of items) {
    const q=t.question;
    const open=()=>show(q.startAt,q.endAt,q.id);
    for(const m of t.messages.filter(m=>m.note)) {
      const note=element('div',m.note,'answer');
      note.append(button('元の回答を見る',open));
      $('.notes',section).append(note);
    }
  }
  sentence.replaceChildren();
  const pieces=new Intl.Segmenter('ja',{granularity:'word'}).segment(text);
  let dragged=false;
  for(const {segment,index} of pieces) {
    const end=index+segment.length;
    const word=element('span',segment);
    word.dataset.start=index;word.dataset.end=end;
    word.tabIndex=index===0?0:-1;
    word.setAttribute('role','button');
    word.onkeydown=e=>{
      if(e.key==='Enter'||e.key===' '){
        e.preventDefault();dragged=false;word.click();return;
      }
      const next={ArrowLeft:word.previousElementSibling,ArrowRight:word.nextElementSibling,
        Home:sentence.firstElementChild,End:sentence.lastElementChild}[e.key];
      if(next){e.preventDefault();word.tabIndex=-1;next.tabIndex=0;next.focus();}
    };
    const n=matches(index,end).length;
    if(n) {word.className='marked';word.title=n+'件の質問';}
    word.onclick=()=>{
      if(dragged)return;
      if(!rangeMode)return show(index,end);
      if(!first) {
        first=[index,end];word.classList.add('selected');range.textContent='終点を選択・やめる';return;
      }
      show(Math.min(first[0],index),Math.max(first[1],end));
    };
    sentence.append(word);
  }
  sentence.onpointerdown=()=>dragged=false;
  sentence.onmouseup=()=>{
    const s=getSelection();
    if(s.isCollapsed||!sentence.contains(s.anchorNode)||!sentence.contains(s.focusNode))return;
    dragged=true;
    const r=s.getRangeAt(0),before=document.createRange();
    before.selectNodeContents(sentence);before.setEnd(r.startContainer,r.startOffset);
    const a=before.toString().length;
    show(a,a+s.toString().length);
  };
  const phrases=new Set();
  for(const {question:q} of items) {
    const span=q.startAt+'-'+q.endAt;
    if(phrases.has(span))continue;
    phrases.add(span);
    const count=matches(q.startAt,q.endAt).length;
    tools.append(button(q.phrase+' 〈'+count+'件〉',()=>show(q.startAt,q.endAt),'word'));
  }
  if(editable)tools.append(button('文章を開いて質問する',()=>{
    const d=element('dialog',''),input=element('textarea','');
    input.value=text;input.readOnly=true;input.rows=6;
    input.setAttribute('aria-label','質問したい部分を選択');
    d.setAttribute('aria-label','文章を開いて質問する');
    const selection=element('p','','selection-info');
    selection.setAttribute('role','status');
    const open=button('選んだ部分の質問を見る・書く',()=>{
      if(!updateSelection())return;
      show(input.selectionStart,input.selectionEnd);
      d.close();panel.scrollIntoView({block:'nearest'});
    },'primary');
    function updateSelection() {
      const phrase=text.slice(input.selectionStart,input.selectionEnd);
      const size=phrase.length;
      open.disabled=!phrase.trim()||size>300;
      selection.textContent=!phrase.trim()?'質問したい部分を選んでください（1〜300文字）':
        size>300?size+'文字を選択中です。300文字以内に短くしてください。':
        '「'+phrase+'」を選択中（'+size+'文字）';
      return !open.disabled;
    }
    input.onselect=input.onselectionchange=input.onkeyup=updateSelection;
    updateSelection();
    const actions=element('div','','actions');
    actions.append(open,button('閉じる',()=>d.close()));
    d.append(element('h2','どの部分について質問しますか？'),
      element('p','単語の一部や、いくつかの言葉をまとめて選べます。下の文章をドラッグしてください。スマホでは長押しして範囲を調整します。'),
      input,selection,actions);
    section.append(d);d.onclose=()=>d.remove();d.showModal();
  }));
  section.openQuestion=q=>show(q.startAt,q.endAt,q.id);
  const restored=items.find(t=>'#q-'+t.question.id===location.hash);
  if(restored) {
    show(restored.question.startAt,restored.question.endAt,restored.question.id);
    requestAnimationFrame(()=>panel.scrollIntoView({block:'center'}));
  }
  renderTools(section,JSON.parse(section.dataset.tools),i=>{
    show(-2-i,-2-i);
    panel.scrollIntoView({block:'center'});
  });
  if(editable)setupProgress(section,JSON.parse(section.dataset.tools),position);
  const secs=Number(section.dataset.seconds);
  if(secs)tools.append(button('◷ '+clock(secs)+' 開始',()=>startTimer(secs,position)));
}
function setupProgress(section,settings,n) {
  const checked=settings.some(t=>t.type==='check');
  const area=element('div','','actions progress'),msg=element('small','');
  msg.setAttribute('role','status');
  let done=progress.some(p=>p.positionNo===n&&p.done);
  const toggle=button('',()=>update(done?'undo':'done'));
  area.append(toggle);
  area.append(msg);section.append(area);
  function paint() {
    toggle.textContent=done?'✓ 完了を取り消す':'できた';
    toggle.hidden=checked&&!done;
    toggle.setAttribute('aria-pressed',done);
    msg.textContent=done?'完了':checked?'チェックに合格すると完了します':'';
  }
  paint();
  let queue=Promise.resolve();
  function update(state){
    if(state==='editing') {
      if(!done)return;
      state='undo';
    }
    if(state==='undo')section.querySelectorAll('.check-results').forEach(r=>r.replaceChildren());
    if(state!=='seen'){done=['done','passed'].includes(state);paint();}
    if(!who){msg.textContent+='　ログインすると進捗を保存できます。';return;}
    queue=queue.then(()=>send('/g/'+id+'/progress',{state,revision:+rev,position:n}))
      .catch(()=>{msg.textContent='進捗を保存できませんでした。ページを開き直してください。'});
  }
  section.addEventListener('check-result',e=>update(e.detail));
  if(who) {
    const observer=new IntersectionObserver(entries=>{
      if(entries.some(e=>e.isIntersecting)){observer.disconnect();update('seen')}
    });
    observer.observe(section);
  }
  section.complete=()=>{if(!checked)update('done')};
}
document.querySelectorAll('.part').forEach(setup);
if($('#source'))$('#source').onchange=()=>{
  document.querySelectorAll('.panel').forEach(panel=>panel.hidden=true);
  document.querySelectorAll('.selected').forEach(word=>word.classList.remove('selected'));
};

function locateMatch() {
  const term=new URLSearchParams(location.search).get('q')?.trim().toLowerCase();
  if(!term||location.hash||term.length>100)return;
  const contains=s=>s.toLowerCase().includes(term);
  const item=threads.find(t=>contains(t.question.body)||t.messages.some(m=>contains(m.body)));
  if(item) {
    const part=$('.part[data-n="'+item.question.positionNo+'"]');
    part.openQuestion(item.question);
    $('.panel',part).scrollIntoView({block:'center'});
    return;
  }
  const part=[...document.querySelectorAll('.part')].find(s=>
    contains($('h2',s).textContent)||contains($('.sentence',s).textContent));
  if(part) {
    part.classList.add('found');
    part.scrollIntoView({block:'center'});
  }
}
locateMatch();
