'use strict';
const toolNames={scale:'分量を換算',cost:'合計金額',packs:'購入数',share:'割り勘',formula:'計算式',check:'入力チェック',branch:'困ったときの分岐',photo:'写真と目印'};

function renderTools(section,tools,onPhoto) {
  for(const tool of tools) {
    const box=element('div','','toolbox');
    box.append(element('h3',tool.title||toolNames[tool.type]));
    section.append(box);
    if(tool.type==='photo') {
      if(tool.image) {
        const view=photoView(box,tool,onPhoto);
        if(onPhoto)box.append(button('写真について質問を見る',()=>onPhoto(-1)));
      } else box.append(element('p','写真を選んでください。'));
    }
    else if(tool.type==='check')checkForm(box,tool);
    else if(tool.type==='branch')branch(box,tool);
    else calculator(box,tool);
  }
}

function field(node,label,type,value='') {
  const wrap=element('label',label), input=element('input','');
  input.type=type;
  input.value=value;
  if(type==='number') {input.min=0;input.step='any';}
  wrap.append(input);node.append(wrap);return input;
}
function fmt(n) { return n.toLocaleString('ja-JP',{maximumFractionDigits:5}); }
function calculator(box,t) {
  const inputs=element('div','','values'),output=element('div','','result');
  output.setAttribute('aria-live','polite');
  box.append(inputs,output);
  const count=(label,v)=>field(inputs,label,'number',v);
  const rows=t.rows;
  const rowsWithQuantity=()=>rows.map(r=>count(r.label+'（単価 '+r.price+'円）',r.qty));
  let numbers=[];
  switch(t.type) {
    case 'scale':numbers=[count('作る人数',t.base)];break;
    case 'packs':numbers=[count('必要な数',t.total),count('1袋の個数',t.size)];break;
    case 'share':numbers=[count('総額（円）',t.total),count('人数',t.size)];break;
    case 'cost':numbers=rowsWithQuantity();break;
    case 'formula':numbers=rows.map((r,i)=>count((i?r.op+' ':'')+r.label,r.amount));break;
  }
  const initial=numbers.map(n=>n.value);
  box.append(button('初期値に戻す',()=>{
    numbers.forEach((n,i)=>n.value=initial[i]);draw();
  }));
  function draw() {
    output.replaceChildren();
    const values=numbers.map(n=>n.valueAsNumber);
    const [a,b]=values;
    const line=(title,value)=>{
      const row=element('div','','line');
      row.append(element('span',title),element('b',value));output.append(row);
    };
    const hint=text=>output.replaceChildren(element('p',text,'warn'));
    if(values.some(n=>!Number.isFinite(n)||n<0||n>1e9))return hint('0〜10億の数値を入力してください。');
    if(t.type!=='formula'&&values.some(n=>!Number.isInteger(n)))return hint('整数で入力してください。');
    switch(t.type) {
      case 'scale':
        if(!a||!Number(t.base))return hint('人数は1以上にしてください。');
        for(const r of rows)line(r.label,fmt(Number(r.amount)*a/t.base)+' '+r.unit);
        if(t.details)line('倍率',a+'人 ÷ '+t.base+'人');
        break;
      case 'packs':
        if(!b)return hint('1袋の個数は1以上にしてください。');
        line('購入する袋数',fmt(Math.ceil(a/b))+' 袋');
        line('余る数',fmt(Math.ceil(a/b)*b-a)+' 個');break;
      case 'share': {
        if(!b)return hint('人数は1以上にしてください。');
        const price=t.round==='up'?Math.ceil(a/b):Math.floor(a/b);
        line('1人あたり',fmt(price)+' 円');
        line(price*b>=a?'余り':'不足',fmt(Math.abs(price*b-a))+' 円');break;
      }
      case 'cost': {
        let total=0;
        rows.forEach((r,i)=>{
          const amount=Number(r.price)*values[i];total+=amount;
          if(t.details)line(r.label,fmt(amount)+' 円');
        });
        if(!Number.isSafeInteger(total))return hint('整数の円で扱える範囲にしてください。');
        line('合計',fmt(total)+' 円');break;
      }
      case 'formula': {
        let result=a;
        for(let i=1;i<values.length;i++) {
          const op=rows[i].op,n=values[i],prev=result;
          if(op==='÷'&&!n)return hint('0で割ることはできません。');
          result=op==='＋'?prev+n:op==='−'?prev-n:op==='×'?prev*n:prev/n;
          if(!Number.isFinite(result)||Math.abs(result)>Number.MAX_SAFE_INTEGER)return hint('計算結果が大きすぎます。');
          if(t.details)line(fmt(prev)+' '+op+' '+fmt(n),fmt(result));
        }
        line('上から順に計算',fmt(result));
      }
    }
  }
  inputs.oninput=draw;draw();
}

function branch(box,t) {
  const choices=element('div','','actions'),help=element('div','','answer');
  help.hidden=true;
  for(const row of t.rows) {
    const choice=button(row.label,()=>{
      help.replaceChildren(element('p',row.help),button('もう一度確認する',()=>{
        choices.hidden=false;help.hidden=true;choice.focus();
      }));
      choices.hidden=true;help.hidden=false;$('button',help).focus();
    });
    choices.append(choice);
  }
  box.append(choices,help);
}

function inspect(input,r) {
  const v=input.value.trim(),n=input.valueAsNumber;
  if(input.validity.badInput)return '数値で入力してください。';
  if(!v)return r.required?'入力してください。':'省略しました';
  if(r.kind==='file') {
    const f=input.files[0];
    const ext=r.ext.split(',').map(s=>s.trim().replace(/^\./,'').toLowerCase()).filter(Boolean);
    if(ext.length&&!ext.some(x=>f.name.toLowerCase().endsWith('.'+x)))return '拡張子は '+ext.join('、')+' です。';
    if(r.name&&f.name!==r.name)return 'ファイル名を '+r.name+' にしてください。';
    if(r.mb&&f.size>Number(r.mb)*1024*1024)return r.mb+' MB以内にしてください。';
  } else {
    const len=r.kind==='number'?n:Array.from(v).length;
    const unit=r.kind==='number'?'':'文字';
    if(r.min!==''&&len<Number(r.min))return r.min+unit+'以上にしてください。';
    if(r.max!==''&&len>Number(r.max))return r.max+unit+'以下にしてください。';
    if(r.prefix&&!v.startsWith(r.prefix))return '先頭を「'+r.prefix+'」にしてください。';
    if(r.format==='digits'&&!/^[0-9]+$/.test(v))return '半角数字のみで入力してください。';
    if(r.format==='alnum'&&!/^[a-zA-Z0-9]+$/.test(v))return '半角英数字のみで入力してください。';
  }
  return '';
}
function checkForm(box,t) {
  const fields=t.rows.map(r=>field(box,r.label+(r.required?'（必須）':'（任意）'),r.kind));
  if(t.rows.some(r=>r.kind==='file'))box.append(element('small','ファイル名、拡張子と容量を端末内で確認します。ファイルは送信しません。'));
  const results=element('div','');
  results.setAttribute('aria-live','polite');
  const emit=status=>box.dispatchEvent(new CustomEvent('check-result',{bubbles:true,detail:status}));
  results.classList.add('check-results');
  box.append(confirmRemoval('入力をリセット','このチェックの入力内容と結果を消し、手順を未完了に戻します。',()=>{
    fields.forEach(f=>f.value='');results.replaceChildren();emit('undo');
  }));
  for(const f of fields)f.oninput=()=>{results.replaceChildren();emit('editing')};
  box.append(button('入力を確認する',()=>{
    const lines=[],errors=[];
    fields.forEach((f,i)=>{
      const rule=t.rows[i],issue=inspect(f,rule),ok=!issue||issue==='省略しました';
      const row=element('p',(ok?'✓ ':'要確認　')+rule.label+'　'+(issue||'OK'),ok?'':'warn');
      if(!ok) {
        if(rule.hint)row.append(element('small','　'+rule.hint));
        row.append(button('直す',()=>f.focus()));errors.push(row);
      } else lines.push(row);
    });
    results.replaceChildren(element('h3',errors.length?errors.length+'項目を確認してください':'チェックに合格しました'),...errors,...lines);
    if(errors.length)results.append(button('注意を確認して先へ進む',()=>{
      emit('skipped');
      const next=box.closest('.part')?.nextElementSibling;
      if(next?.matches('.part'))next.scrollIntoView();
      else results.append(element('p','この手順は未完了として扱います。'));
    }));
    emit(errors.length?'failed':'passed');
  },'primary'),results);
}

function clock(s) { return Math.floor(s/60)+':'+String(s%60).padStart(2,'0'); }
const timer=$('#timer');
let active, audio;
function stopTimer() {
  clearInterval(active);active=null;timer.hidden=true;
  audio?.close();audio=null;
}
function startTimer(seconds,n) {
  if(active&&!confirm('動いているタイマーを入れ替えますか？'))return;
  stopTimer();
  let end=Date.now()+seconds*1000;
  let sound=false;
  const display=element('b','');
  const bell=button('終了音 OFF',()=>{
    audio??=new AudioContext();audio.resume();sound=!sound;bell.textContent=sound?'終了音 ON':'終了音 OFF';
  });
  const close=button('中止',()=>{
    if(active===null)document.querySelectorAll('.part')[n-1]?.complete?.();
    stopTimer();
  });
  function draw() {
    const left=Math.max(0,Math.ceil((end-Date.now())/1000));
    display.textContent='手順 '+n+'　'+(left?clock(left):'時間です');
    if(!left){
      clearInterval(active);active=null;close.textContent='できた';
      if(sound){
        const tone=audio.createOscillator(),volume=audio.createGain();
        tone.frequency.value=660;volume.gain.value=0.14;
        tone.connect(volume).connect(audio.destination);tone.start();tone.stop(audio.currentTime+0.6);
      }
    }
  }
  const extend=s=>{end=Math.max(end,Date.now())+s*1000;close.textContent='中止';if(!active)active=setInterval(draw,250);draw()};
  timer.hidden=false;
  timer.replaceChildren(display,bell,button('＋30秒',()=>extend(30)),button('＋1分',()=>extend(60)),button('最初から',()=>{end=Date.now();extend(seconds)}),close);
  active=setInterval(draw,250);draw();
}
