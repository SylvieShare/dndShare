// Both lifecycle events can arrive before Compose gets a rendering frame.
export async function returnBeforeFrame(page) {
  await page.evaluate(()=>{
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'hidden'})
    try {document.dispatchEvent(new Event('visibilitychange'))}
    finally {delete document.visibilityState}
    document.dispatchEvent(new Event('visibilitychange'))
  })
}
