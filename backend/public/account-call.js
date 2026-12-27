// Single-use contact rooms return to the inbox; the legacy shared room never does.
export function createAccountCallLifecycle({roomId,token,fetcher=fetch,navigate,storeMessage}){
  let returning=false;
  return {
    returnToContacts(message='callEnded'){
      if(!roomId||returning)return false;
      returning=true;
      storeMessage?.(message);
      navigate('/accounts.html');
      return true;
    },
    async available(){return (await this.check()).active},
    // Also tells when the private call became a group while this device was offline.
    async check(){
      if(!roomId)return {active:true,group:false};
      const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),5000);
      try{
        const response=await fetcher('/api/calls/status?id='+encodeURIComponent(roomId),{headers:{Authorization:'Bearer '+token},cache:'no-store',signal:controller.signal});
        if([401,403,404].includes(response.status))return {active:false,group:false};
        if(!response.ok)return {active:true,group:false};
        const call=await response.json();return {active:call.active!==false,group:call.group===true,...(typeof call.reply==="string"&&call.reply.startsWith("reply_")?{reply:call.reply}:{})};
      }catch{return {active:true,group:false}}
      finally{clearTimeout(timer)}
    },
    finishWithoutSocket(){
      if(!roomId||!token)return Promise.resolve();
      return fetcher('/api/calls/end',{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({id:roomId}),keepalive:true}).catch(()=>{});
    }
  };
}

