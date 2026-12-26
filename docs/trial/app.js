'use strict';
const view=$('#view'),key='minna-guide.trial.1';
const el=element,btn=button;
function step(title,body,tools=[],seconds=0){
  return {title,body,tools,seconds,questions:[],done:false};
}
function samples(){
  const onion=step('玉ねぎを炒める','玉ねぎを薄切りにし、中火でしんなりするまで炒めます。',[preset('branch',true)],300);
  onion.questions.push({sample:true,phrase:'しんなり',start:onion.body.indexOf('しんなり'),body:'火を止める目安はありますか？',by:'読み手',messages:[
    {sample:true,answer:true,by:'作成者',body:'端が透き通り、箸で持ち上げると曲がるくらいです。'}]});
  return [{title:'玉ねぎたっぷりのカレー',topic:'料理',summary:'甘みを引き出す炒め方と、火を止める目安を覚えよう。',steps:[
    step('材料をそろえる','人数に合わせて材料を用意します。',[preset('scale',true)]),onion,
    step('野菜を煮込む','野菜がやわらかくなったら火を止め、ルウを溶かして仕上げます。')]},
    {title:'Javaの課題を提出する',topic:'IT・学習',summary:'ファイル名と学籍番号を提出前に確認。',steps:[step('提出物を確認する','Main.java と半角英数字の学籍番号を確認します。ファイルは端末内で確認し、送信しません。',[preset('check',true)])]},
    {title:'日帰り旅行の予算を決める',topic:'お出かけ',summary:'交通費や入場料を合計し、割り勘を試そう。',steps:[step('旅費を計算する','合計金額を確認し、割り勘の総額に入力してください。',[preset('cost',true),preset('share',true)])]}];
}
function practiceGuide(){
  return {practice:true,title:'持ち物チェックのコツ',topic:'暮らし',
    summary:'削除を試せる公開済みの自作ガイドです。タイトル下から削除できます。',
    steps:[step('出かける前に','鍵、財布、スマホの順に確認します。')]};
}
let initialized=false;
let guides=samples(),current=-1,editing=false,dirty=false;
try{const data=JSON.parse(localStorage.getItem(key));if(data){guides=data.guides;initialized=data.practiceAdded;
    // 旧体験版で投稿した内容を残し、見本だけを区別する。
    if(data.role){
      const example=samples()[0].steps[1].questions[0];
      const q=guides[0].steps[1].questions.find(x=>x.body===example.body&&x.start===example.start);
      if(q){
        q.sample=true;
        const m=q.messages.find(x=>x.answer&&x.body===example.messages[0].body);
        if(m)m.sample=true;
      }
    }}}catch{}
// 初回と旧版からの移行時だけ追加し、削除後の再読み込みでは戻さない。
if(!initialized&&!guides.some(g=>g.practice))guides.push(practiceGuide());
function save(){
  try{localStorage.setItem(key,JSON.stringify({guides,practiceAdded:true}));$('#notice').textContent=''}
  catch{$('#notice').textContent='保存容量が足りないか、ブラウザの保存が無効です。変更はこの画面でのみ有効です。'}
}
function leave(){return !dirty||confirm('入力途中の文章を破棄して移動しますか？')}
window.onbeforeunload=e=>{if(dirty){e.preventDefault();e.returnValue=true}};
function page(i=-1){
  current=i;editing=false;dirty=false;stopTimer();view.replaceChildren();scrollTo(0,0);
  view.className=i<0?'':'paper';
}
$('.brand').onclick=e=>{e.preventDefault();if(leave())home()};
$('#new').onclick=()=>{if(leave())create()};
$('#reset').onclick=()=>{if(confirm('作ったガイドと投稿をすべて消し、最初の見本に戻しますか？')){guides=[...samples(),practiceGuide()];save();home()}};
const sampleCount=samples().length;
function guideType(i){
  if(i<sampleCount)return '見本';
  if(guides[i].private)return '自作・自分だけ';
  return guides[i].draft?'自作・下書き':'自作・公開済み（体験版）';
}
$('#mine').onclick=()=>{if(leave())myPage()};
function myPage(){
  page();
  view.className='paper';
  const trash=el('details'),own=el('section');
  const count=guides.filter(g=>g.deleted).length;
  trash.append(el('summary','ごみ箱　'+count+'件'));
  if(!count)trash.append(el('p','ごみ箱は空です。'));
  guides.forEach((g,i)=>{
    if(i<sampleCount)return;
    if(g.deleted){
      const row=el('div','','tip');
      row.append(el('strong',g.title),btn('自分だけに復元',()=>{
        g.deleted=false;g.private=true;save();read(i);
      }));
      trash.append(row);
    }else{
      own.append(btn(g.title+'（'+guideType(i)+'）',()=>g.draft?create(i):read(i)));
    }
  });
  view.append(btn('← 一覧へ',()=>home()),el('h1','マイページ'),trash,el('h2','自分のガイド'),own);
}
function home(message=''){
  page();
  if(message){
    const notice=el('div',message,'tip');
    notice.setAttribute('role','status');
    notice.append(btn('マイページでごみ箱を見る',()=>{myPage();$('details',view).open=true}));
    view.append(notice);
  }
  const hero=el('section','','hero'),intro=el('div'),img=el('img');
  img.src='./trial/book.svg';img.alt='';
  intro.append(el('small','登録不要　／　ブラウザ体験版','eyebrow'),el('h1','みんなの疑問から、\n育つガイド。'),el('p','「しんなり」ってどのくらい？ 読み手の疑問に寄せられた回答を、手順に残してみましょう。'),btn('カレーの手順を試す',()=>{read(0);$('#q1').showExample();$('#s1').scrollIntoView()},'primary'));
  hero.append(intro,img);
  const help=el('section','','how');
  help.append(el('h2','体験版の使い方'),el('p','この画面では、読み手と作成者の両方の操作を試せます。'));
  const steps=el('ol');
  for(const [title,detail] of [
    ['言葉を選ぶ','カレーの例では「しんなり」の質問が開きます。ほかの言葉も押せます。'],
    ['回答を採用する','回答の下で「手順に補足として採用」を押します。'],
    ['手順を見直す','質問を閉じても、回答が説明の下に残ります。']
  ]){
    const item=el('li');item.append(el('strong',title),el('p',detail));steps.append(item);
  }
  help.append(steps,el('p','ボタン内の「作成者限定」は、Java版でそのガイドを作った人だけが使える操作です。'));
  const shelf=el('section','','shelf'),search=el('input'),list=el('div');
  search.type='search';search.placeholder='ガイドや質問を検索';search.setAttribute('aria-label',search.placeholder);
  const drafts=el('section');
  function show(){
    list.replaceChildren();
    drafts.replaceChildren(el('h3','自分の下書き'));
    guides.forEach((g,i)=>{
      if(g.deleted||g.private)return;
      const words=[g.title,g.summary,g.topic,...g.steps.flatMap(s=>[s.title,s.body,...s.questions.flatMap(q=>[q.body,...q.messages.map(m=>m.body)])])];
      if(!words.join(' ').toLowerCase().includes(search.value.trim().toLowerCase()))return;
      const tile=btn('',()=>g.draft?create(i):read(i),'tile'),text=el('div');tile.dataset.topic=g.topic;
      text.append(el('small',guideType(i)+'　｜　'+g.topic),el('h3',g.title),el('span',g.summary));
      tile.append(el('i'),text,el('b','↗'));if(g.practice)list.prepend(tile);else (g.draft?drafts:list).append(tile);
    });
    drafts.hidden=drafts.children.length===1;
    if(!list.children.length&&drafts.hidden)list.append(el('p','該当するガイドがありません。'));
  }
  search.oninput=show;show();shelf.append(el('h2','ガイド一覧'),el('p','「自作・公開済み」は開いて削除できます。見本の3件は残ります。公開・削除はこのブラウザ内だけです。','guideHint'),search,drafts,list);view.append(hero,help,shelf);
}
function removal(i){
  const g=guides[i];
  if(g.draft){
    const drop=confirmRemoval('下書きを削除','この下書きと編集中の変更を削除します。元には戻せません。',()=>{
      guides.splice(i,1);save();home();
    });
    drop.querySelector('button:last-child').textContent='削除を確定';
    return restricted(drop);
  }
  const remove=confirmRemoval('ガイドを削除','「'+g.title+'」を質問や回答と一緒にごみ箱に移します。マイページから自分だけが見られる状態で復元できます。',()=>{
    g.deleted=true;save();home('「'+g.title+'」をごみ箱に移しました。');
  });
  return restricted(remove);
}
function create(i=-1){
  const draft=guides[i];
  page();editing=true;view.className='paper';
  const form=el('form'),steps=el('div'),topic=el('select');
  view.append(el('h1',draft?'下書きを編集':'ガイドを書く'));
  if(draft)view.append(removal(i));
  view.append(el('p','途中で保存するなら「下書き保存」。完成したら「体験版で公開」で一覧に載ります。ほかの人には見えません。','tip'),form);
  form.oninput=()=>dirty=true;
  const title=field(form,'タイトル','text'),summary=field(form,'紹介文（任意）','text');
  title.required=true;title.maxLength=90;summary.maxLength=240;summary.placeholder='一覧に表示されます。例：玉ねぎの炒め方を写真で紹介';
  for(const name of ['料理','IT・学習','暮らし','お出かけ','仕事・就活','趣味・DIY','スポーツ・運動','その他'])topic.add(new Option(name,name));
  const label=el('label','カテゴリー');label.append(topic);form.append(label,steps);
  function number(){[...steps.children].forEach((x,i)=>{$('legend',x).textContent='手順 '+(i+1);$('.remove',x).hidden=steps.children.length===1})}
  if(draft){title.value=draft.title;summary.value=draft.summary;topic.value=draft.topic}
  function add(previous){
    const box=el('fieldset'),body=el('textarea'),tools=el('div');
    box.append(el('legend'));const heading=field(box,'見出し','text');heading.required=body.required=true;body.rows=3;body.maxLength=3000;
    const label=el('label','説明');label.append(body);
    const remove=confirmRemoval('手順を削除','この手順と道具を外します。',()=>{box.remove();number()});remove.classList.add('remove');
    box.append(label,tools,remove);steps.append(box);number();
    heading.value=previous?.title||'';body.value=previous?.body||'';
    const settings=buildTools(tools,structuredClone(previous?.tools||[]),()=>dirty=true,previous?.seconds||0);
    box.read=()=>step(heading.value.trim(),body.value.trim(),settings(),Number($('.seconds',box).value));
  }
  if(draft)draft.steps.forEach(add);else add();
  const publish=el('button','体験版で公開','primary');
  const saveDraft=el('button','下書き保存');
  saveDraft.formNoValidate=true;
  form.append(btn('＋ 手順を追加',()=>{add();dirty=true}),saveDraft,publish,btn('戻る',()=>{if(leave())home()}));
  form.onsubmit=e=>{
    e.preventDefault();
    const pending=e.submitter!==publish;
    const rows=[...steps.children].map(x=>x.read());
    if(!title.value.trim())return alert('タイトルを入力してください。');
    if(!pending){
      if(rows.some(s=>!s.title||!s.body))return alert('見出しと説明を入力してください。');
      if(rows.some(s=>s.tools.some(t=>t.type==='photo'&&!t.image)))return alert('写真を選んでください。');
    }
    const index=draft?i:guides.length;
    guides[index]={title:title.value.trim(),summary:summary.value,topic:topic.value,steps:rows,draft:pending};
    save();
    if(pending){home();$('.shelf').scrollIntoView()}else read(index);
  };
}

function restricted(control){
  const target=control.querySelector('summary')||control;
  target.classList.add('restricted');
  target.replaceChildren(el('span','作成者限定','badge'),el('span',target.textContent));
  return control;
}
function read(i){
  page(i);
  const g=guides[i],summary=el('p'),progress=el('meter');
  function update(){
    const qs=g.steps.flatMap(s=>s.questions);
    progress.max=g.steps.length;progress.value=g.steps.filter(s=>s.done).length;
    summary.textContent='完了 '+progress.value+' / '+progress.max+'　質問 '+qs.length+'件　回答待ち '+qs.filter(q=>!q.messages.some(m=>m.answer)).length+'件　採用 '+qs.flatMap(q=>q.messages).filter(m=>m.note).length+'件';
  }
  update();
  view.append(btn('← 一覧へ',()=>{if(leave())home()}),el('h1',g.title),el('p','手順の言葉を押すと質問できます。赤い言葉は質問あり。「作成者限定」の操作も体験できます。','tip'),summary,progress);
  const title=$('h1',view);
  if(i<sampleCount){
    title.after(el('p','見本は削除できません。一覧で自作ガイドを選んでください。削除したガイドはマイページのごみ箱にあります。','guideHint'));
  }else{
    const status=el('p',guideType(i)+'　このブラウザ内だけに表示されます。','guideHint');
    title.after(status,removal(i));
    if(g.private)status.after(restricted(btn('体験版で再公開',()=>{
      if(!leave())return;
      g.private=false;save();read(i);
    },'primary')));
  }
  g.steps.forEach((s,n)=>renderStep(s,n,update));
}
function renderStep(s,n,update){
  const box=el('section','','part'),sentence=el('p','','sentence'),notes=el('div'),panel=el('div','','panel');
  box.id='s'+n;panel.id='q'+n;panel.hidden=true;
  box.style.scrollMarginTop='100px';
  box.append(el('h2',(n+1)+'　'+s.title),sentence,notes,panel);view.append(box);
  const words=[...new Intl.Segmenter('ja',{granularity:'word'}).segment(s.body)];
  const first=words.find(w=>w.isWordLike)||words[0];
  panel.reopen=()=>open(s.last||s.questions[0]||{start:first.index,phrase:first.segment});
  panel.showExample=()=>open({start:s.body.indexOf('しんなり'),phrase:'しんなり'});
  function draw(){
    notes.replaceChildren();sentence.replaceChildren();
    for(const {index,segment,isWordLike} of words){
      if(!isWordLike){sentence.append(segment);continue}
      const word=btn(segment,()=>{if(leave())open({start:index,phrase:segment})});
      if(s.questions.some(q=>q.start===index))word.classList.add('marked');
      if(!panel.hidden&&s.last?.start===index)word.classList.add('selected');
      sentence.append(word);
    }
    for(const q of s.questions)for(const m of q.messages)if(m.note)
      notes.append(el('p','「'+q.phrase+'」の補足　'+m.body,'tip'));
    update();
  }
  function open({start,phrase}){
    dirty=false;
    for(const p of view.querySelectorAll('.panel:not([hidden])'))p.closePanel();
    s.last={start,phrase};panel.hidden=false;panel.replaceChildren();draw();
    function refresh(){save();panel.reopen()}
    function compose(label,submit){
      const formAnchor=btn(label,()=>{
        if(!leave())return;
        dirty=false;panel.querySelector('form')?.remove();
        const form=el('form'),input=el('textarea');
        input.placeholder=label;input.required=true;input.maxLength=500;input.oninput=()=>dirty=true;
        form.append(input,el('button','送信','primary'),btn('やめる',()=>{form.remove();dirty=false}));
        form.onsubmit=e=>{e.preventDefault();if(input.value.trim()){submit(input.value.trim());refresh()}};
        form.addEventListener('click',e=>e.stopPropagation());
        formAnchor.after(form);input.focus();
      });
      return formAnchor;
    }
    panel.append(el('h3','「'+phrase+'」への質問'),btn('閉じる',()=>{if(leave())panel.closePanel()}),compose('質問を書く',body=>s.questions.push({start,phrase,body,by:'あなた',messages:[]})));
    const related=s.questions.filter(q=>q.start===start);
    if(!related.length)panel.append(el('p','まだ質問はありません。「質問を書く」から最初の質問を投稿できます。'));
    for(const q of related){
      const thread=el('div','','thread');panel.append(thread);
      thread.append(el('small',q.by+' の質問'),el('h3',q.body),btn(q.like?'気になるを解除':'私も気になる',()=>{if(leave()){q.like=!q.like;refresh()}}));
      if(!q.sample)thread.append(confirmRemoval('質問を取り消す','回答と返信も消えます。',()=>{s.questions.splice(s.questions.indexOf(q),1);refresh()}));
      if(q.sample&&q.messages.some(m=>m.answer))thread.append(el('p',q.messages.some(m=>m.note)?'採用しました。「閉じる」を押しても補足は手順に残ります。':'下の回答を採用して、手順に補足を付けてみましょう。','example'));
      for(const m of [...q.messages].sort((a,b)=>Number(b.answer)-Number(a.answer))){
        const row=el('div','',m.answer?'answer':'reply');
        row.append(el('strong',(m.answer?'回答':'返信')+' ・ '+m.by+(m.note?'　採用済み':'')),el('p',m.body));
        if(m.answer){
          const adopt=btn(m.note?'補足を外す':'手順に補足として採用',()=>{
            if(!leave())return;
            m.note=!m.note;refresh();
            (m.note?notes:panel).scrollIntoView({block:'center'});
          },'primary');
          row.append(restricted(adopt));
        }
        if(!m.sample)row.append(confirmRemoval('投稿を取り消す','この投稿を削除します。',()=>{q.messages.splice(q.messages.indexOf(m),1);refresh()}));
        thread.append(row);
      }
      for(const answer of [true,false])thread.append(compose(answer?'回答を書く':'返信を書く',body=>q.messages.push({body,answer,by:'あなた'})));
    }
  }
  panel.closePanel=()=>{dirty=false;panel.hidden=true;draw()};
  notes.setAttribute('aria-live','polite');
  draw();
  renderTools(box,s.tools,i=>{if(leave()){open({start:i-1000,phrase:i<0?'写真全体':'目印 '+(i+1)});panel.scrollIntoView({block:'center'})}});
  if(s.seconds)box.append(btn('タイマーを開始 '+clock(s.seconds),()=>startTimer(s.seconds,n+1)));
  const done=btn('',()=>{s.done=!s.done;sync()});
  function sync(){done.textContent=s.done?'✓ 完了を取り消す':'この手順を完了';update();save()}
  box.complete=()=>{if(!done.disabled){s.done=true;sync()}};
  done.disabled=!s.done&&s.tools.some(t=>t.type==='check');
  box.addEventListener('check-result',e=>{done.disabled=!['passed','skipped'].includes(e.detail);if(done.disabled)s.done=false;sync()});
  box.append(done);done.textContent=s.done?'✓ 完了を取り消す':'この手順を完了';
}
home();

