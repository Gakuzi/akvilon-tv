(function(root,factory){if(typeof module==='object')module.exports=factory();else root.DemoState=factory();})(this,function(){
  'use strict';
  function initial(){return {phase:'idle',confirm:false,hidden:false,muted:false,micMuted:false,deadline:null,log:'Ожидание учебного события',openCount:0};}
  function actions(s){
    if(s.confirm)return ['cancel','confirm'];
    if(s.hidden)return ['show'];
    if(s.phase==='idle'||s.phase==='ended')return ['incoming','openHall','settings'];
    if(s.phase==='ringing')return ['answer','mute','hide','end'];
    if(s.phase==='active')return ['requestOpen','mic','speaker','hide','end'];
    if(s.phase==='hall')return ['closeHall'];
    return [];
  }
  function hall(s,now,log){return {...s,phase:'hall',confirm:false,hidden:false,muted:true,deadline:now+15000,log};}
  function tick(s,now=Date.now()){if(s.phase==='hall'&&s.deadline!==null&&now>=s.deadline)return {...s,phase:'ended',deadline:null,log:'ДЕМО: просмотр завершён автоматически'};return s;}
  function interact(s){if(s.phase==='hall'&&s.deadline!==null)return {...s,deadline:null,log:'Автозакрытие отменено. Ожидаю ручного закрытия.'};return s;}
  function next(s,action,now=Date.now()){
    if(!actions(s).includes(action))return s;
    switch(action){
      case 'incoming': return {...initial(),phase:'ringing',log:'Учебный входящий вызов',openCount:s.openCount};
      case 'answer': return {...s,phase:'active',log:'ДЕМО: ответ принят. Реальный звук отключён.'};
      case 'speaker':
      case 'mute': return {...s,muted:!s.muted,log:s.muted?'ДЕМО: локальный звук включён. Вызов не изменён.':'ДЕМО: звук ТВ выключен. Вызов не изменён.'};
      case 'mic': return {...s,micMuted:!s.micMuted,log:s.micMuted?'ДЕМО: микрофон включён (реальная запись отключена).':'ДЕМО: микрофон выключен.'};
      case 'hide': return {...s,hidden:true,muted:true,log:'ДЕМО: окно скрыто. Вызов не принят и не отклонён.'};
      case 'openHall':
      case 'settings': return s;
      case 'show': return {...s,hidden:false,log:'ДЕМО: окно восстановлено. Звук остаётся выключенным.'};
      case 'end': return hall(s,now,s.phase==='ringing'?'ДЕМО: вызов отклонён':'ДЕМО: разговор завершён');
      case 'requestOpen': return {...s,confirm:true,log:'Требуется подтверждение владельцем'};
      case 'cancel': return {...s,confirm:false,log:'ДЕМО: открытие отменено'};
      case 'confirm': return hall({...s,openCount:s.openCount+1},now,'ДЕМО: открытие подтверждено. Реальный замок не управляется.');
      case 'closeHall': return {...s,phase:'ended',deadline:null,log:'ДЕМО: просмотр закрыт вручную'};
      default:return s;
    }
  }
  return {initial,actions,next,tick,interact};
});
