// Go owns the math. Messages carry a single projected book, never the character document.
importScripts('sheet-go.js')
async function load() {
  const response=await fetch('sheet.wasm')
  if(!response.ok)throw Error('Missing spell engine')
  const go=new Go()
  const {instance}=await WebAssembly.instantiate(await response.arrayBuffer(),go.importObject)
  void go.run(instance)
  if(typeof self.dndCalculate!=='function')throw Error('Initialization failed')
}
let ready
self.onmessage=async({data:{id,input}})=>{
  try {
    await (ready??=load())
    self.postMessage({id,output:self.dndCalculate(input)})
  } catch {
    self.postMessage({id,error:true})
  }
}
