'use strict';
(async()=>{
  const name=document.querySelector('nav')?.dataset.member;
  if(!name)return;
  const toggle=document.querySelector('#remind');
  const feedback=document.querySelector('#reminder-state');
  const key='guide-reminder:'+name;
  const enabled=()=>localStorage.getItem(key)==='yes' && Notification.permission==='granted';
  function status(text){
    if(feedback)feedback.textContent=text;
  }
  if(!('Notification' in window) || !('serviceWorker' in navigator) ||
      !('showNotification' in ServiceWorkerRegistration.prototype)){
    status('このブラウザーでは端末通知を利用できません。');
    return;
  }
  function refresh(){
    if(toggle)toggle.textContent=enabled()?'この端末の通知をオフにする':'この端末で通知を受け取る';
  }
  async function check(){
    if(document.hidden||!enabled())return;
    try {
      await navigator.serviceWorker.register('/reminder.js');
      const worker=await navigator.serviceWorker.ready;
      if(enabled() && await send('/remind',{name}) && enabled()){
        await worker.showNotification('みんなで育てる説明書',{
          body:'回答待ちの質問があります。',tag:'guide-waiting',silent:true
        });
      }
    } catch {
      status('通知を確認できませんでした。ログイン状態と端末の設定をご確認ください。');
    }
  }
  if(toggle){
    toggle.hidden=false;
    refresh();
    toggle.onclick=async()=>{
      if(enabled()){
        localStorage.removeItem(key);
        status('この端末での通知を停止しました。');
      } else if(await Notification.requestPermission()==='granted'){
        localStorage.setItem(key,'yes');
        status('通知をオンにしました。');
        check();
      } else status('通知はオフです。許可するにはブラウザーの設定をご確認ください。');
      refresh();
    };
  }
  document.addEventListener('visibilitychange',check);
  setInterval(check,15*60*1000);
  await check();
})();
