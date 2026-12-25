'use strict';
(async()=>{
  const box=$('#background');
  if(!box || !('PushManager' in window) || !('Notification' in window) ||
     !('serviceWorker' in navigator))return;
  const name=$('nav').dataset.member;
  const status=$('#background-status');
  const toggle=$('#background-toggle');
  let config;
  try {
    const response=await fetch('/push/key');
    if(!response.ok || response.redirected)return;
    config=await response.json();
  } catch {return}
  if(!config.key && !config.active)return;

  function paint(){
    box.hidden=false;
    toggle.textContent=config.active?'閉じている間の通知を停止する':'この端末で閉じている間も受け取る';
    toggle.disabled=!config.active&&!config.key;
    $('#remind').hidden=config.active;
  }
  async function enable(){
    if(await Notification.requestPermission()!=='granted'){
      status.textContent='通知が許可されていません。ブラウザーの設定をご確認ください。';
      return;
    }
    await navigator.serviceWorker.register('/reminder.js');
    const worker=await navigator.serviceWorker.ready;
    const manager=worker.pushManager;
    const old=await manager.getSubscription();
    if(old){
      if(!confirm('このブラウザーで以前設定した通知の送信先を入れ替えますか？'))return;
      await old.unsubscribe();
    }
    const subscription=await manager.subscribe({userVisibleOnly:true,applicationServerKey:config.key});
    try {await send('/push',{name,endpoint:subscription.endpoint})}
    catch(error){await subscription.unsubscribe();throw error}
    config.active=true;
    localStorage.removeItem('guide-reminder:'+name);
    $('#remind').textContent='この端末で通知を受け取る';
    status.textContent='この端末で夕方の通知をオンにしました。';
  }
  toggle.onclick=async()=>{
    toggle.disabled=true;
    try {
      if(config.active){
        await send('/push',{name,endpoint:''});
        config.active=false;
        status.textContent='夕方の通知を停止しました。';
      } else await enable();
    } catch {
      status.textContent='設定できませんでした。端末の通知設定とログイン状態をご確認ください。';
    } finally {paint()}
  };
  paint();
})();
