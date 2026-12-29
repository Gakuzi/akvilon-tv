(function(root){
 function r(x,y,w,h){return{x,y,w,h}}
 function planGrid(w,h,gx,gy,aspects){let a=aspects.map(x=>Number.isFinite(x)&&x>0.1&&x<10?x:1.5).slice(0,4),n=a.length,A=w-gx,B=h-gy;if(n<1)return{orientation:'single',factor:1,rects:[r(0,0,w,h)]};if(n===1)return{orientation:'single',factor:w/h/a[0],rects:[r(0,0,w,h)]};if(A<=0||B<=0)return{orientation:'single',factor:1,rects:[r(0,0,w,h)]};let plans=[],add=(orientation,factor,rects,penalty=0)=>{if(factor>0&&rects.every(t=>t.w>0&&t.h>0))plans.push({orientation,factor,rects,score:Math.abs(Math.log(factor))+penalty})};
 if(n===2){let [a1,a2]=a,s=A/(h*(a1+a2)),w1=A*a1/(a1+a2);add('side',s,[r(0,0,w1,h),r(w1+gx,0,A-w1,h)]);}
 if(n===3){let [a1,a2,a3]=a,hr=a2*a3/(a2+a3),s=A/(a1*h+hr*B),p=s*a1*h,l=A-p,h2=l/(s*a2);add('left',s,[r(0,0,p,h),r(p+gx,0,l,h2),r(p+gx,h2+gy,l,B-h2)]);}
 if(n===4){let [a1,a2,a3,a4]=a,S=a1+a2,T=a3+a4,s=A*(1/S+1/T)/B,ht=A/(s*S),hb=B-ht,w1=A*a1/S,w3=A*a3/T;add('rows',s,[r(0,0,w1,ht),r(w1+gx,0,A-w1,ht),r(0,ht+gy,w3,hb),r(w3+gx,ht+gy,A-w3,hb)]);}
 return plans.sort((x,y)=>x.score-y.score)[0]||{orientation:'single',factor:1,rects:[r(0,0,w,h)]};}
 function chooseThree(w,h,gx,gy,a){let p=planGrid(w,h,gx,gy,a);if(p.orientation==='left')return {orientation:'left',fraction:p.rects[0].w/(w-gx),secondaryFraction:p.rects[1].h/(h-gy),sharedFactor:p.factor,correction:p.factor};return{orientation:'top',fraction:p.rects[0].h/(h-gy),secondaryFraction:p.rects[1].w/(w-gx),sharedFactor:p.factor,correction:p.factor};}
 function fit(viewW,viewH,videoW,videoH){if([viewW,viewH,videoW,videoH].some(x=>!(x>0)))return {width:0,height:0,x:0,y:0};let scale=Math.min(viewW/videoW,viewH/videoH),width=videoW*scale,height=videoH*scale;return {width,height,x:(viewW-width)/2,y:(viewH-height)/2};}
 let api={planGrid,chooseThree,fit};if(typeof module!=='undefined'&&module.exports)module.exports=api;else root.VideoLayout=api;
})(typeof window!=='undefined'?window:globalThis);
