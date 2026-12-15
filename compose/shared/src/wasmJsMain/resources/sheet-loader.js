// A failed worker is discarded so an explicit retry can load a repaired or cached asset.
window.dndSheet=(()=>{
  let worker,serial=0
  const pending=new Map()
  function reset(){
    worker?.terminate()
    worker=null
    for(const request of pending.values()){
      clearTimeout(request.timer)
      request.resolve('{"error":"unavailable"}')
    }
    pending.clear()
  }
  function start(){
    const instance=new Worker('sheet-worker.js')
    instance.onerror=instance.onmessageerror=()=>{if(instance===worker)reset()}
    instance.onmessage=({data:{id,output,error}})=>{
      if(instance!==worker)return
      if(error){reset();return}
      const request=pending.get(id)
      if(!request)return
      pending.delete(id)
      clearTimeout(request.timer)
      request.resolve(output)
    }
    return instance
  }
  return input=>new Promise(resolve=>{
    try {worker??=start()} catch {resolve('{"error":"unavailable"}');return}
    const id=++serial
    pending.set(id,{resolve,timer:setTimeout(reset,20000)})
    try {worker.postMessage({id,input})} catch {reset()}
  })
})()
