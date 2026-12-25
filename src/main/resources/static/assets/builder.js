'use strict';
function preset(type,example) {
  const check=(kind,label,extra)=>({kind,label,required:true,min:'',max:'',prefix:'',format:'any',ext:'',name:'',mb:'',hint:'',...extra});
  const rows={
    scale:[{label:'玉ねぎ',amount:'1',unit:'個'},{label:'水',amount:'400',unit:'mL'}],
    cost:[{label:'乗車券',price:'800',qty:'2'},{label:'入場料',price:'500',qty:'2'}],
    formula:[{label:'交通費',op:'＋',amount:'2000'},{label:'食事代',op:'＋',amount:'1500'}],
    branch:[{label:'まだかたい',help:'少し長めに炒めてから、もう一度様子を見ます。'},{label:'やわらかくなった',help:'次の手順へ進みます。'}],
    check:[check('file','提出ファイル',{ext:'java',name:'Main.java',mb:'2',hint:'保存した場所を確認しましょう。'}),check('text','学籍番号',{min:'4',max:'8',format:'alnum'})]
  };
  const t={type,title:toolNames[type],details:true,base:'2',total:type==='share'?'1000':'13',size:type==='share'?'3':'6',round:'up',rows:rows[type]||[]};
  if(!example) {
    t.title='';t.total='';t.size='';t.base='';
    if(t.rows.length){
      if(type==='check')t.rows=[check('text','',{})];
      else t.rows=t.rows.slice(0,type==='formula'?2:1).map(r=>Object.fromEntries(Object.keys(r).map(k=>[k,k==='op'?'＋':''])));
    }
  }
  return t;
}
function buildTools(root,tools,change,seconds) {
  const group=element('details','','picker'),list=element('div',''),menu=element('div','','tool-menu');
  const count=element('summary','＋ 道具を追加');
  count.append(element('small','タイマー・計算・入力チェック・写真など'));
  const timerBox=element('div','','toolbox');
  const duration=field(timerBox,'タイマー（秒）','number',seconds||0);
  duration.className='seconds';duration.min=1;duration.max=86400;duration.step=1;duration.required=true;
  function setTimer(value) {
    duration.value=value;
    duration.disabled=timerBox.hidden=value===0;
  }
  setTimer(seconds);
  const timeHint=element('small','');
  duration.oninput=()=>{timeHint.textContent=duration.validity.valid?
    Math.floor(duration.value/60)+'分'+duration.value%60+'秒':'1〜86400秒で入力してください'};
  duration.oninput();
  timerBox.append(timeHint,confirmRemoval('タイマーを外す','この手順のタイマーと設定した時間を外します。',()=>{setTimer(0);update();count.focus()}));
  function refresh() {
    for(const b of menu.children) {
      const type=b.dataset.type;
      b.disabled=type==='timer'?!timerBox.hidden:tools.length>=8||
        (['photo','check'].includes(type)&&tools.some(t=>t.type===type));
    }
    list.replaceChildren();
    tools.forEach((t,i)=>list.append(configure(t,i)));
  }
  function update() {refresh();change();}
  const blank=element('input','');blank.type='checkbox';
  const mode=element('label','');mode.append(blank,' 空欄から作る（通常は見本付き）');
  for(const [type,label] of Object.entries({timer:'タイマー',...toolNames})) {
    const b=button(label,()=>{
      if(type==='timer'){setTimer(blank.checked?'':180);duration.oninput()}
      else tools.push(preset(type,!blank.checked));
      group.open=false;update();
      const input=type==='timer'?duration:$('input',list.lastElementChild);
      input.focus();if(input.type==='text')input.select();
    });
    b.dataset.type=type;menu.append(b);
  }
  group.append(count,mode,menu,element('small','タイマーは1つ、ほかの道具は合計8個まで。写真と入力チェックは各1つです。'),button('閉じる',()=>{group.open=false;count.focus()}));
  root.append(group,timerBox,list);
  function configure(t,index) {
    const card=element('div','','toolbox');
    const header=element('div','','line');
    const effect=t.type==='photo'?'写真とすべての目印を外します。':'この道具と入力した設定を外します。';
    header.append(element('strong',toolNames[t.type]),confirmRemoval('道具を外す',effect+'編集中は「元に戻す」で復元できます。',()=>{
      tools.splice(index,1);update();count.focus();
    }));
    card.append(header);
    function input(target,obj,key,title,kind='text',required=true) {
      const label=element('label',title);
      let c;
      if(typeof kind==='object') {
        c=element('select','');
        for(const [v,l] of Object.entries(kind)) c.add(new Option(l,v));
      } else {
        c=element('input','');c.type=kind;c.maxLength=key==='help'?500:100;
        if(kind==='number'){c.min=key==='base'||key==='size'?'1':'0';c.max='1000000000';c.step=['base','total','size','qty','price'].includes(key)?'1':'any';}
      }
      if(kind==='checkbox')c.checked=obj[key];
      else {c.value=obj[key]??'';c.required=required;}
      c.oninput=()=>{obj[key]=kind==='checkbox'?c.checked:c.value};
      if(key==='kind')c.oninput=event=>{
        event.stopPropagation();
        obj.kind=c.value;obj.min=obj.max=obj.prefix='';obj.format='any';update();
      };
      label.append(c);target.append(label);
      return c;
    }
    input(card,t,'title','表示する見出し');
    if(t.type==='photo') {
      photoEditor(card,t,change);return card;
    }
    const values=element('div','','values');card.append(values);
    if(t.type==='scale')input(values,t,'base','基準の人数','number');
    if(t.type==='share'||t.type==='packs') {
      const share=t.type==='share';
      input(values,t,'total',share?'総額（円）':'必要な数','number');
      input(values,t,'size',share?'人数':'袋の個数','number');
      if(share)input(values,t,'round','端数',{up:'切り上げ',down:'切り捨て'});
    }
    if(['cost','scale','formula'].includes(t.type))input(values,t,'details','内訳を表示','checkbox');
    t.rows.forEach((r,i)=>{
      const line=element('div','','values config');
      if(t.type==='formula'&&i)input(line,r,'op','演算',{ '＋':'＋','−':'−','×':'×','÷':'÷' });
      input(line,r,'label',t.type==='branch'?'選択肢':'項目名');
      if(t.type==='branch')input(line,r,'help','選んだときの説明');
      if(['scale','formula'].includes(t.type))input(line,r,'amount','数値','number');
      if(t.type==='scale')input(line,r,'unit','単位');
      if(t.type==='cost'){input(line,r,'price','単価','number');input(line,r,'qty','個数','number');}
      if(t.type==='check') {
        input(line,r,'kind','種類',{text:'文字',number:'数値',file:'ファイル'});
        input(line,r,'required','必須','checkbox');
        if(r.kind==='file') {
          input(line,r,'ext','拡張子（カンマ区切り）','text',false);
          input(line,r,'name','指定ファイル名','text',false);
          const mb=input(line,r,'mb','上限 MB','number',false);
          mb.min='0.000001';
          const validateSize=()=>mb.setCustomValidity(mb.validity.rangeUnderflow?'容量は0.000001 MB以上にしてください。':'');
          mb.addEventListener('input',validateSize);validateSize();
        } else {
          const min=input(line,r,'min',r.kind==='text'?'最小文字数':'最小値','number',false);
          const max=input(line,r,'max',r.kind==='text'?'最大文字数':'最大値','number',false);
          if(r.kind==='text')min.step=max.step='1';
          function validateRange(){
            for(const field of [min,max])field.setCustomValidity(field.validity.stepMismatch?'文字数は整数で入力してください。':'');
            if(max.valueAsNumber<min.valueAsNumber)max.setCustomValidity('最大値は最小値以上にしてください。');
          }
          line.addEventListener('input',validateRange);validateRange();
          if(r.kind==='text'){
            input(line,r,'format','書式',{any:'指定なし',digits:'半角数字',alnum:'半角英数字'});
            input(line,r,'prefix','先頭の文字','text',false);
          }
        }
        input(line,r,'hint','修正のヒント','text',false);
      }
      if(t.rows.length>(t.type==='formula'?2:1))line.append(confirmRemoval('行を外す','この行の項目と設定を外します。',()=>{t.rows.splice(i,1);update()}));
      card.append(line);
    });
    if(t.rows.length&&t.rows.length<20)card.append(button('＋ 項目を追加',()=>{
      t.rows.push(preset(t.type,false).rows[0]);update();
    }));
    return card;
  }
  refresh();
  return ()=>tools;
}
