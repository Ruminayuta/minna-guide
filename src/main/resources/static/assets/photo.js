'use strict';
// 位置は表示サイズに依存しないよう写真の幅・高さに対する比率で保存する。
function photoView(host,t,onMark) {
  const canvas=element('canvas','','photo');
  canvas.setAttribute('aria-label',t.title||'手順の写真');
  const legend=element('div','','actions'),caption=element('p','','answer');
  caption.hidden=true;caption.setAttribute('aria-live','polite');
  const image=new Image(),ctx=canvas.getContext('2d');
  const badges=[];
  function select(i) {
    caption.hidden=false;caption.textContent=t.rows[i].help;
    if(onMark)onMark(i);
  }
  function draw() {
    if(!image.naturalWidth)return;
    canvas.width=image.naturalWidth;canvas.height=image.naturalHeight;
    ctx.drawImage(image,0,0);
    const s=Math.min(canvas.width,canvas.height)/16;
    t.rows.forEach((r,i)=>{
      const x=r.x*canvas.width,y=r.y*canvas.height;
      ctx.beginPath();
      if(r.shape==='circle')ctx.arc(x,y,s,0,2*Math.PI);
      else {
        const dx=r.x<0.5?1:-1,dy=r.y<0.5?1:-1;
        ctx.moveTo(x+dx*s*1.6,y+dy*s*1.6);ctx.lineTo(x,y);
        ctx.lineTo(x+dx*s*.85,y);ctx.moveTo(x,y);ctx.lineTo(x,y+dy*s*.85);
      }
      ctx.lineJoin=ctx.lineCap='round';
      ctx.lineWidth=s*.24;ctx.strokeStyle='#fff';ctx.stroke();
      ctx.lineWidth=s*.14;ctx.strokeStyle='#c22146';ctx.stroke();
      const cx=Math.max(s*.46,Math.min(canvas.width-s*.46,x+s*(r.x<.5?1:-1)));
      const cy=Math.max(s*.46,Math.min(canvas.height-s*.46,y+s*(r.y<.5?1:-1)));
      badges[i]={x:cx/canvas.width,y:cy/canvas.height};
      ctx.beginPath();ctx.arc(cx,cy,s*.45,0,2*Math.PI);ctx.fillStyle='#81204b';ctx.fill();
      ctx.font='bold '+s*.55+'px sans-serif';ctx.fillStyle='white';ctx.textAlign='center';ctx.textBaseline='middle';
      ctx.fillText(i+1,cx,cy);
    });
  }
  function paint(){
    draw();legend.replaceChildren();
    t.rows.forEach((r,i)=>legend.append(button((i+1)+' '+(r.shape==='circle'?'丸':'矢印'),()=>select(i))));
  }
  image.onload=draw;
  if(t.image)image.src=t.image;
  canvas.hidden=!t.image;
  canvas.onclick=e=>{
    const x=e.offsetX/canvas.clientWidth,y=e.offsetY/canvas.clientHeight;
    const distance=p=>Math.hypot((x-p.x)*canvas.clientWidth,(y-p.y)*canvas.clientHeight);
    const radius=Math.min(canvas.clientWidth,canvas.clientHeight)/16;
    const badge=badges.findLastIndex(p=>distance(p)<=radius*.55);
    if(badge>=0)return select(badge);
    const hits=t.rows.map((r,i)=>({i,d:Math.min(distance(r),badges[i]?distance(badges[i]):Infinity)}));
    const nearest=hits.sort((a,b)=>a.d-b.d)[0];
    if(nearest&&nearest.d<=Math.max(24,radius*1.15))select(nearest.i);
  };
  host.append(canvas,legend,caption);paint();
  return {canvas,paint,caption};
}
async function resizePhoto(file) {
  if(!['image/jpeg','image/png','image/webp'].includes(file.type)||file.size>10000000)
    throw Error('10MB以下のJPEG、PNG、WebPから選んでください。');
  const image=await createImageBitmap(file);
  try {
    const canvas=document.createElement('canvas');
    const k=Math.min(1,1100/Math.max(image.width,image.height));
    canvas.width=Math.round(image.width*k);canvas.height=Math.round(image.height*k);
    if(Math.min(canvas.width,canvas.height)<60)throw Error('縦横とも60px以上の画像を選んでください。');
    const ctx=canvas.getContext('2d');
    ctx.fillStyle='white';ctx.fillRect(0,0,canvas.width,canvas.height);ctx.drawImage(image,0,0,canvas.width,canvas.height);
    for(const q of [.86,.72,.55,.4]) {
      const data=canvas.toDataURL('image/jpeg',q);
      if(data.length<=480000)return data;
    }
    throw Error('もう少し小さい写真を選んでください。');
  } finally {image.close();}
}
function photoEditor(card,t,changed) {
  const pick=field(card,'手順の写真','file');
  pick.accept='image/jpeg,image/png,image/webp';
  const hint=element('p','例　提出ボタンに矢印を置き、「最後にここを押す」と書きます。');
  const view=element('div',''),rows=element('div','');
  const type=element('select','');type.setAttribute('aria-label','目印の形');
  type.add(new Option('丸で囲む','circle'));type.add(new Option('矢印を置く','arrow'));
  card.append(hint,type,view,rows);
  function edit() {
    view.replaceChildren();rows.replaceChildren();
    const {canvas}=photoView(view,t);
    canvas.onclick=e=>{
      if(t.rows.length===10)return alert('目印は10個までです。');
      t.rows.push({x:e.offsetX/canvas.clientWidth,y:e.offsetY/canvas.clientHeight,shape:type.value,help:''});
      edit();changed();rows.lastElementChild.querySelector('input').focus();
    };
    t.rows.forEach((r,i)=>{
      const row=element('div','','line');
      const input=field(row,(i+1)+' の補足','text',r.help);
      input.maxLength=160;input.required=true;input.oninput=()=>r.help=input.value;
      row.append(confirmRemoval('目印を外す','この目印と補足を外します。写真は残ります。',()=>{t.rows.splice(i,1);edit();changed()}));
      rows.append(row);
    });
  }
  pick.onchange=async()=>{
    const file=pick.files[0];if(!file)return;
    pick.setCustomValidity('処理中です。');
    try {
      const url=await resizePhoto(file);
      if(t.rows.length&&!confirm('写真を差し替えると、下書きの目印を外します。続けますか？'))return;
      t.image=url;t.rows=[];edit();changed();
    }catch(e){alert(e.message)}
    finally{pick.value='';pick.setCustomValidity('')}
  };
  edit();
}
