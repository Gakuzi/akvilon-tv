(function(root){
 const COLUMNS=6;
 function move(index,key,count,columns=COLUMNS){if(count<=0)return {index:0,close:key==='Escape'||key==='ArrowUp'};index=Math.max(0,Math.min(count-1,index));switch(key){case 'Escape':return{index,close:true};case 'ArrowUp':return index<columns?{index,close:true}:{index:index-columns,close:false};case'ArrowDown':return{index:Math.min(count-1,index+columns),close:false};case'ArrowLeft':return{index:(index-1+count)%count,close:false};case'ArrowRight':return{index:(index+1)%count,close:false};default:return{index,close:false}}}
 const api={COLUMNS,move};if(typeof module!=='undefined'&&module.exports)module.exports=api;else root.CameraDrawer=api;
})(typeof window!=='undefined'?window:globalThis);
